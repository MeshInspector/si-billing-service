package io.smileinspector.billingservice.service.chargebee

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import io.smileinspector.billingservice.dto.chargebee.ChargebeeContentDto
import io.smileinspector.billingservice.dto.chargebee.ChargebeeEventDto
import io.smileinspector.billingservice.dto.chargebee.ChargebeeSubscriptionDto
import io.smileinspector.billingservice.dto.chargebee.ChargebeeSubscriptionItemDto
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingPlanHistory
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.BillingSubscription
import io.smileinspector.billingservice.entity.ChargebeePriceMapping
import io.smileinspector.billingservice.entity.GrantTrigger
import io.smileinspector.billingservice.entity.PlanHistoryEventType
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingPlanHistoryRepository
import io.smileinspector.billingservice.repository.BillingSubscriptionRepository
import io.smileinspector.billingservice.repository.ChargebeePriceMappingRepository
import io.smileinspector.billingservice.service.billingprofile.BillingProfileMessageProducer
import java.math.BigDecimal
import java.util.UUID

class SubscriptionChangedHandlerTest : StringSpec({

    val subscriptionId = "sub_1"
    val newItemPriceId = "price_business_monthly"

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
    val newMapping = ChargebeePriceMapping(
        id = 2L,
        chargebeeItemPriceId = newItemPriceId,
        internalProductCode = "business_monthly",
        grantTrigger = GrantTrigger.SUBSCRIPTION_CREATED
    )

    fun event() = ChargebeeEventDto(
        id = "evt_1",
        event_type = "subscription_changed",
        content = ChargebeeContentDto(
            subscription = ChargebeeSubscriptionDto(
                id = subscriptionId,
                status = "active",
                current_term_start = 1_700_000_000L,
                current_term_end = 1_702_592_000L,
                subscription_items = listOf(ChargebeeSubscriptionItemDto(item_price_id = newItemPriceId))
            )
        )
    )

    "happy path updates subscription, account and writes changed history" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns subscription
        coEvery { chargebeePriceMappingRepository.findByChargebeeItemPriceIdAndIsActiveTrue(newItemPriceId) } returns newMapping
        coEvery { billingAccountRepository.findById(42L) } returns account
        coEvery { billingSubscriptionRepository.update(any()) } answers { firstArg() }
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }
        coEvery { billingPlanHistoryRepository.save(any()) } answers { firstArg<BillingPlanHistory>().copy(id = 100L) }

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = SubscriptionChangedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository, chargebeePriceMappingRepository, billingProfileMessageProducer
        )
        handler.handleEvent(event())

        val subSlot = slot<BillingSubscription>()
        coVerify { billingSubscriptionRepository.update(capture(subSlot)) }
        subSlot.captured.planCode shouldBe "business_monthly"

        val accountSlot = slot<BillingAccount>()
        coVerify { billingAccountRepository.update(capture(accountSlot)) }
        accountSlot.captured.currentPlanCode shouldBe "business_monthly"
        accountSlot.captured.currentPlanStatus shouldBe BillingPlanStatus.ACTIVE
        accountSlot.captured.accessStatus shouldBe AccessStatus.ACTIVE

        val histSlot = slot<BillingPlanHistory>()
        coVerify { billingPlanHistoryRepository.save(capture(histSlot)) }
        histSlot.captured.eventType shouldBe PlanHistoryEventType.CHANGED
        histSlot.captured.planCode shouldBe "business_monthly"
    }

    "non_renewing status flips account plan status to CANCELLED, keeps access_status ACTIVE" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns subscription
        coEvery { chargebeePriceMappingRepository.findByChargebeeItemPriceIdAndIsActiveTrue(newItemPriceId) } returns newMapping
        coEvery { billingAccountRepository.findById(42L) } returns account
        coEvery { billingSubscriptionRepository.update(any()) } answers { firstArg() }
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }
        coEvery { billingPlanHistoryRepository.save(any()) } answers { firstArg<BillingPlanHistory>().copy(id = 100L) }

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = SubscriptionChangedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository, chargebeePriceMappingRepository, billingProfileMessageProducer
        )
        val nonRenewingEvent = ChargebeeEventDto(
            id = "evt_1",
            event_type = "subscription_changed",
            content = ChargebeeContentDto(
                subscription = ChargebeeSubscriptionDto(
                    id = subscriptionId,
                    status = "non_renewing",
                    current_term_start = 1_700_000_000L,
                    current_term_end = 1_702_592_000L,
                    subscription_items = listOf(ChargebeeSubscriptionItemDto(item_price_id = newItemPriceId))
                )
            )
        )
        handler.handleEvent(nonRenewingEvent)

        val accountSlot = slot<BillingAccount>()
        coVerify { billingAccountRepository.update(capture(accountSlot)) }
        accountSlot.captured.currentPlanStatus shouldBe BillingPlanStatus.CANCELLED
        accountSlot.captured.accessStatus shouldBe AccessStatus.ACTIVE
    }

    "subscription not found — nothing written" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns null

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = SubscriptionChangedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository, chargebeePriceMappingRepository, billingProfileMessageProducer
        )
        handler.handleEvent(event())

        coVerify(exactly = 0) { billingSubscriptionRepository.update(any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
        coVerify(exactly = 0) { billingPlanHistoryRepository.save(any()) }
    }

    "price mapping missing — nothing written" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns subscription
        coEvery { chargebeePriceMappingRepository.findByChargebeeItemPriceIdAndIsActiveTrue(newItemPriceId) } returns null

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = SubscriptionChangedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository, chargebeePriceMappingRepository, billingProfileMessageProducer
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
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId("evt_1") } returns true

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = SubscriptionChangedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository, chargebeePriceMappingRepository, billingProfileMessageProducer
        )
        handler.handleEvent(event())

        coVerify(exactly = 0) { billingSubscriptionRepository.findByChargebeeSubscriptionId(any()) }
        coVerify(exactly = 0) { chargebeePriceMappingRepository.findByChargebeeItemPriceIdAndIsActiveTrue(any()) }
        coVerify(exactly = 0) { billingSubscriptionRepository.update(any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
        coVerify(exactly = 0) { billingPlanHistoryRepository.save(any()) }
    }
})
