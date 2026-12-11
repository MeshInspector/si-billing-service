package io.smileinspector.billingservice.service

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.billingservice.dto.PlanAdjustmentResponse
import io.smileinspector.billingservice.entity.BalanceSourceType
import io.smileinspector.billingservice.entity.BillingBalanceHistory
import io.smileinspector.billingservice.entity.BillingPlanHistory
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.BillingProductCatalog
import io.smileinspector.billingservice.entity.OperationType
import io.smileinspector.billingservice.entity.PlanHistoryEventType
import io.smileinspector.billingservice.entity.ProductType
import io.smileinspector.billingservice.entity.LocalManagedPlans
import io.smileinspector.billingservice.exceptions.ObjectNotFoundException
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import io.smileinspector.billingservice.repository.BillingPlanHistoryRepository
import io.smileinspector.billingservice.repository.BillingProductCatalogRepository
import io.smileinspector.billingservice.repository.BillingSubscriptionRepository
import io.smileinspector.billingservice.service.billingprofile.BillingProfileMessageProducer
import io.smileinspector.billingservice.service.chargebee.BillingAccountResolver
import jakarta.inject.Singleton
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

private val logger = KotlinLogging.logger {}

@Singleton
open class PlanAdjustmentService(
    private val billingAccountRepository: BillingAccountRepository,
    private val billingBalanceHistoryRepository: BillingBalanceHistoryRepository,
    private val billingPlanHistoryRepository: BillingPlanHistoryRepository,
    private val billingProductCatalogRepository: BillingProductCatalogRepository,
    private val billingSubscriptionRepository: BillingSubscriptionRepository,
    private val billingAccountResolver: BillingAccountResolver,
    private val billingProfileMessageProducer: BillingProfileMessageProducer,
    private val chargebeeApiAdapter: ChargebeeApiAdapter,
) {

    @Transactional
    open suspend fun adjust(
        accountUid: UUID,
        actorUserUid: UUID,
        planCode: String,
        grantCatalogCredits: Boolean,
        idempotencyKey: String,
    ): PlanAdjustmentResponse {
        val catalogProduct: BillingProductCatalog = billingProductCatalogRepository.findByCode(planCode)
            ?: throw ObjectNotFoundException("Plan not found in catalog: planCode=$planCode")
        if (!catalogProduct.isActive) {
            throw ObjectNotFoundException("Plan not active in catalog: planCode=$planCode")
        }
        if (catalogProduct.productType !in ProductType.ADMIN_MANAGED) {
            throw IllegalArgumentException(
                "Chargebee-managed plan cannot be set via admin endpoint: " +
                    "planCode=$planCode, productType=${catalogProduct.productType}"
            )
        }

        val existing = billingPlanHistoryRepository.findByIdempotencyKey(idempotencyKey) // For the sake of equality with balance history operations
        if (existing != null) {
            val ownerAccount = billingAccountRepository.findByAccountUid(accountUid)
            if (ownerAccount == null || existing.billingAccountId != ownerAccount.id) {
                throw ObjectNotFoundException("Plan adjustment not found: idempotencyKey=$idempotencyKey")
            }
            logger.info {
                "Idempotent plan adjustment replay: accountUid=$accountUid, idempotencyKey=$idempotencyKey"
            }
            return buildReplayResponse(accountUid, existing, idempotencyKey, ownerAccount.currentBalance)
        }

        val (billingAccount, accountWasCreated) = billingAccountResolver.findOrCreateWithDefaultPlan(accountUid)

        if (planCode in LocalManagedPlans.LOCAL_PLAN_CODES) {
            val activeSubscriptions = billingSubscriptionRepository.findAllByBillingAccountIdAndCancelledAtIsNull(billingAccount.id!!)
            activeSubscriptions.forEach { subscription ->
                chargebeeApiAdapter.cancelSubscriptionIdempotent(subscription.chargebeeSubscriptionId)
            }
        }

        val locked = billingAccountRepository.findByIdForUpdate(billingAccount.id!!)
            ?: throw ObjectNotFoundException("Billing account disappeared during lock: accountUid=$accountUid")

        val newStatus = deriveStatus(catalogProduct.productType)
        val balanceBefore = locked.currentBalance
        val creditsToAdd = if (grantCatalogCredits && !accountWasCreated) catalogProduct.creditsAmount else BigDecimal.ZERO
        val balanceAfter = balanceBefore + creditsToAdd

        billingAccountRepository.update(
            locked.copy(
                currentPlanCode = planCode,
                currentPlanStatus = newStatus,
                currentBalance = balanceAfter,
            )
        )

        if (planCode in LocalManagedPlans.LOCAL_PLAN_CODES) {
            // A local plan (pay_as_you_go/trial/beta/enterprise) must not coexist with an active Chargebee
            // subscription, otherwise the snapshot still leaks currentTermEnd as planExpiryDate.
            val cancelledAt = OffsetDateTime.now()
            val activeSubscriptions = billingSubscriptionRepository.findAllByBillingAccountIdAndCancelledAtIsNull(locked.id!!)

            activeSubscriptions.forEach { subscription ->
                billingSubscriptionRepository.update(
                    subscription.copy(
                        status = BillingPlanStatus.CANCELLED,
                        cancelledAt = cancelledAt,
                    )
                )
            }
            if (activeSubscriptions.isNotEmpty()) {
                logger.info { "Plan adjustment cancelled local subscriptions: account=$accountUid, count=${activeSubscriptions.size}, planCode=$planCode" }
            }
        }

        billingPlanHistoryRepository.save(
            BillingPlanHistory(
                billingAccountId = locked.id!!,
                billingSubscriptionId = null,
                planCode = planCode,
                subscriptionStatus = newStatus,
                eventType = PlanHistoryEventType.MANUAL_OVERRIDE,
                termStart = null,
                termEnd = null,
                sourceRef = null,
                chargebeeEventId = null,
                actorUserUid = actorUserUid,
                idempotencyKey = idempotencyKey,
            )
        )

        if (creditsToAdd.signum() > 0) {
            billingBalanceHistoryRepository.save(
                BillingBalanceHistory(
                    billingAccountId = locked.id,
                    operationType = OperationType.MANUAL_ADJUSTMENT,
                    amountDelta = creditsToAdd,
                    balanceBefore = balanceBefore,
                    balanceAfter = balanceAfter,
                    sourceType = BalanceSourceType.MANUAL,
                    sourceRef = null,
                    actorUserUid = actorUserUid,
                    productCode = planCode,
                    idempotencyKey = "plan-grant:$idempotencyKey",
                    reason = "Plan adjustment grant",
                )
            )
        }

        logger.info {
            "Plan adjustment: account=$accountUid, actor=$actorUserUid, planCode=$planCode, " +
                "planStatus=$newStatus, creditsGranted=$creditsToAdd, balanceAfter=$balanceAfter"
        }

        billingProfileMessageProducer.publishBillingProfileSnapshot(accountUid)

        return PlanAdjustmentResponse(
            accountUid = accountUid,
            planCode = planCode,
            planStatus = newStatus,
            creditsGranted = creditsToAdd,
            balanceBefore = balanceBefore,
            balanceAfter = balanceAfter,
        )
    }

    private suspend fun buildReplayResponse(
        accountUid: UUID,
        existing: BillingPlanHistory,
        idempotencyKey: String,
        currentBalance: BigDecimal,
    ): PlanAdjustmentResponse {
        val grantRow = billingBalanceHistoryRepository.findByIdempotencyKey("plan-grant:$idempotencyKey")
        return if (grantRow != null) {
            PlanAdjustmentResponse(
                accountUid = accountUid,
                planCode = existing.planCode,
                planStatus = existing.subscriptionStatus,
                creditsGranted = grantRow.amountDelta,
                balanceBefore = grantRow.balanceBefore,
                balanceAfter = grantRow.balanceAfter,
            )
        } else {
            PlanAdjustmentResponse(
                accountUid = accountUid,
                planCode = existing.planCode,
                planStatus = existing.subscriptionStatus,
                creditsGranted = BigDecimal.ZERO,
                balanceBefore = currentBalance,
                balanceAfter = currentBalance,
            )
        }
    }

    private fun deriveStatus(productType: ProductType): BillingPlanStatus =
        when (productType) {
            ProductType.PAY_AS_YOU_GO, ProductType.TRIAL, ProductType.BETA, ProductType.ENTERPRISE -> BillingPlanStatus.ACTIVE
            ProductType.SUBSCRIPTION, ProductType.ONE_TIME -> error("unreachable — filtered by ProductType.ADMIN_MANAGED")
        }
}
