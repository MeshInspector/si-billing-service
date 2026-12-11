package io.smileinspector.billingservice.service.chargebee

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import io.smileinspector.billingservice.dto.chargebee.ChargebeeContentDto
import io.smileinspector.billingservice.dto.chargebee.ChargebeeEventDto
import io.smileinspector.billingservice.dto.chargebee.ChargebeeSubscriptionDto
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingPlanHistory
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.BillingSubscription
import io.smileinspector.billingservice.entity.PlanHistoryEventType
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingPlanHistoryRepository
import io.smileinspector.billingservice.repository.BillingSubscriptionRepository
import io.smileinspector.billingservice.service.billingprofile.BillingProfileMessageProducer
import java.math.BigDecimal
import java.util.UUID

class SubscriptionCancelledHandlerTest : StringSpec({

    val subscriptionId = "sub_1"
    val account = BillingAccount(
        id = 42L,
        accountUid = UUID.randomUUID(),
        chargebeeCustomerId = "cus_1",
        currentBalance = BigDecimal.ZERO,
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

    fun event(cancelledAt: Long? = 1_700_100_000L) = ChargebeeEventDto(
        id = "evt_1",
        event_type = "subscription_cancelled",
        content = ChargebeeContentDto(
            subscription = ChargebeeSubscriptionDto(id = subscriptionId, status = "cancelled", cancelled_at = cancelledAt)
        )
    )

    "cancels subscription, reverts account to pay-as-you-go default (active, metered)" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns subscription
        coEvery { billingAccountRepository.findById(42L) } returns account
        coEvery {
            billingSubscriptionRepository.existsByBillingAccountIdAndIdNotAndCancelledAtIsNull(42L, 7L)
        } returns false
        coEvery { billingSubscriptionRepository.update(any()) } answers { firstArg() }
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }
        coEvery { billingPlanHistoryRepository.save(any()) } answers { firstArg<BillingPlanHistory>().copy(id = 100L) }

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = SubscriptionCancelledHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository, billingProfileMessageProducer
        )
        handler.handleEvent(event())

        val subSlot = slot<BillingSubscription>()
        coVerify { billingSubscriptionRepository.update(capture(subSlot)) }
        subSlot.captured.status shouldBe BillingPlanStatus.CANCELLED
        subSlot.captured.cancelledAt shouldNotBe null

        val accountSlot = slot<BillingAccount>()
        coVerify { billingAccountRepository.update(capture(accountSlot)) }
        accountSlot.captured.currentPlanCode shouldBe "pay_as_you_go"
        accountSlot.captured.currentPlanStatus shouldBe BillingPlanStatus.ACTIVE
        accountSlot.captured.accessStatus shouldBe AccessStatus.ACTIVE

        val histSlot = slot<BillingPlanHistory>()
        coVerify { billingPlanHistoryRepository.save(capture(histSlot)) }
        histSlot.captured.eventType shouldBe PlanHistoryEventType.CANCELLED
    }

    "subscription not found — nothing written" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns null

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = SubscriptionCancelledHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository, billingProfileMessageProducer
        )
        handler.handleEvent(event())

        coVerify(exactly = 0) { billingSubscriptionRepository.update(any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
        coVerify(exactly = 0) { billingPlanHistoryRepository.save(any()) }
    }

    "event already processed — early return, nothing written" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId("evt_1") } returns true

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = SubscriptionCancelledHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository, billingProfileMessageProducer
        )
        handler.handleEvent(event())

        coVerify(exactly = 0) { billingSubscriptionRepository.findByChargebeeSubscriptionId(any()) }
        coVerify(exactly = 0) { billingSubscriptionRepository.update(any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
        coVerify(exactly = 0) { billingPlanHistoryRepository.save(any()) }
    }

    "account in LOCAL_PLAN_CODES override — sub & history updated, account untouched, snapshot NOT published" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        val overriddenAccount = account.copy(currentPlanCode = "enterprise")
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns subscription
        coEvery { billingAccountRepository.findById(42L) } returns overriddenAccount
        coEvery {
            billingSubscriptionRepository.existsByBillingAccountIdAndIdNotAndCancelledAtIsNull(42L, 7L)
        } returns false
        coEvery { billingSubscriptionRepository.update(any()) } answers { firstArg() }
        coEvery { billingPlanHistoryRepository.save(any()) } answers { firstArg<BillingPlanHistory>().copy(id = 100L) }

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = SubscriptionCancelledHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository, billingProfileMessageProducer
        )
        handler.handleEvent(event())

        coVerify(exactly = 1) { billingSubscriptionRepository.update(any()) }
        coVerify(exactly = 1) { billingPlanHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
        coVerify(exactly = 0) { billingProfileMessageProducer.publishBillingProfileSnapshot(any()) }
    }

    "another active sub remains — sub & history updated, account untouched, snapshot NOT published" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns subscription
        coEvery { billingAccountRepository.findById(42L) } returns account
        coEvery {
            billingSubscriptionRepository.existsByBillingAccountIdAndIdNotAndCancelledAtIsNull(42L, 7L)
        } returns true
        coEvery { billingSubscriptionRepository.update(any()) } answers { firstArg() }
        coEvery { billingPlanHistoryRepository.save(any()) } answers { firstArg<BillingPlanHistory>().copy(id = 100L) }

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = SubscriptionCancelledHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository, billingProfileMessageProducer
        )
        handler.handleEvent(event())

        coVerify(exactly = 1) { billingSubscriptionRepository.update(any()) }
        coVerify(exactly = 1) { billingPlanHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
        coVerify(exactly = 0) { billingProfileMessageProducer.publishBillingProfileSnapshot(any()) }
    }
})
