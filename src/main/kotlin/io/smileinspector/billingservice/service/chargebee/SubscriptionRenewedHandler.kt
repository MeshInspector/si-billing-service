package io.smileinspector.billingservice.service.chargebee

import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.billingservice.dto.chargebee.ChargebeeEventDto
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BalanceSourceType
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingBalanceHistory
import io.smileinspector.billingservice.entity.BillingPlanHistory
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.BillingSubscription
import io.smileinspector.billingservice.entity.OperationType
import io.smileinspector.billingservice.entity.PlanHistoryEventType
import java.math.BigDecimal
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import io.smileinspector.billingservice.repository.BillingProductCatalogRepository
import io.smileinspector.billingservice.repository.BillingPlanHistoryRepository
import io.smileinspector.billingservice.repository.BillingSubscriptionRepository
import io.smileinspector.billingservice.service.billingprofile.BillingProfileMessageProducer
import io.smileinspector.billingservice.util.ChargebeeTimestamps
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory

@Singleton
open class SubscriptionRenewedHandler(
    private val billingAccountRepository: BillingAccountRepository,
    private val billingSubscriptionRepository: BillingSubscriptionRepository,
    private val billingPlanHistoryRepository: BillingPlanHistoryRepository,
    private val billingBalanceHistoryRepository: BillingBalanceHistoryRepository,
    private val billingProductCatalogRepository: BillingProductCatalogRepository,
    private val billingProfileMessageProducer: BillingProfileMessageProducer
) : ChargebeeEventHandler() {
    private val log = LoggerFactory.getLogger(this::class.java)
    override val eventType: String = "subscription_renewed"

    @Transactional
    override suspend fun handleEvent(event: ChargebeeEventDto) {
        if (billingPlanHistoryRepository.existsByChargebeeEventId(event.id)) {
            log.warn("subscription_renewed: event already processed, skipping duplicate: event={}", event.id)
            return
        }

        val subDto = event.content?.subscription
        if (subDto?.id == null) {
            log.warn("subscription_renewed missing subscription id: event={}", event.id)
            return
        }

        val billingSubscription = billingSubscriptionRepository.findByChargebeeSubscriptionId(subDto.id)
        if (billingSubscription == null) {
            log.warn("subscription_renewed: unknown subscription={} event={}", subDto.id, event.id)
            return
        }

        val termStart = ChargebeeTimestamps.toOffsetDateTime(subDto.current_term_start)
        val termEnd = ChargebeeTimestamps.toOffsetDateTime(subDto.current_term_end)

        billingSubscriptionRepository.update(
            billingSubscription.copy(
                currentTermStart = termStart,
                currentTermEnd = termEnd,
                status = BillingPlanStatus.ACTIVE
            )
        )

        billingPlanHistoryRepository.save(
            BillingPlanHistory(
                billingAccountId = billingSubscription.billingAccountId,
                billingSubscriptionId = billingSubscription.id,
                planCode = billingSubscription.planCode,
                subscriptionStatus = BillingPlanStatus.ACTIVE,
                eventType = PlanHistoryEventType.RENEWED,
                termStart = termStart,
                termEnd = termEnd,
                sourceRef = event.content.invoice?.id,
                chargebeeEventId = event.id
            )
        )

        val billingAccount = billingAccountRepository.findById(billingSubscription.billingAccountId)
        if (billingAccount == null) {
            log.warn("subscription_renewed: account missing id={} event={}", billingSubscription.billingAccountId, event.id)
            return
        }

        val invoiceId = event.content.invoice?.id
        val balanceAfter = when {
            invoiceId == null -> {
                log.warn("subscription_renewed: no invoice id on renewal event, skipping credit grant: event={}", event.id)
                billingAccount.currentBalance
            }
            billingBalanceHistoryRepository.existsByIdempotencyKey(invoiceId) -> {
                log.warn("subscription_renewed: invoice already granted, skipping duplicate grant: invoice={} event={}", invoiceId, event.id)
                billingAccount.currentBalance
            }
            else -> grantRenewalCredits(billingAccount, billingSubscription, invoiceId, event.id)
        }

        billingAccountRepository.update(
            billingAccount.copy(
                currentBalance = balanceAfter,
                accessStatus = AccessStatus.ACTIVE,
                currentPlanStatus = BillingPlanStatus.ACTIVE,
            )
        )

        billingProfileMessageProducer.publishBillingProfileSnapshot(billingAccount.accountUid)
    }

    private suspend fun grantRenewalCredits(
        billingAccount: BillingAccount,
        billingSubscription: BillingSubscription,
        invoiceId: String,
        eventId: String
    ): BigDecimal {
        val billingProductCatalog = billingProductCatalogRepository.findByCode(billingSubscription.planCode)
        if (billingProductCatalog == null) {
            log.warn("subscription_renewed: no catalog entry for plan={} event={}", billingSubscription.planCode, eventId)
            return billingAccount.currentBalance
        }
        val balanceBefore = billingAccount.currentBalance
        val balanceAfter = balanceBefore + billingProductCatalog.creditsAmount
        billingBalanceHistoryRepository.save(
            BillingBalanceHistory(
                billingAccountId = billingAccount.id!!,
                operationType = OperationType.SUBSCRIPTION_GRANT,
                amountDelta = billingProductCatalog.creditsAmount,
                balanceBefore = balanceBefore,
                balanceAfter = balanceAfter,
                sourceType = BalanceSourceType.CHARGEBEE,
                sourceRef = invoiceId,
                productCode = billingSubscription.planCode,
                idempotencyKey = invoiceId
            )
        )
        return balanceAfter
    }
}
