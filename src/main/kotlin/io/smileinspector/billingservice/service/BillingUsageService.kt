package io.smileinspector.billingservice.service

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micronaut.context.annotation.Value
import io.micronaut.data.model.Pageable
import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.billingservice.client.dto.UserUidsResponse
import io.smileinspector.billingservice.dto.BalanceHistoryItem
import io.smileinspector.billingservice.dto.BalanceHistoryListResponse
import io.smileinspector.billingservice.dto.PerformOperationResponse
import io.smileinspector.billingservice.dto.ReverseOperationResponse
import io.smileinspector.billingservice.entity.LocalManagedPlans.UNLIMITED_PLAN_CODES
import io.smileinspector.billingservice.entity.BalanceSourceType
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingBalanceHistory
import io.smileinspector.billingservice.exceptions.InsufficientBalanceException
import io.smileinspector.billingservice.exceptions.ObjectNotFoundException
import io.smileinspector.billingservice.exceptions.ReverseNotAllowedException
import io.micronaut.data.model.Page
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import io.smileinspector.billingservice.repository.BillingOperationCatalogRepository
import io.smileinspector.billingservice.repository.BillingOperationPriceOverrideRepository
import io.smileinspector.billingservice.service.billingprofile.BillingProfileMessageProducer
import io.smileinspector.billingservice.service.chargebee.BillingAccountResolver
import jakarta.inject.Singleton
import java.math.BigDecimal
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID

private val logger = KotlinLogging.logger {}

private val BillingAccount.isUnlimited: Boolean
    get() = currentPlanCode in UNLIMITED_PLAN_CODES

