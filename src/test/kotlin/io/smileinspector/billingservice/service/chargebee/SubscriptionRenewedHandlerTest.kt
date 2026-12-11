package io.smileinspector.billingservice.service.chargebee

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import io.smileinspector.billingservice.dto.chargebee.ChargebeeContentDto
import io.smileinspector.billingservice.dto.chargebee.ChargebeeEventDto
import io.smileinspector.billingservice.dto.chargebee.ChargebeeInvoiceDto
import io.smileinspector.billingservice.dto.chargebee.ChargebeeSubscriptionDto
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BalanceSourceType
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingBalanceHistory
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.BillingProductCatalog
import io.smileinspector.billingservice.entity.BillingPlanHistory
import io.smileinspector.billingservice.entity.BillingSubscription
import io.smileinspector.billingservice.entity.PlanHistoryEventType
import io.smileinspector.billingservice.entity.ProductType
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import io.smileinspector.billingservice.repository.BillingProductCatalogRepository
import io.smileinspector.billingservice.repository.BillingPlanHistoryRepository
import io.smileinspector.billingservice.repository.BillingSubscriptionRepository
import io.smileinspector.billingservice.service.billingprofile.BillingProfileMessageProducer
import java.math.BigDecimal
import java.util.UUID

class SubscriptionRenewedHandlerTest : StringSpec({

    val subscriptionId = "sub_1"
    val invoiceId = "inv_1"

    val account = BillingAccount(
        id = 42L,
        accountUid = UUID.randomUUID(),
        chargebeeCustomerId = "cus_1",
        currentBalance = BigDecimal("10"),
        currentPlanCode = "pro_monthly",
        currentPlanStatus = BillingPlanStatus.ACTIVE,
        accessStatus = AccessStatus.ACTIVE
    )
    val subscription = BillingSubscription(
        id = 7L,
        billingAccountId = 42L,
        chargebeeSubscriptionId = subscriptionId,
        planCode = "pro_monthly",
        status = BillingPlanStatus.ACTIVE
    )
    val catalog = BillingProductCatalog(
        code = "pro_monthly",
        name = "Pro Monthly",
        creditsAmount = BigDecimal("500"),
        productType = ProductType.SUBSCRIPTION
    )

    fun event(invoiceIdValue: String? = invoiceId) = ChargebeeEventDto(
        id = "evt_1",
        event_type = "subscription_renewed",
        content = ChargebeeContentDto(
            subscription = ChargebeeSubscriptionDto(
                id = subscriptionId,
                status = "active",
                current_term_start = 1_700_000_000L,
                current_term_end = 1_702_592_000L
            ),
            invoice = ChargebeeInvoiceDto(id = invoiceIdValue, subscription_id = subscriptionId)
        )
    )

    "happy path updates subscription, writes plan history and grants credits" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns subscription
        coEvery { billingAccountRepository.findById(42L) } returns account
        coEvery { billingSubscriptionRepository.update(any()) } answers { firstArg() }
        coEvery { billingPlanHistoryRepository.save(any()) } answers { firstArg<BillingPlanHistory>().copy(id = 100L) }
        coEvery { billingBalanceHistoryRepository.existsByIdempotencyKey(invoiceId) } returns false
        coEvery { billingProductCatalogRepository.findByCode("pro_monthly") } returns catalog
        coEvery { billingBalanceHistoryRepository.save(any()) } answers { firstArg<BillingBalanceHistory>().copy(id = 200L) }
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = SubscriptionRenewedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            billingBalanceHistoryRepository, billingProductCatalogRepository, billingProfileMessageProducer
        )
        handler.handleEvent(event())

        val planHistSlot = slot<BillingPlanHistory>()
        coVerify { billingPlanHistoryRepository.save(capture(planHistSlot)) }
        planHistSlot.captured.eventType shouldBe PlanHistoryEventType.RENEWED

        val balanceSlot = slot<BillingBalanceHistory>()
        coVerify { billingBalanceHistoryRepository.save(capture(balanceSlot)) }
        balanceSlot.captured.operationType shouldBe "SUBSCRIPTION_GRANT"
        balanceSlot.captured.amountDelta shouldBe BigDecimal("500")
        balanceSlot.captured.balanceBefore shouldBe BigDecimal("10")
        balanceSlot.captured.balanceAfter shouldBe BigDecimal("510")
        balanceSlot.captured.idempotencyKey shouldBe invoiceId
        balanceSlot.captured.sourceRef shouldBe invoiceId
        balanceSlot.captured.sourceType shouldBe BalanceSourceType.CHARGEBEE

        val accountSlot = slot<BillingAccount>()
        coVerify { billingAccountRepository.update(capture(accountSlot)) }
        accountSlot.captured.currentBalance shouldBe BigDecimal("510")
        accountSlot.captured.accessStatus shouldBe AccessStatus.ACTIVE
        accountSlot.captured.currentPlanStatus shouldBe BillingPlanStatus.ACTIVE
    }

    "subscription not found — nothing written" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns null

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = SubscriptionRenewedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            billingBalanceHistoryRepository, billingProductCatalogRepository, billingProfileMessageProducer
        )
        handler.handleEvent(event())

        coVerify(exactly = 0) { billingSubscriptionRepository.update(any()) }
        coVerify(exactly = 0) { billingPlanHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }
    }

    "idempotency key already present — skips credit grant but still refreshes account status" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns subscription
        coEvery { billingAccountRepository.findById(42L) } returns account
        coEvery { billingSubscriptionRepository.update(any()) } answers { firstArg() }
        coEvery { billingPlanHistoryRepository.save(any()) } answers { firstArg<BillingPlanHistory>().copy(id = 100L) }
        coEvery { billingBalanceHistoryRepository.existsByIdempotencyKey(invoiceId) } returns true
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = SubscriptionRenewedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            billingBalanceHistoryRepository, billingProductCatalogRepository, billingProfileMessageProducer
        )
        handler.handleEvent(event())

        coVerify(exactly = 1) { billingSubscriptionRepository.update(any()) }
        coVerify(exactly = 1) { billingPlanHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }

        val accountSlot = slot<BillingAccount>()
        coVerify(exactly = 1) { billingAccountRepository.update(capture(accountSlot)) }
        accountSlot.captured.currentBalance shouldBe BigDecimal("10")
        accountSlot.captured.accessStatus shouldBe AccessStatus.ACTIVE
        accountSlot.captured.currentPlanStatus shouldBe BillingPlanStatus.ACTIVE
    }

    "missing invoice — skips credit grant" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns subscription
        coEvery { billingAccountRepository.findById(42L) } returns account
        coEvery { billingSubscriptionRepository.update(any()) } answers { firstArg() }
        coEvery { billingPlanHistoryRepository.save(any()) } answers { firstArg<BillingPlanHistory>().copy(id = 100L) }
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = SubscriptionRenewedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            billingBalanceHistoryRepository, billingProductCatalogRepository, billingProfileMessageProducer
        )
        handler.handleEvent(event(invoiceIdValue = null))

        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }
    }

    "event already processed — early return, nothing written" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId("evt_1") } returns true

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = SubscriptionRenewedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            billingBalanceHistoryRepository, billingProductCatalogRepository, billingProfileMessageProducer
        )
        handler.handleEvent(event())

        coVerify(exactly = 0) { billingSubscriptionRepository.findByChargebeeSubscriptionId(any()) }
        coVerify(exactly = 0) { billingSubscriptionRepository.update(any()) }
        coVerify(exactly = 0) { billingPlanHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }
    }

    "plan catalog missing — skips credit grant" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns subscription
        coEvery { billingAccountRepository.findById(42L) } returns account
        coEvery { billingSubscriptionRepository.update(any()) } answers { firstArg() }
        coEvery { billingPlanHistoryRepository.save(any()) } answers { firstArg<BillingPlanHistory>().copy(id = 100L) }
        coEvery { billingBalanceHistoryRepository.existsByIdempotencyKey(invoiceId) } returns false
        coEvery { billingProductCatalogRepository.findByCode("pro_monthly") } returns null
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = SubscriptionRenewedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            billingBalanceHistoryRepository, billingProductCatalogRepository, billingProfileMessageProducer
        )
        handler.handleEvent(event())

        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }
    }
})
