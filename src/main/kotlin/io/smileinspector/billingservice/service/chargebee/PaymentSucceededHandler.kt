package io.smileinspector.billingservice.service.chargebee

import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.billingservice.dto.chargebee.ChargebeeEventDto
import io.smileinspector.billingservice.entity.BalanceSourceType
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingBalanceHistory
import io.smileinspector.billingservice.entity.OperationType
import io.smileinspector.billingservice.entity.PaymentStatus
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import io.smileinspector.billingservice.repository.BillingProductCatalogRepository
import io.smileinspector.billingservice.repository.ChargebeePriceMappingRepository
import io.smileinspector.billingservice.service.billingprofile.BillingProfileMessageProducer
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory

@Singleton
open class PaymentSucceededHandler(
    private val billingAccountRepository: BillingAccountRepository,
    private val billingBalanceHistoryRepository: BillingBalanceHistoryRepository,
    private val billingProductCatalogRepository: BillingProductCatalogRepository,
    private val chargebeePriceMappingRepository: ChargebeePriceMappingRepository,
    private val billingAccountResolver: BillingAccountResolver,
    private val billingProfileMessageProducer: BillingProfileMessageProducer
) : ChargebeeEventHandler() {
    private val log = LoggerFactory.getLogger(this::class.java)
    override val eventType: String = "payment_succeeded"

    @Transactional
    override suspend fun handleEvent(event: ChargebeeEventDto) {
        val invoice = event.content?.invoice
        val invoiceId = invoice?.id
        if (invoiceId == null) {
            log.warn("payment_succeeded missing invoice id: event={}", event.id)
            return
        }

        val customerId = invoice.customer_id ?: event.content.customer?.id
        if (customerId == null) {
            log.warn("payment_succeeded: no customer id on invoice={} event={}", invoiceId, event.id)
            return
        }

        val passThru = invoice.pass_thru_content ?: event.content.customer?.pass_thru_content
        val billingAccount = billingAccountResolver.findOrCreate(customerId, passThru, eventType, event.id) ?: return

        if (invoice.subscription_id != null) {
            log.info(
                "payment_succeeded: subscription invoice, skipping top-up grant (subscription credits are granted by subscription_created/subscription_renewed): invoice={} subscription={} event={}",
                invoiceId, invoice.subscription_id, event.id
            )
            clearFailedPaymentStatus(billingAccount)
            return
        }

        if (billingBalanceHistoryRepository.existsByIdempotencyKey(invoiceId)) {
            log.warn("payment_succeeded: invoice already granted, skipping duplicate grant: invoice={} event={}", invoiceId, event.id)
            clearFailedPaymentStatus(billingAccount)
            return
        }

        val itemPriceId = invoice.line_items?.firstOrNull()?.entity_id
        if (itemPriceId == null) {
            log.warn("payment_succeeded: no line_items entity_id on invoice={} event={}", invoiceId, event.id)
            clearFailedPaymentStatus(billingAccount)
            return
        }

        val chargebeePriceMapping = chargebeePriceMappingRepository.findByChargebeeItemPriceIdAndIsActiveTrue(itemPriceId)
        if (chargebeePriceMapping == null) {
            log.warn("payment_succeeded: no price mapping for itemPriceId={} event={}", itemPriceId, event.id)
            clearFailedPaymentStatus(billingAccount)
            return
        }

        val billingProductCatalog = billingProductCatalogRepository.findByCode(chargebeePriceMapping.internalProductCode)
        if (billingProductCatalog == null) {
            log.warn(
                "payment_succeeded: no catalog entry for code={} event={}",
                chargebeePriceMapping.internalProductCode, event.id
            )
            clearFailedPaymentStatus(billingAccount)
            return
        }

        val balanceBefore = billingAccount.currentBalance
        val balanceAfter = balanceBefore + billingProductCatalog.creditsAmount
        billingBalanceHistoryRepository.save(
            BillingBalanceHistory(
                billingAccountId = billingAccount.id!!,
                operationType = OperationType.TOPUP_GRANT,
                amountDelta = billingProductCatalog.creditsAmount,
                balanceBefore = balanceBefore,
                balanceAfter = balanceAfter,
                sourceType = BalanceSourceType.CHARGEBEE,
                sourceRef = invoiceId,
                productCode = chargebeePriceMapping.internalProductCode,
                idempotencyKey = invoiceId
            )
        )
        billingAccountRepository.update(
            billingAccount.copy(currentBalance = balanceAfter, lastPaymentStatus = PaymentStatus.SUCCEEDED)
        )

        billingProfileMessageProducer.publishBillingProfileSnapshot(billingAccount.accountUid)
    }

    private suspend fun clearFailedPaymentStatus(billingAccount: BillingAccount) {
        if (billingAccount.lastPaymentStatus != PaymentStatus.FAILED) {
            return
        }
        billingAccountRepository.update(billingAccount.copy(lastPaymentStatus = PaymentStatus.SUCCEEDED))
        billingProfileMessageProducer.publishBillingProfileSnapshot(billingAccount.accountUid)
    }
}
