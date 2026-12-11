package io.smileinspector.billingservice.service.chargebee

import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.billingservice.dto.chargebee.ChargebeeEventDto
import io.smileinspector.billingservice.entity.BillingPlanHistory
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.PlanHistoryEventType
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingPlanHistoryRepository
import io.smileinspector.billingservice.repository.BillingSubscriptionRepository
import io.smileinspector.billingservice.repository.ChargebeePriceMappingRepository
import io.smileinspector.billingservice.service.billingprofile.BillingProfileMessageProducer
import io.smileinspector.billingservice.util.ChargebeeTimestamps
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory

@Singleton
open class SubscriptionChangedHandler(
    private val billingAccountRepository: BillingAccountRepository,
    private val billingSubscriptionRepository: BillingSubscriptionRepository,
    private val billingPlanHistoryRepository: BillingPlanHistoryRepository,
    private val chargebeePriceMappingRepository: ChargebeePriceMappingRepository,
    private val billingProfileMessageProducer: BillingProfileMessageProducer
) : ChargebeeEventHandler() {
    private val log = LoggerFactory.getLogger(this::class.java)
    override val eventType: String = "subscription_changed"

    @Transactional
    override suspend fun handleEvent(event: ChargebeeEventDto) {
        if (billingPlanHistoryRepository.existsByChargebeeEventId(event.id)) {
            log.warn("subscription_changed: event already processed, skipping duplicate: event={}", event.id)
            return
        }

        val subDto = event.content?.subscription
        if (subDto?.id == null) {
            log.warn("subscription_changed missing subscription id: event={}", event.id)
            return
        }
        val itemPriceId = subDto.subscription_items?.firstOrNull()?.item_price_id
        if (itemPriceId == null) {
            log.warn("subscription_changed missing item_price_id: event={}", event.id)
            return
        }

        val billingSubscription = billingSubscriptionRepository.findByChargebeeSubscriptionId(subDto.id)
        if (billingSubscription == null) {
            log.warn("subscription_changed: unknown subscription={} event={}", subDto.id, event.id)
            return
        }
        val chargebeePriceMapping = chargebeePriceMappingRepository.findByChargebeeItemPriceIdAndIsActiveTrue(itemPriceId)
        if (chargebeePriceMapping == null) {
            log.warn("subscription_changed: no price mapping for itemPriceId={} event={}", itemPriceId, event.id)
            return
        }

        val newPlanCode = chargebeePriceMapping.internalProductCode
        val termStart = ChargebeeTimestamps.toOffsetDateTime(subDto.current_term_start)
        val termEnd = ChargebeeTimestamps.toOffsetDateTime(subDto.current_term_end)

        billingSubscriptionRepository.update(
            billingSubscription.copy(
                planCode = newPlanCode,
                currentTermStart = termStart,
                currentTermEnd = termEnd
            )
        )

        val billingAccount = billingAccountRepository.findById(billingSubscription.billingAccountId)
        if (billingAccount == null) {
            log.warn("subscription_changed: account missing id={} event={}", billingSubscription.billingAccountId, event.id)
            return
        }
        val subscriptionStatus = subDto.status?.let(BillingPlanStatus::fromChargebeeStatus) ?: billingSubscription.status
        // accessStatus not touched here — revoked later by subscription_cancelled at term_end.
        billingAccountRepository.update(
            billingAccount.copy(
                currentPlanCode = newPlanCode,
                currentPlanStatus = subscriptionStatus,
            )
        )
        billingPlanHistoryRepository.save(
            BillingPlanHistory(
                billingAccountId = billingSubscription.billingAccountId,
                billingSubscriptionId = billingSubscription.id,
                planCode = newPlanCode,
                subscriptionStatus = subscriptionStatus,
                eventType = PlanHistoryEventType.CHANGED,
                termStart = termStart,
                termEnd = termEnd,
                sourceRef = subDto.id,
                chargebeeEventId = event.id
            )
        )

        billingProfileMessageProducer.publishBillingProfileSnapshot(billingAccount.accountUid)
    }
}
