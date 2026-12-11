package io.smileinspector.billingservice.service.chargebee

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import io.smileinspector.billingservice.dto.chargebee.ChargebeeContentDto
import io.smileinspector.billingservice.dto.chargebee.ChargebeeCustomerDto
import io.smileinspector.billingservice.dto.chargebee.ChargebeeEventDto
import io.smileinspector.billingservice.dto.chargebee.ChargebeeInvoiceDto
import io.smileinspector.billingservice.dto.chargebee.ChargebeeLineItemDto
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingBalanceHistory
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.BillingProductCatalog
import io.smileinspector.billingservice.entity.ChargebeePriceMapping
import io.smileinspector.billingservice.entity.GrantTrigger
import io.smileinspector.billingservice.entity.PaymentStatus
import io.smileinspector.billingservice.entity.ProductType
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import io.smileinspector.billingservice.repository.BillingProductCatalogRepository
import io.smileinspector.billingservice.repository.ChargebeePriceMappingRepository
import io.smileinspector.billingservice.service.billingprofile.BillingProfileMessageProducer
import java.math.BigDecimal
import java.util.UUID

class PaymentSucceededHandlerTest : StringSpec({

    val customerId = "cus_1"
    val invoiceId = "inv_1"
    val itemPriceId = "price_topup_100"
    val accountUid = UUID.randomUUID()

    val account = BillingAccount(
        id = 42L,
        accountUid = accountUid,
        chargebeeCustomerId = customerId,
        currentBalance = BigDecimal("10"),
        currentPlanCode = "pay_as_you_go",
        currentPlanStatus = BillingPlanStatus.INACTIVE,
        accessStatus = AccessStatus.ACTIVE
    )

    val priceMapping = ChargebeePriceMapping(
        id = 1L,
        chargebeeItemPriceId = itemPriceId,
        internalProductCode = "topup_100",
        grantTrigger = GrantTrigger.PAYMENT_SUCCEEDED
    )

    val catalog = BillingProductCatalog(
        code = "topup_100",
        name = "Top-up 100",
        creditsAmount = BigDecimal("100"),
        productType = ProductType.ONE_TIME
    )

    fun topupEvent(subscriptionId: String? = null) = ChargebeeEventDto(
        id = "evt_1",
        event_type = "payment_succeeded",
        content = ChargebeeContentDto(
            customer = ChargebeeCustomerDto(id = customerId),
            invoice = ChargebeeInvoiceDto(
                id = invoiceId,
                customer_id = customerId,
                subscription_id = subscriptionId,
                line_items = listOf(ChargebeeLineItemDto(entity_id = itemPriceId, entity_type = "plan_item_price"))
            )
        )
    )

    "top-up invoice grants credits, updates balance and marks payment SUCCEEDED" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        coEvery { billingBalanceHistoryRepository.existsByIdempotencyKey(invoiceId) } returns false
        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "payment_succeeded", any()) } returns account
        coEvery { chargebeePriceMappingRepository.findByChargebeeItemPriceIdAndIsActiveTrue(itemPriceId) } returns priceMapping
        coEvery { billingProductCatalogRepository.findByCode("topup_100") } returns catalog
        coEvery { billingBalanceHistoryRepository.save(any()) } answers { firstArg<BillingBalanceHistory>().copy(id = 200L) }
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = PaymentSucceededHandler(
            billingAccountRepository, billingBalanceHistoryRepository, billingProductCatalogRepository,
            chargebeePriceMappingRepository, billingAccountResolver, billingProfileMessageProducer
        )
        handler.handleEvent(topupEvent())

        val balanceSlot = slot<BillingBalanceHistory>()
        coVerify { billingBalanceHistoryRepository.save(capture(balanceSlot)) }
        balanceSlot.captured.operationType shouldBe "TOPUP_GRANT"
        balanceSlot.captured.amountDelta shouldBe BigDecimal("100")
        balanceSlot.captured.balanceBefore shouldBe BigDecimal("10")
        balanceSlot.captured.balanceAfter shouldBe BigDecimal("110")
        balanceSlot.captured.idempotencyKey shouldBe invoiceId
        balanceSlot.captured.sourceRef shouldBe invoiceId
        balanceSlot.captured.productCode shouldBe "topup_100"

        val accountSlot = slot<BillingAccount>()
        coVerify { billingAccountRepository.update(capture(accountSlot)) }
        accountSlot.captured.currentBalance shouldBe BigDecimal("110")
        accountSlot.captured.lastPaymentStatus shouldBe PaymentStatus.SUCCEEDED
        coVerify { billingProfileMessageProducer.publishBillingProfileSnapshot(accountUid) }
    }

    "subscription invoice is skipped and leaves a non-failed account untouched" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "payment_succeeded", any()) } returns account

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = PaymentSucceededHandler(
            billingAccountRepository, billingBalanceHistoryRepository, billingProductCatalogRepository,
            chargebeePriceMappingRepository, billingAccountResolver, billingProfileMessageProducer
        )
        handler.handleEvent(topupEvent(subscriptionId = "sub_1"))

        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
        coVerify(exactly = 0) { billingProfileMessageProducer.publishBillingProfileSnapshot(any()) }
    }

    "subscription invoice with a prior FAILED status resets it to SUCCEEDED and publishes" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        val failedAccount = account.copy(lastPaymentStatus = PaymentStatus.FAILED)
        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "payment_succeeded", any()) } returns failedAccount
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = PaymentSucceededHandler(
            billingAccountRepository, billingBalanceHistoryRepository, billingProductCatalogRepository,
            chargebeePriceMappingRepository, billingAccountResolver, billingProfileMessageProducer
        )
        handler.handleEvent(topupEvent(subscriptionId = "sub_1"))

        val accountSlot = slot<BillingAccount>()
        coVerify { billingAccountRepository.update(capture(accountSlot)) }
        accountSlot.captured.lastPaymentStatus shouldBe PaymentStatus.SUCCEEDED
        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }
        coVerify { billingProfileMessageProducer.publishBillingProfileSnapshot(accountUid) }
    }

    "idempotency hit — no grant and non-failed account untouched" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "payment_succeeded", any()) } returns account
        coEvery { billingBalanceHistoryRepository.existsByIdempotencyKey(invoiceId) } returns true

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = PaymentSucceededHandler(
            billingAccountRepository, billingBalanceHistoryRepository, billingProductCatalogRepository,
            chargebeePriceMappingRepository, billingAccountResolver, billingProfileMessageProducer
        )
        handler.handleEvent(topupEvent())

        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
    }

    "resolver returns null — nothing written" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "payment_succeeded", any()) } returns null

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = PaymentSucceededHandler(
            billingAccountRepository, billingBalanceHistoryRepository, billingProductCatalogRepository,
            chargebeePriceMappingRepository, billingAccountResolver, billingProfileMessageProducer
        )
        handler.handleEvent(topupEvent())

        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
    }

    "price mapping missing — nothing written" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        coEvery { billingBalanceHistoryRepository.existsByIdempotencyKey(invoiceId) } returns false
        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "payment_succeeded", any()) } returns account
        coEvery { chargebeePriceMappingRepository.findByChargebeeItemPriceIdAndIsActiveTrue(itemPriceId) } returns null

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = PaymentSucceededHandler(
            billingAccountRepository, billingBalanceHistoryRepository, billingProductCatalogRepository,
            chargebeePriceMappingRepository, billingAccountResolver, billingProfileMessageProducer
        )
        handler.handleEvent(topupEvent())

        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
    }
})