@Singleton
open class BillingUsageService(
    private val billingAccountRepository: BillingAccountRepository,
    private val billingBalanceHistoryRepository: BillingBalanceHistoryRepository,
    private val billingOperationCatalogRepository: BillingOperationCatalogRepository,
    private val billingOperationPriceOverrideRepository: BillingOperationPriceOverrideRepository,
    private val billingAccountResolver: BillingAccountResolver,
    private val billingProfileMessageProducer: BillingProfileMessageProducer,
    private val actorUserService: ActorUserService,
    @Value("\${billing.reverse.window:PT1H}") private val reverseWindow: Duration,
) {

    @Transactional
    open suspend fun performOperation(
        accountUid: UUID,
        actorUserUid: UUID,
        operationCode: String,
        idempotencyKey: String,
        sourceReference: String? = null,
    ): PerformOperationResponse {
        val (billingAccount, _) = billingAccountResolver.findOrCreateWithDefaultPlan(accountUid)

        val existing = billingBalanceHistoryRepository.findByIdempotencyKey(idempotencyKey)
        if (existing != null) {
            if (existing.billingAccountId != billingAccount.id) {
                // 404 not 403 — collapses "exists but not yours" with "not found" so foreign callers
                // can't enumerate keys or read balances via the replay response.
                throw ObjectNotFoundException("Operation not found: idempotencyKey=$idempotencyKey")
            }
            logger.info {
                "Idempotent replay for operation=$operationCode, accountUid=$accountUid, idempotencyKey=$idempotencyKey"
            }
            return PerformOperationResponse(
                chargedCredits = existing.amountDelta.negate(),
                balanceAfter = existing.balanceAfter,
            )
        }

        val catalog = billingOperationCatalogRepository.findByOperationCodeAndIsActiveTrue(operationCode)
            ?: throw IllegalArgumentException("Operation not found or inactive: operationCode=$operationCode")

        val override = billingOperationPriceOverrideRepository
            .findByBillingAccountIdAndOperationCode(billingAccount.id!!, operationCode)
        val itemPrice = override?.creditsCost ?: catalog.defaultCreditsCost

        val lockedBillingAccount = billingAccountRepository.findByIdForUpdate(billingAccount.id)
            ?: throw ObjectNotFoundException("Billing account disappeared during lock: accountUid=$accountUid")

        val balanceBefore = lockedBillingAccount.currentBalance
        val isItemFree = itemPrice.signum() == 0
        val consumesCredits = !lockedBillingAccount.isUnlimited && !isItemFree
        val (amountDelta, balanceAfter) = if (consumesCredits) {
            // Allow one operation to push the balance into negative; reject only when it's already negative.
            if (balanceBefore.signum() < 0) {
                throw InsufficientBalanceException(
                    "Insufficient balance: available=$balanceBefore, accountUid=$accountUid, operationCode=$operationCode"
                )
            }
            itemPrice.negate() to (balanceBefore - itemPrice)
        } else {
            BigDecimal.ZERO to balanceBefore
        }

        if (consumesCredits) {
            billingAccountRepository.update(lockedBillingAccount.copy(currentBalance = balanceAfter))
        }

        billingBalanceHistoryRepository.save(
            BillingBalanceHistory(
                billingAccountId = lockedBillingAccount.id!!,
                operationType = operationCode,
                amountDelta = amountDelta,
                balanceBefore = balanceBefore,
                balanceAfter = balanceAfter,
                sourceType = BalanceSourceType.USAGE,
                sourceRef = sourceReference,
                actorUserUid = actorUserUid,
                idempotencyKey = idempotencyKey,
            )
        )

        billingProfileMessageProducer.publishBillingProfileSnapshot(accountUid)

        return PerformOperationResponse(
            chargedCredits = amountDelta.negate(),
            balanceAfter = balanceAfter,
        )
    }

    @Transactional
    open suspend fun reverseOperation(
        accountUid: UUID,
        originalIdempotencyKey: String,
    ): ReverseOperationResponse {
        // FOR UPDATE serialises concurrent reversals on the same key — loser hits the replay check below.
        val original = billingBalanceHistoryRepository.findByIdempotencyKeyForUpdate(originalIdempotencyKey)
            ?: throw ObjectNotFoundException("Operation not found: idempotencyKey=$originalIdempotencyKey")

        val billingAccount = billingAccountRepository.findByAccountUid(accountUid)
            ?: throw ObjectNotFoundException("Billing account not found: accountUid=$accountUid")

        if (original.billingAccountId != billingAccount.id) {
            // 404 not 403 (and BEFORE replay) — collapses "exists but not yours" with "not found"
            // so foreign callers can't enumerate keys or read balances via the replay response.
            throw ObjectNotFoundException("Operation not found: idempotencyKey=$originalIdempotencyKey")
        }

        val existingReverse = billingBalanceHistoryRepository.findByReversesHistoryId(original.id!!)
        if (existingReverse != null) {
            logger.info {
                "Idempotent reversal replay: accountUid=$accountUid, originalIdempotencyKey=$originalIdempotencyKey"
            }
            return ReverseOperationResponse(
                reversedCredits = existingReverse.amountDelta,
                balanceAfter = existingReverse.balanceAfter,
            )
        }

        if (original.sourceType != BalanceSourceType.USAGE) {
            throw ReverseNotAllowedException(
                "Only USAGE operations can be reversed: idempotencyKey=$originalIdempotencyKey, sourceType=${original.sourceType}"
            )
        }

        val createdAt = original.createdAt
            ?: throw IllegalStateException("Original operation has no createdAt: idempotencyKey=$originalIdempotencyKey")
        if (Duration.between(createdAt, OffsetDateTime.now()) > reverseWindow) {
            throw ReverseNotAllowedException(
                "Reversal window expired: idempotencyKey=$originalIdempotencyKey, window=$reverseWindow"
            )
        }

        val locked = billingAccountRepository.findByIdForUpdate(billingAccount.id!!)
            ?: throw ObjectNotFoundException("Billing account disappeared during lock: accountUid=$accountUid")

        val reverseAmount = original.amountDelta.negate()
        val balanceBefore = locked.currentBalance
        val balanceAfter = balanceBefore + reverseAmount

        billingAccountRepository.update(locked.copy(currentBalance = balanceAfter))

        val saved = billingBalanceHistoryRepository.save(
            BillingBalanceHistory(
                billingAccountId = locked.id!!,
                operationType = original.operationType,
                amountDelta = reverseAmount,
                balanceBefore = balanceBefore,
                balanceAfter = balanceAfter,
                sourceType = BalanceSourceType.USAGE_REFUND,
                sourceRef = original.sourceRef,
                idempotencyKey = "reverse:${original.idempotencyKey}",
                reversesHistoryId = original.id,
            )
        )

        logger.info {
            "Reversed operation: accountUid=$accountUid, originalIdempotencyKey=$originalIdempotencyKey, reverseAmount=$reverseAmount, balanceAfter=${saved.balanceAfter}"
        }

        billingProfileMessageProducer.publishBillingProfileSnapshot(accountUid)

        return ReverseOperationResponse(
            reversedCredits = reverseAmount,
            balanceAfter = balanceAfter,
        )
    }

    open suspend fun listOperationsByAccountUid(
        accountUid: UUID,
        pageable: Pageable,
    ): BalanceHistoryListResponse {
        val billingAccount = billingAccountRepository.findByAccountUid(accountUid)
            ?: return emptyListResponse(pageable)

        val rows = billingBalanceHistoryRepository
            .findByBillingAccountIdOrderByCreatedAtDesc(billingAccount.id!!, pageable)

        return rows.toListResponse()
    }

    open suspend fun listOperationsBySourceRef(
        accountUid: UUID,
        sourceReference: String,
        pageable: Pageable,
    ): BalanceHistoryListResponse {
        val billingAccount = billingAccountRepository.findByAccountUid(accountUid)
            ?: return emptyListResponse(pageable)

        val rows = billingBalanceHistoryRepository
            .findByBillingAccountIdAndSourceRefOrderByCreatedAtDesc(billingAccount.id!!, sourceReference, pageable)

        return rows.toListResponse()
    }

    private fun emptyListResponse(pageable: Pageable): BalanceHistoryListResponse =
        BalanceHistoryListResponse(
            items = emptyList(),
            totalCount = 0,
            page = pageable.number,
            pageSize = pageable.size,
        )

    private suspend fun Page<BillingBalanceHistory>.toListResponse(): BalanceHistoryListResponse {
        val usersByUid = actorUserService.findActorUsers(content)
        return BalanceHistoryListResponse.from(map { it.toBalanceHistoryItem(usersByUid) })
    }

    private fun BillingBalanceHistory.toBalanceHistoryItem(
        usersByUid: Map<UUID, UserUidsResponse.User>,
    ): BalanceHistoryItem {
        val actorUserName = actorUserUid?.let { usersByUid[it]?.displayName() }
        return BalanceHistoryItem(
            operationType = operationType,
            sourceType = sourceType,
            amountDelta = amountDelta,
            balanceBefore = balanceBefore,
            balanceAfter = balanceAfter,
            sourceRef = sourceRef,
            actorUserUid = actorUserUid,
            actorUserName = actorUserName,
            reason = reason,
            createdAt = createdAt!!,
        )
    }
}
