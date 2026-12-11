package io.smileinspector.billingservice.service.chargebee

import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.billingservice.dto.chargebee.ChargebeeEventDto
import io.smileinspector.billingservice.entity.BillingPlanHistory
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.PlanHistoryEventType
import io.smileinspector.billingservice.entity.PaymentStatus
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingPlanHistoryRepository
import io.smileinspector.billingservice.repository.BillingSubscriptionRepository
import io.smileinspector.billingservice.service.ChargebeeApiAdapter
import io.smileinspector.billingservice.service.billingprofile.BillingProfileMessageProducer
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory

@Singleton
open class PaymentFailedHandler(
    private val billingAccountRepository: BillingAccountRepository,
    private val billingSubscriptionRepository: BillingSubscriptionRepository,
    private val billingPlanHistoryRepository: BillingPlanHistoryRepository,
    private val billingAccountResolver: BillingAccountResolver,
    private val chargebeeApiAdapter: ChargebeeApiAdapter,
    private val billingProfileMessageProducer: BillingProfileMessageProducer
) : ChargebeeEventHandler() {
    private val log = LoggerFactory.getLogger(this::class.java)
    override val eventType: String = "payment_failed"

    @Transactional
    override suspend fun handleEvent(event: ChargebeeEventDto) {
        if (billingPlanHistoryRepository.existsByChargebeeEventId(event.id)) {
            log.warn("payment_failed: event already processed, skipping duplicate: event={}", event.id)
            return
        }

        val invoice = event.content?.invoice
        val invoiceId = invoice?.id
        if (invoiceId == null) {
            log.warn("payment_failed missing invoice id: event={}", event.id)
            return
        }

        val customerId = invoice.customer_id ?: event.content.customer?.id
        if (customerId == null) {
            log.warn("payment_failed: no customer id on invoice={} event={}", invoiceId, event.id)
            return
        }

        val passThru = invoice.pass_thru_content ?: event.content.customer?.pass_thru_content
        val billingAccount = billingAccountResolver.findOrCreate(customerId, passThru, eventType, event.id) ?: return

        val subscriptionId = invoice.subscription_id
        if (subscriptionId == null) {
            chargebeeApiAdapter.voidInvoiceIdempotent(invoiceId)
        }

        billingAccountRepository.update(billingAccount.copy(lastPaymentStatus = PaymentStatus.FAILED))

        if (subscriptionId != null) {
            val billingSubscription = billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId)
            if (billingSubscription != null) {
                val subscriptionStatus = event.content.subscription?.status?.let(BillingPlanStatus::fromChargebeeStatus)
                    ?: billingSubscription.status
                billingPlanHistoryRepository.save(
                    BillingPlanHistory(
                        billingAccountId = billingAccount.id!!,
                        billingSubscriptionId = billingSubscription.id,
                        planCode = billingSubscription.planCode,
                        subscriptionStatus = subscriptionStatus,
                        eventType = PlanHistoryEventType.PAYMENT_FAILED,
                        sourceRef = invoiceId,
                        chargebeeEventId = event.id
                    )
                )
            } else {
                log.warn(
                    "payment_failed: unknown subscription={} invoice={} event={}",
                    subscriptionId, invoiceId, event.id
                )
            }
        }

        billingProfileMessageProducer.publishBillingProfileSnapshot(billingAccount.accountUid)
    }
}
