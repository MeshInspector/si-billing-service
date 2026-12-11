package io.smileinspector.billingservice.service.chargebee

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import io.smileinspector.billingservice.dto.chargebee.ChargebeeContentDto
import io.smileinspector.billingservice.dto.chargebee.ChargebeeCustomerDto
import io.smileinspector.billingservice.dto.chargebee.ChargebeeEventDto
import io.smileinspector.billingservice.dto.chargebee.ChargebeeSubscriptionDto
import io.smileinspector.billingservice.dto.chargebee.ChargebeeSubscriptionItemDto
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BalanceSourceType
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingBalanceHistory
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.BillingProductCatalog
import io.smileinspector.billingservice.entity.BillingPlanHistory
import io.smileinspector.billingservice.entity.BillingSubscription
import io.smileinspector.billingservice.entity.ChargebeePriceMapping
import io.smileinspector.billingservice.entity.GrantTrigger
import io.smileinspector.billingservice.entity.PlanHistoryEventType
import io.smileinspector.billingservice.entity.ProductType
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import io.smileinspector.billingservice.repository.BillingProductCatalogRepository
import io.smileinspector.billingservice.repository.BillingPlanHistoryRepository
import io.smileinspector.billingservice.repository.BillingSubscriptionRepository
import io.smileinspector.billingservice.repository.ChargebeePriceMappingRepository
import io.smileinspector.billingservice.service.ChargebeeApiAdapter
import io.smileinspector.billingservice.service.billingprofile.BillingProfileMessageProducer
import java.math.BigDecimal
import java.util.UUID

