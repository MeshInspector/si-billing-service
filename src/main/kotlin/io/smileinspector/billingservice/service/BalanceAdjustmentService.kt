package io.smileinspector.billingservice.service

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.billingservice.dto.BalanceAdjustmentResponse
import io.smileinspector.billingservice.entity.BalanceSourceType
import io.smileinspector.billingservice.entity.BillingBalanceHistory
import io.smileinspector.billingservice.entity.OperationType
import io.smileinspector.billingservice.exceptions.ObjectNotFoundException
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import io.smileinspector.billingservice.service.billingprofile.BillingProfileMessageProducer
import io.smileinspector.billingservice.service.chargebee.BillingAccountResolver
import jakarta.inject.Singleton
import java.math.BigDecimal
import java.util.UUID

private val logger = KotlinLogging.logger {}

@Singleton
open class BalanceAdjustmentService(
    private val billingAccountRepository: BillingAccountRepository,
    private val billingBalanceHistoryRepository: BillingBalanceHistoryRepository,
    private val billingAccountResolver: BillingAccountResolver,
    private val billingProfileMessageProducer: BillingProfileMessageProducer,
) {

    @Transactional
    open suspend fun adjust(
        accountUid: UUID,
        actorUserUid: UUID,
        amount: BigDecimal,
        reason: String,
        idempotencyKey: String,
        maxBalance: BigDecimal? = null,
    ): BalanceAdjustmentResponse {
        if (amount.signum() == 0) {
            throw IllegalArgumentException("Amount must be non-zero")
        }

        // Idempotency check BEFORE lazy-create: replay for a foreign key must not side-create the caller's account.
        val existing = billingBalanceHistoryRepository.findByIdempotencyKey(idempotencyKey)
        if (existing != null) {
            val ownerAccount = billingAccountRepository.findByAccountUid(accountUid)
            if (ownerAccount == null || existing.billingAccountId != ownerAccount.id) {
                throw ObjectNotFoundException("Manual adjustment not found: idempotencyKey=$idempotencyKey")
            }
            logger.info {
                "Idempotent manual adjustment replay: accountUid=$accountUid, idempotencyKey=$idempotencyKey"
            }
            return BalanceAdjustmentResponse(
                accountUid = accountUid,
                amountApplied = existing.amountDelta,
                balanceBefore = existing.balanceBefore,
                balanceAfter = existing.balanceAfter,
            )
        }

        val (billingAccount, _) = billingAccountResolver.findOrCreateWithDefaultPlan(accountUid)

        val locked = billingAccountRepository.findByIdForUpdate(billingAccount.id!!)
            ?: throw ObjectNotFoundException("Billing account disappeared during lock: accountUid=$accountUid")

        val balanceBefore = locked.currentBalance
        val balanceAfter = balanceBefore + amount
        if (maxBalance != null && (balanceAfter < BigDecimal.ZERO || balanceAfter > maxBalance)) {
            throw IllegalArgumentException(
                "Balance of account $accountUid must stay between 0 and $maxBalance credits, but would be $balanceAfter"
            )
        }

        billingAccountRepository.update(locked.copy(currentBalance = balanceAfter))

        billingBalanceHistoryRepository.save(
            BillingBalanceHistory(
                billingAccountId = locked.id!!,
                operationType = OperationType.MANUAL_ADJUSTMENT,
                amountDelta = amount,
                balanceBefore = balanceBefore,
                balanceAfter = balanceAfter,
                sourceType = BalanceSourceType.MANUAL,
                sourceRef = null,
                actorUserUid = actorUserUid,
                idempotencyKey = idempotencyKey,
                reason = reason,
            )
        )

        logger.info {
            "Manual adjustment: account=$accountUid, actor=$actorUserUid, amount=$amount, balanceAfter=$balanceAfter"
        }

        billingProfileMessageProducer.publishBillingProfileSnapshot(accountUid)

        return BalanceAdjustmentResponse(
            accountUid = accountUid,
            amountApplied = amount,
            balanceBefore = balanceBefore,
            balanceAfter = balanceAfter,
        )
    }
}
