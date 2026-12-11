package io.smileinspector.billingservice.service.chargebee

import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.billingservice.dto.chargebee.ChargebeeEventDto
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BillingPlanHistory
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.PlanHistoryEventType
import io.smileinspector.billingservice.entity.LocalManagedPlans
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingPlanHistoryRepository
import io.smileinspector.billingservice.repository.BillingSubscriptionRepository
import io.smileinspector.billingservice.service.billingprofile.BillingProfileMessageProducer
import io.smileinspector.billingservice.util.ChargebeeTimestamps
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.time.OffsetDateTime

@Singleton
open class SubscriptionCancelledHandler(
    private val billingAccountRepository: BillingAccountRepository,
    private val billingSubscriptionRepository: BillingSubscriptionRepository,
    private val billingPlanHistoryRepository: BillingPlanHistoryRepository,
    private val billingProfileMessageProducer: BillingProfileMessageProducer
) : ChargebeeEventHandler() {
    private val log = LoggerFactory.getLogger(this::class.java)
    override val eventType: String = "subscription_cancelled"

    @Transactional
    override suspend fun handleEvent(event: ChargebeeEventDto) {
        if (billingPlanHistoryRepository.existsByChargebeeEventId(event.id)) {
            log.warn("subscription_cancelled: event already processed, skipping duplicate: event={}", event.id)
            return
        }

        val subDto = event.content?.subscription
        if (subDto?.id == null) {
            log.warn("subscription_cancelled missing subscription id: event={}", event.id)
            return
        }

        val billingSubscription = billingSubscriptionRepository.findByChargebeeSubscriptionId(subDto.id)
        if (billingSubscription == null) {
            log.warn("subscription_cancelled: unknown subscription={} event={}", subDto.id, event.id)
            return
        }

        val cancelledAt = ChargebeeTimestamps.toOffsetDateTime(subDto.cancelled_at) ?: OffsetDateTime.now()
        billingSubscriptionRepository.update(
            billingSubscription.copy(status = BillingPlanStatus.CANCELLED, cancelledAt = cancelledAt)
        )

        val billingAccount = billingAccountRepository.findById(billingSubscription.billingAccountId)
        if (billingAccount == null) {
            log.warn("subscription_cancelled: account missing id={} event={}", billingSubscription.billingAccountId, event.id)
        } else {
            val hasOtherActive = billingSubscriptionRepository.existsByBillingAccountIdAndIdNotAndCancelledAtIsNull(billingAccount.id!!, billingSubscription.id!!)
            val hasManualOverride = billingAccount.currentPlanCode in LocalManagedPlans.LOCAL_PLAN_CODES
            if (hasManualOverride || hasOtherActive) {
                log.info(
                    "subscription_cancelled: not updating account fields (override={} otherActive={}): account={} subscription={}",
                    hasManualOverride, hasOtherActive, billingAccount.id, subDto.id
                )
            } else {
                billingAccountRepository.update(
                    billingAccount.copy(
                        currentPlanCode = LocalManagedPlans.PAY_AS_YOU_GO,
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                billingProfileMessageProducer.publishBillingProfileSnapshot(billingAccount.accountUid)
            }
        }

        billingPlanHistoryRepository.save(
            BillingPlanHistory(
                billingAccountId = billingSubscription.billingAccountId,
                billingSubscriptionId = billingSubscription.id,
                planCode = billingSubscription.planCode,
                subscriptionStatus = BillingPlanStatus.CANCELLED,
                eventType = PlanHistoryEventType.CANCELLED,
                termStart = cancelledAt,
                termEnd = billingSubscription.currentTermEnd,
                sourceRef = subDto.id,
                chargebeeEventId = event.id
            )
        )
    }
}