class SubscriptionCreatedHandlerTest : StringSpec({

    val customerId = "cus_1"
    val subscriptionId = "sub_1"
    val itemPriceId = "price_pro_monthly"

    fun event(status: String = "active") = ChargebeeEventDto(
        id = "evt_1",
        event_type = "subscription_created",
        content = ChargebeeContentDto(
            customer = ChargebeeCustomerDto(id = customerId),
            subscription = ChargebeeSubscriptionDto(
                id = subscriptionId,
                status = status,
                current_term_start = 1_700_000_000L,
                current_term_end = 1_702_592_000L,
                subscription_items = listOf(ChargebeeSubscriptionItemDto(item_price_id = itemPriceId))
            )
        )
    )

    val account = BillingAccount(
        id = 42L,
        accountUid = UUID.randomUUID(),
        chargebeeCustomerId = customerId,
        currentBalance = BigDecimal.ZERO,
        currentPlanCode = "pay_as_you_go",
        currentPlanStatus = BillingPlanStatus.INACTIVE,
        accessStatus = AccessStatus.INACTIVE
    )

    val priceMapping = ChargebeePriceMapping(
        id = 1L,
        chargebeeItemPriceId = itemPriceId,
        internalProductCode = "pro_monthly",
        grantTrigger = GrantTrigger.SUBSCRIPTION_CREATED
    )

    val catalog = BillingProductCatalog(
        code = "pro_monthly",
        name = "Pro Monthly",
        creditsAmount = BigDecimal("500"),
        productType = ProductType.SUBSCRIPTION
    )

    "ACTIVE subscription sets access_status=ACTIVE, inserts activated history and grants credits" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "subscription_created", any()) } returns account
        coEvery { chargebeePriceMappingRepository.findByChargebeeItemPriceIdAndIsActiveTrue(itemPriceId) } returns priceMapping
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns null
        coEvery { billingSubscriptionRepository.findAllByBillingAccountIdAndCancelledAtIsNull(42L) } returns emptyList()
        coEvery { billingSubscriptionRepository.save(any()) } answers { firstArg<BillingSubscription>().copy(id = 7L) }
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }
        coEvery { billingPlanHistoryRepository.save(any()) } answers { firstArg<BillingPlanHistory>().copy(id = 99L) }
        coEvery { billingBalanceHistoryRepository.existsByIdempotencyKey(subscriptionId) } returns false
        coEvery { billingProductCatalogRepository.findByCode("pro_monthly") } returns catalog
        coEvery { billingBalanceHistoryRepository.save(any()) } answers { firstArg<BillingBalanceHistory>().copy(id = 200L) }

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>(relaxUnitFun = true)
        val handler = SubscriptionCreatedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            chargebeePriceMappingRepository, billingBalanceHistoryRepository, billingProductCatalogRepository,
            billingAccountResolver, billingProfileMessageProducer, chargebeeApiAdapter
        )
        handler.handleEvent(event(status = "active"))

        val accountSlot = slot<BillingAccount>()
        coVerify { billingAccountRepository.update(capture(accountSlot)) }
        accountSlot.captured.currentPlanCode shouldBe "pro_monthly"
        accountSlot.captured.currentPlanStatus shouldBe BillingPlanStatus.ACTIVE
        accountSlot.captured.accessStatus shouldBe AccessStatus.ACTIVE
        accountSlot.captured.currentBalance shouldBe BigDecimal("500")

        val historySlot = slot<BillingPlanHistory>()
        coVerify { billingPlanHistoryRepository.save(capture(historySlot)) }
        historySlot.captured.eventType shouldBe PlanHistoryEventType.ACTIVATED
        historySlot.captured.planCode shouldBe "pro_monthly"

        val balanceSlot = slot<BillingBalanceHistory>()
        coVerify { billingBalanceHistoryRepository.save(capture(balanceSlot)) }
        balanceSlot.captured.operationType shouldBe "SUBSCRIPTION_GRANT"
        balanceSlot.captured.amountDelta shouldBe BigDecimal("500")
        balanceSlot.captured.balanceBefore shouldBe BigDecimal.ZERO
        balanceSlot.captured.balanceAfter shouldBe BigDecimal("500")
        balanceSlot.captured.idempotencyKey shouldBe subscriptionId
        balanceSlot.captured.sourceRef shouldBe subscriptionId
        balanceSlot.captured.sourceType shouldBe BalanceSourceType.CHARGEBEE
    }

    "resolver returns null — nothing written" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "subscription_created", any()) } returns null

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>(relaxUnitFun = true)
        val handler = SubscriptionCreatedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            chargebeePriceMappingRepository, billingBalanceHistoryRepository, billingProductCatalogRepository,
            billingAccountResolver, billingProfileMessageProducer, chargebeeApiAdapter
        )
        handler.handleEvent(event())

        coVerify(exactly = 0) { billingSubscriptionRepository.save(any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
        coVerify(exactly = 0) { billingPlanHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }
    }

    "price mapping not found — acknowledges event and writes nothing" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "subscription_created", any()) } returns account
        coEvery { chargebeePriceMappingRepository.findByChargebeeItemPriceIdAndIsActiveTrue(itemPriceId) } returns null

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>(relaxUnitFun = true)
        val handler = SubscriptionCreatedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            chargebeePriceMappingRepository, billingBalanceHistoryRepository, billingProductCatalogRepository,
            billingAccountResolver, billingProfileMessageProducer, chargebeeApiAdapter
        )
        handler.handleEvent(event())

        coVerify(exactly = 0) { billingSubscriptionRepository.save(any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
        coVerify(exactly = 0) { billingPlanHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }
    }

    "existing subscription is updated, not inserted, and no credit grant" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        val existingSub = BillingSubscription(
            id = 7L,
            billingAccountId = 42L,
            chargebeeSubscriptionId = subscriptionId,
            planCode = "old_plan",
            status = BillingPlanStatus.ACTIVE
        )
        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "subscription_created", any()) } returns account
        coEvery { chargebeePriceMappingRepository.findByChargebeeItemPriceIdAndIsActiveTrue(itemPriceId) } returns priceMapping
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns existingSub
        coEvery { billingSubscriptionRepository.findAllByBillingAccountIdAndCancelledAtIsNull(42L) } returns emptyList()
        coEvery { billingSubscriptionRepository.update(any()) } answers { firstArg() }
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }
        coEvery { billingPlanHistoryRepository.save(any()) } answers { firstArg<BillingPlanHistory>().copy(id = 99L) }

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>(relaxUnitFun = true)
        val handler = SubscriptionCreatedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            chargebeePriceMappingRepository, billingBalanceHistoryRepository, billingProductCatalogRepository,
            billingAccountResolver, billingProfileMessageProducer, chargebeeApiAdapter
        )
        handler.handleEvent(event())

        coVerify(exactly = 1) { billingSubscriptionRepository.update(any()) }
        coVerify(exactly = 0) { billingSubscriptionRepository.save(any()) }
        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }
    }

    "grantTrigger != subscription_created — skips credit grant but still writes sub and history" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "subscription_created", any()) } returns account
        coEvery { chargebeePriceMappingRepository.findByChargebeeItemPriceIdAndIsActiveTrue(itemPriceId) } returns
            priceMapping.copy(grantTrigger = GrantTrigger.PAYMENT_SUCCEEDED)
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns null
        coEvery { billingSubscriptionRepository.findAllByBillingAccountIdAndCancelledAtIsNull(42L) } returns emptyList()
        coEvery { billingSubscriptionRepository.save(any()) } answers { firstArg<BillingSubscription>().copy(id = 7L) }
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }
        coEvery { billingPlanHistoryRepository.save(any()) } answers { firstArg<BillingPlanHistory>().copy(id = 99L) }

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>(relaxUnitFun = true)
        val handler = SubscriptionCreatedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            chargebeePriceMappingRepository, billingBalanceHistoryRepository, billingProductCatalogRepository,
            billingAccountResolver, billingProfileMessageProducer, chargebeeApiAdapter
        )
        handler.handleEvent(event(status = "active"))

        coVerify(exactly = 1) { billingSubscriptionRepository.save(any()) }
        coVerify(exactly = 1) { billingPlanHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }

        val accountSlot = slot<BillingAccount>()
        coVerify { billingAccountRepository.update(capture(accountSlot)) }
        accountSlot.captured.currentBalance shouldBe BigDecimal.ZERO
    }

    "event already processed — early return, nothing written" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId("evt_1") } returns true

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>(relaxUnitFun = true)
        val handler = SubscriptionCreatedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            chargebeePriceMappingRepository, billingBalanceHistoryRepository, billingProductCatalogRepository,
            billingAccountResolver, billingProfileMessageProducer, chargebeeApiAdapter
        )
        handler.handleEvent(event(status = "active"))

        coVerify(exactly = 0) { billingAccountResolver.findOrCreate(any(), any(), any(), any()) }
        coVerify(exactly = 0) { billingSubscriptionRepository.save(any()) }
        coVerify(exactly = 0) { billingSubscriptionRepository.update(any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
        coVerify(exactly = 0) { billingPlanHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }
    }

    "idempotency hit — grant skipped, subscription still persisted" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "subscription_created", any()) } returns account
        coEvery { chargebeePriceMappingRepository.findByChargebeeItemPriceIdAndIsActiveTrue(itemPriceId) } returns priceMapping
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns null
        coEvery { billingSubscriptionRepository.findAllByBillingAccountIdAndCancelledAtIsNull(42L) } returns emptyList()
        coEvery { billingSubscriptionRepository.save(any()) } answers { firstArg<BillingSubscription>().copy(id = 7L) }
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }
        coEvery { billingPlanHistoryRepository.save(any()) } answers { firstArg<BillingPlanHistory>().copy(id = 99L) }
        coEvery { billingBalanceHistoryRepository.existsByIdempotencyKey(subscriptionId) } returns true

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>(relaxUnitFun = true)
        val handler = SubscriptionCreatedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            chargebeePriceMappingRepository, billingBalanceHistoryRepository, billingProductCatalogRepository,
            billingAccountResolver, billingProfileMessageProducer, chargebeeApiAdapter
        )
        handler.handleEvent(event(status = "active"))

        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }

        val accountSlot = slot<BillingAccount>()
        coVerify { billingAccountRepository.update(capture(accountSlot)) }
        accountSlot.captured.currentBalance shouldBe BigDecimal.ZERO
    }

    "cancels prior active subscriptions (other than the new one) on resubscribe" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>(relaxUnitFun = true)
        val priorSubscription = BillingSubscription(
            id = 5L,
            billingAccountId = 42L,
            chargebeeSubscriptionId = "sub_prior",
            planCode = "practice_10",
            status = BillingPlanStatus.ACTIVE,
        )
        val newSubscription = BillingSubscription(
            id = 7L,
            billingAccountId = 42L,
            chargebeeSubscriptionId = subscriptionId,
            planCode = "pro_monthly",
            status = BillingPlanStatus.ACTIVE,
        )

        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "subscription_created", any()) } returns account
        coEvery { chargebeePriceMappingRepository.findByChargebeeItemPriceIdAndIsActiveTrue(itemPriceId) } returns priceMapping
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns null
        coEvery { billingSubscriptionRepository.save(any()) } returns newSubscription
        coEvery { billingSubscriptionRepository.findAllByBillingAccountIdAndCancelledAtIsNull(42L) } returns listOf(priorSubscription, newSubscription)
        coEvery { billingSubscriptionRepository.update(any()) } answers { firstArg() }
        coEvery { chargebeeApiAdapter.cancelSubscriptionIdempotent("sub_prior") } returns Unit
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }
        coEvery { billingPlanHistoryRepository.save(any()) } answers { firstArg<BillingPlanHistory>().copy(id = 99L) }
        coEvery { billingBalanceHistoryRepository.existsByIdempotencyKey(subscriptionId) } returns false
        coEvery { billingProductCatalogRepository.findByCode("pro_monthly") } returns catalog
        coEvery { billingBalanceHistoryRepository.save(any()) } answers { firstArg<BillingBalanceHistory>().copy(id = 200L) }

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = SubscriptionCreatedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            chargebeePriceMappingRepository, billingBalanceHistoryRepository, billingProductCatalogRepository,
            billingAccountResolver, billingProfileMessageProducer, chargebeeApiAdapter
        )
        handler.handleEvent(event(status = "active"))

        coVerify(exactly = 1) {
            chargebeeApiAdapter.cancelSubscriptionIdempotent("sub_prior")
        }
        coVerify(exactly = 0) {
            chargebeeApiAdapter.cancelSubscriptionIdempotent(subscriptionId)
        }
        val updateSlot = slot<BillingSubscription>()
        coVerify { billingSubscriptionRepository.update(capture(updateSlot)) }
        updateSlot.captured.id shouldBe 5L
        updateSlot.captured.status shouldBe BillingPlanStatus.CANCELLED
        updateSlot.captured.cancelledAt shouldNotBe null
    }

    "no prior active subs — Chargebee cancel not invoked" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingPlanHistoryRepository = mockk<BillingPlanHistoryRepository>()
        coEvery { billingPlanHistoryRepository.existsByChargebeeEventId(any()) } returns false
        val chargebeePriceMappingRepository = mockk<ChargebeePriceMappingRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver>()
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>(relaxUnitFun = true)
        val newSubscription = BillingSubscription(
            id = 7L,
            billingAccountId = 42L,
            chargebeeSubscriptionId = subscriptionId,
            planCode = "pro_monthly",
            status = BillingPlanStatus.ACTIVE,
        )

        coEvery { billingAccountResolver.findOrCreate(customerId, any(), "subscription_created", any()) } returns account
        coEvery { chargebeePriceMappingRepository.findByChargebeeItemPriceIdAndIsActiveTrue(itemPriceId) } returns priceMapping
        coEvery { billingSubscriptionRepository.findByChargebeeSubscriptionId(subscriptionId) } returns null
        coEvery { billingSubscriptionRepository.save(any()) } returns newSubscription
        coEvery { billingSubscriptionRepository.findAllByBillingAccountIdAndCancelledAtIsNull(42L) } returns listOf(newSubscription)
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }
        coEvery { billingPlanHistoryRepository.save(any()) } answers { firstArg<BillingPlanHistory>().copy(id = 99L) }
        coEvery { billingBalanceHistoryRepository.existsByIdempotencyKey(subscriptionId) } returns false
        coEvery { billingProductCatalogRepository.findByCode("pro_monthly") } returns catalog
        coEvery { billingBalanceHistoryRepository.save(any()) } answers { firstArg<BillingBalanceHistory>().copy(id = 200L) }

        val billingProfileMessageProducer = mockk<BillingProfileMessageProducer>(relaxUnitFun = true)
        val handler = SubscriptionCreatedHandler(
            billingAccountRepository, billingSubscriptionRepository, billingPlanHistoryRepository,
            chargebeePriceMappingRepository, billingBalanceHistoryRepository, billingProductCatalogRepository,
            billingAccountResolver, billingProfileMessageProducer, chargebeeApiAdapter
        )
        handler.handleEvent(event(status = "active"))

        coVerify(exactly = 0) { chargebeeApiAdapter.cancelSubscriptionIdempotent(any()) }
        coVerify(exactly = 0) { billingSubscriptionRepository.update(any()) }
    }
})
