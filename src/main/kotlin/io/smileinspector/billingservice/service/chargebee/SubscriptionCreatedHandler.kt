package io.smileinspector.billingservice.service.chargebee

import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.billingservice.dto.chargebee.ChargebeeEventDto
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BalanceSourceType
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingBalanceHistory
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.BillingProductCatalog
import io.smileinspector.billingservice.entity.BillingPlanHistory
import io.smileinspector.billingservice.entity.BillingSubscription
import io.smileinspector.billingservice.entity.GrantTrigger
import io.smileinspector.billingservice.entity.OperationType
import io.smileinspector.billingservice.entity.PlanHistoryEventType
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import io.smileinspector.billingservice.repository.BillingProductCatalogRepository
import io.smileinspector.billingservice.repository.BillingPlanHistoryRepository
import io.smileinspector.billingservice.repository.BillingSubscriptionRepository
import io.smileinspector.billingservice.repository.ChargebeePriceMappingRepository
import io.smileinspector.billingservice.service.ChargebeeApiAdapter
import io.smileinspector.billingservice.service.billingprofile.BillingProfileMessageProducer
import io.smileinspector.billingservice.util.ChargebeeTimestamps
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.math.BigDecimal
import java.time.OffsetDateTime

@Singleton
open class SubscriptionCreatedHandler(
    private val billingAccountRepository: BillingAccountRepository,
    private val billingSubscriptionRepository: BillingSubscriptionRepository,
    private val billingPlanHistoryRepository: BillingPlanHistoryRepository,
    private val chargebeePriceMappingRepository: ChargebeePriceMappingRepository,
    private val billingBalanceHistoryRepository: BillingBalanceHistoryRepository,
    private val billingProductCatalogRepository: BillingProductCatalogRepository,
    private val billingAccountResolver: BillingAccountResolver,
    private val billingProfileMessageProducer: BillingProfileMessageProducer,
    private val chargebeeApiAdapter: ChargebeeApiAdapter,
) : ChargebeeEventHandler() {
    private val log = LoggerFactory.getLogger(this::class.java)
    override val eventType: String = "subscription_created"

    @Transactional
    override suspend fun handleEvent(event: ChargebeeEventDto) {
        if (billingPlanHistoryRepository.existsByChargebeeEventId(event.id)) {
            log.warn("subscription_created: event already processed, skipping duplicate: event={}", event.id)
            return
        }

        val subDto = event.content?.subscription ?: return
        val customerId = event.content.customer?.id ?: return
        val subscriptionId = subDto.id ?: return
        val status = subDto.status?.let(BillingPlanStatus::fromChargebeeStatus) ?: return
        val itemPriceId = subDto.subscription_items?.firstOrNull()?.item_price_id ?: return

        val billingAccount = billingAccountResolver.findOrCreate(customerId, subDto.pass_thru_content, eventType, event.id) ?: return

        val chargebeePriceMapping = chargebeePriceMappingRepository.findByChargebeeItemPriceIdAndIsActiveTrue(itemPriceId)
        if (chargebeePriceMapping == null) {
            log.error(
                "subscription_created: no active price mapping for item_price_id={} event={} — acknowledging event to stop Chargebee retries, manual intervention required",
                itemPriceId, event.id
            )
            return
        }

        val planCode = chargebeePriceMapping.internalProductCode
        val existingBillingSubscription = billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId)
        val persistedBillingSubscription = if (existingBillingSubscription == null) {
            billingSubscriptionRepository.save(
                BillingSubscription(
                    billingAccountId = billingAccount.id!!,
                    chargebeeSubscriptionId = subscriptionId,
                    planCode = planCode,
                    status = status,
                    currentTermStart = ChargebeeTimestamps.toOffsetDateTime(subDto.current_term_start),
                    currentTermEnd = ChargebeeTimestamps.toOffsetDateTime(subDto.current_term_end)
                )
            )
        } else {
            billingSubscriptionRepository.update(
                existingBillingSubscription.copy(
                    planCode = planCode,
                    status = status,
                    currentTermStart = ChargebeeTimestamps.toOffsetDateTime(subDto.current_term_start),
                    currentTermEnd = ChargebeeTimestamps.toOffsetDateTime(subDto.current_term_end)
                )
            )
        }

        cancelPriorActiveSubscriptions(billingAccount.id!!, persistedBillingSubscription.id!!)

        val grantBillingProductCatalog: BillingProductCatalog? = resolveInitialGrantCatalog(
            isFreshSubscription = existingBillingSubscription == null,
            status = status,
            grantTrigger = chargebeePriceMapping.grantTrigger,
            planCode = planCode,
            subscriptionId = subscriptionId,
            eventId = event.id
        )
        val newBalance = if (grantBillingProductCatalog != null) billingAccount.currentBalance + grantBillingProductCatalog.creditsAmount else billingAccount.currentBalance

        billingAccountRepository.update(
            billingAccount.copy(
                currentPlanCode = planCode,
                currentPlanStatus = status,
                accessStatus = AccessStatus.ACTIVE,
                currentBalance = newBalance
            )
        )

        if (grantBillingProductCatalog != null) {
            writeCreditGrant(billingAccount, grantBillingProductCatalog, planCode, subscriptionId, newBalance)
        }

        billingPlanHistoryRepository.save(
            BillingPlanHistory(
                billingAccountId = billingAccount.id,
                billingSubscriptionId = persistedBillingSubscription.id,
                planCode = planCode,
                subscriptionStatus = status,
                eventType = PlanHistoryEventType.ACTIVATED,
                termStart = ChargebeeTimestamps.toOffsetDateTime(subDto.current_term_start),
                sourceRef = event.id,
                chargebeeEventId = event.id
            )
        )

        billingProfileMessageProducer.publishBillingProfileSnapshot(billingAccount.accountUid)
    }

    private suspend fun resolveInitialGrantCatalog(
        isFreshSubscription: Boolean,
        status: BillingPlanStatus,
        grantTrigger: GrantTrigger,
        planCode: String,
        subscriptionId: String,
        eventId: String
    ): BillingProductCatalog? {
        if (!isFreshSubscription) return null
        if (status != BillingPlanStatus.ACTIVE) return null
        if (grantTrigger != GrantTrigger.SUBSCRIPTION_CREATED) return null
        if (billingBalanceHistoryRepository.existsByIdempotencyKey(subscriptionId)) {
            log.warn("subscription_created: grant already recorded for subscription={} event={}", subscriptionId, eventId)
            return null
        }
        val billingProductCatalog = billingProductCatalogRepository.findByCode(planCode)
        if (billingProductCatalog == null) {
            log.warn("subscription_created: no catalog entry for plan={} event={}", planCode, eventId)
        }
        return billingProductCatalog
    }

    private suspend fun writeCreditGrant(
        billingAccount: BillingAccount,
        billingProductCatalog: BillingProductCatalog,
        planCode: String,
        subscriptionId: String,
        newBalance: BigDecimal
    ) {
        billingBalanceHistoryRepository.save(
            BillingBalanceHistory(
                billingAccountId = billingAccount.id!!,
                operationType = OperationType.SUBSCRIPTION_GRANT,
                amountDelta = billingProductCatalog.creditsAmount,
                balanceBefore = billingAccount.currentBalance,
                balanceAfter = newBalance,
                sourceType = BalanceSourceType.CHARGEBEE,
                sourceRef = subscriptionId,
                productCode = planCode,
                idempotencyKey = subscriptionId
            )
        )
    }

    private suspend fun cancelPriorActiveSubscriptions(billingAccountId: Long, newSubscriptionId: Long) {
        val otherActive = billingSubscriptionRepository
            .findAllByBillingAccountIdAndCancelledAtIsNull(billingAccountId)
            .filter { it.id != newSubscriptionId }
        if (otherActive.isEmpty()) return

        log.info( "subscription_created: cancelling {} prior active subscription(s) for account={}",
            otherActive.size, billingAccountId,
        )
        val now = OffsetDateTime.now()
        otherActive.forEach { prior ->
            chargebeeApiAdapter.cancelSubscriptionIdempotent(prior.chargebeeSubscriptionId)
            billingSubscriptionRepository.update(
                prior.copy(status = BillingPlanStatus.CANCELLED, cancelledAt = now)
            )
        }
    }
}
