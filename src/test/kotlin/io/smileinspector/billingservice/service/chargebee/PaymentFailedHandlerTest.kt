package io.smileinspector.billingservice.service.chargebee

import io.kotest.assertions.throwables.shouldThrow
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
import io.smileinspector.billingservice.dto.chargebee.ChargebeeSubscriptionDto
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingPlanHistory
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.BillingSubscription
import io.smileinspector.billingservice.entity.PaymentStatus
import io.smileinspector.billingservice.entity.PlanHistoryEventType
import io.smileinspector.billingservice.exceptions.ChargebeeApiException
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingPlanHistoryRepository
import io.smileinspector.billingservice.repository.BillingSubscriptionRepository
import io.smileinspector.billingservice.service.ChargebeeApiAdapter
import io.smileinspector.billingservice.service.billingprofile.BillingProfileMessageProducer
import java.math.BigDecimal
import java.util.UUID

class PaymentFailedHandlerTest : StringSpec({

    val customerId = "cus_1"
    val invoiceId = "inv_1"
    val subscriptionId = "sub_1"
    val accountUid = UUID.randomUUID()
    val billingAccount = BillingAccount(
        id = 42L,
        accountUid = accountUid,
        chargebeeCustomerId = customerId,
        currentBalance = BigDecimal.ZERO,
        currentPlanCode = "pro_monthly",
        currentPlanStatus = BillingPlanStatus.ACTIVE,
        accessStatus = AccessStatus.ACTIVE
    )
    val billingSubscription = BillingSubscription(
        id = 7L,
        billingAccountId = 42L,
        chargebeeSubscriptionId = subscriptionId,
        planCode = "pro_monthly",
        status = BillingPlanStatus.ACTIVE
    )

    fun subscriptionInvoiceEvent(eventSubscriptionStatus: String? = "non_renewing") = ChargebeeEventDto(
        id = "evt_1",
        event_type = "payment_failed",
        content = ChargebeeContentDto(
            customer = ChargebeeCustomerDto(id = customerId),
            subscription = ChargebeeSubscriptionDto(id = subscriptionId, status = eventSubscriptionStatus),
            invoice = ChargebeeInvoiceDto(id = invoiceId, subscription_id = subscriptionId, customer_id = customerId)
        )
    )

    fun topUpInvoiceEvent(passThru: String? = null) = ChargebeeEventDto(
        id = "evt_2",
        event_type = "payment_failed",
        content = ChargebeeContentDto(
            customer = ChargebeeCustomerDto(id = customerId),
            invoice = ChargebeeInvoiceDto(id = invoiceId, customer_id = customerId, pass_thru_content = passThru)
        )
    )

    "subscription payment failure — sets FAILED, writes plan history, publishes snapshot" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>(relaxUnitFun = true)
        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "payment_failed", any()) } returns billingAccount
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns billingSubscription
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }
        coEvery { billingPlanHistoryRepository.save(any()) } answers { firstArg<BillingPlanHistory>().copy(id = 100L) }

        val handler = PaymentFailedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            billingAccountResolver, chargebeeApiAdapter, billingProfileMessageProducer
        )
        handler.handleEvent(subscriptionInvoiceEvent())

        val accountSlot = slot<BillingAccount>()
        coVerify { billingAccountRepository.update(capture(accountSlot)) }
        accountSlot.captured.lastPaymentStatus shouldBe PaymentStatus.FAILED

        val histSlot = slot<BillingPlanHistory>()
        coVerify { billingPlanHistoryRepository.save(capture(histSlot)) }
        histSlot.captured.eventType shouldBe PlanHistoryEventType.PAYMENT_FAILED
        histSlot.captured.sourceRef shouldBe invoiceId
        histSlot.captured.planCode shouldBe "pro_monthly"
        histSlot.captured.subscriptionStatus shouldBe BillingPlanStatus.CANCELLED
        histSlot.captured.billingAccountId shouldBe 42L
        histSlot.captured.billingSubscriptionId shouldBe 7L

        coVerify(exactly = 0) { chargebeeApiAdapter.voidInvoiceIdempotent(any()) }
        coVerify { billingProfileMessageProducer.publishBillingProfileSnapshot(accountUid) }
    }

    "falls back to stored subscription status if event omits it" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>(relaxUnitFun = true)
        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "payment_failed", any()) } returns billingAccount
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns billingSubscription
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }
        coEvery { billingPlanHistoryRepository.save(any()) } answers { firstArg<BillingPlanHistory>().copy(id = 100L) }

        val handler = PaymentFailedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            billingAccountResolver, chargebeeApiAdapter, billingProfileMessageProducer
        )
        handler.handleEvent(subscriptionInvoiceEvent(eventSubscriptionStatus = null))

        val histSlot = slot<BillingPlanHistory>()
        coVerify { billingPlanHistoryRepository.save(capture(histSlot)) }
        histSlot.captured.subscriptionStatus shouldBe BillingPlanStatus.ACTIVE
    }

    "top-up payment failure (no subscription_id) — sets FAILED, publishes, no plan history" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>(relaxUnitFun = true)
        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "payment_failed", any()) } returns billingAccount
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }

        val handler = PaymentFailedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            billingAccountResolver, chargebeeApiAdapter, billingProfileMessageProducer
        )
        handler.handleEvent(topUpInvoiceEvent())

        val accountSlot = slot<BillingAccount>()
        coVerify { billingAccountRepository.update(capture(accountSlot)) }
        accountSlot.captured.lastPaymentStatus shouldBe PaymentStatus.FAILED
        coVerify { chargebeeApiAdapter.voidInvoiceIdempotent(invoiceId) }
        coVerify(exactly = 0) { billingSubscriptionRepository.findByChargebeeSubscriptionId(any()) }
        coVerify(exactly = 0) { billingPlanHistoryRepository.save(any()) }
        coVerify { billingProfileMessageProducer.publishBillingProfileSnapshot(accountUid) }
    }

    "forwards pass_thru_content to the resolver for the customer-link fallback" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>(relaxUnitFun = true)
        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val passThru = """{"accountUid":"$accountUid"}"""
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        coEvery { billingAccountResolver.findOrCreate(customerId, passThru, "payment_failed", any()) } returns billingAccount
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }

        val handler = PaymentFailedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            billingAccountResolver, chargebeeApiAdapter, billingProfileMessageProducer
        )
        handler.handleEvent(topUpInvoiceEvent(passThru = passThru))

        coVerify { billingAccountResolver.findOrCreate(customerId, passThru, "payment_failed", any()) }
    }

    "account not derivable (resolver returns null) — nothing written" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>(relaxUnitFun = true)
        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "payment_failed", any()) } returns null

        val handler = PaymentFailedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            billingAccountResolver, chargebeeApiAdapter, billingProfileMessageProducer
        )
        handler.handleEvent(subscriptionInvoiceEvent())

        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
        coVerify(exactly = 0) { billingPlanHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingProfileMessageProducer.publishBillingProfileSnapshot(any()) }
    }

    "subscription present but unknown — sets FAILED and publishes, no plan history" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>(relaxUnitFun = true)
        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "payment_failed", any()) } returns billingAccount
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns null
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }

        val handler = PaymentFailedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            billingAccountResolver, chargebeeApiAdapter, billingProfileMessageProducer
        )
        handler.handleEvent(subscriptionInvoiceEvent())

        val accountSlot = slot<BillingAccount>()
        coVerify { billingAccountRepository.update(capture(accountSlot)) }
        accountSlot.captured.lastPaymentStatus shouldBe PaymentStatus.FAILED
        coVerify(exactly = 0) { billingPlanHistoryRepository.save(any()) }
        coVerify { billingProfileMessageProducer.publishBillingProfileSnapshot(accountUid) }
    }

    "event already processed — early return, nothing written" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>(relaxUnitFun = true)
        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId("evt_1") } returns true

        val handler = PaymentFailedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            billingAccountResolver, chargebeeApiAdapter, billingProfileMessageProducer
        )
        handler.handleEvent(subscriptionInvoiceEvent())

        coVerify(exactly = 0) { billingAccountResolver.findOrCreate(any(), any(), any(), any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
        coVerify(exactly = 0) { billingPlanHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingProfileMessageProducer.publishBillingProfileSnapshot(any()) }
    }

    "top-up void failure propagates and leaves local state untouched" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>(relaxUnitFun = true)
        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "payment_failed", any()) } returns billingAccount
        coEvery { chargebeeApiAdapter.voidInvoiceIdempotent(invoiceId) } throws
            ChargebeeApiException("boom", upstreamStatus = 502, responseBody = null)

        val handler = PaymentFailedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            billingAccountResolver, chargebeeApiAdapter, billingProfileMessageProducer
        )

        shouldThrow<ChargebeeApiException> { handler.handleEvent(topUpInvoiceEvent()) }

        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
        coVerify(exactly = 0) { billingProfileMessageProducer.publishBillingProfileSnapshot(any()) }
    }
})
