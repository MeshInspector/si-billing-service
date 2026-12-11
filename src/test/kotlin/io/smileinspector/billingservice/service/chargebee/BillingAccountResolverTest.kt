package io.smileinspector.billingservice.service.chargebee

import com.fasterxml.jackson.databind.ObjectMapper
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BalanceSourceType
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingBalanceHistory
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.BillingProductCatalog
import io.smileinspector.billingservice.entity.OperationType
import io.smileinspector.billingservice.entity.ProductType
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import io.smileinspector.billingservice.repository.BillingProductCatalogRepository
import io.smileinspector.billingservice.util.ChargebeePassThru
import java.math.BigDecimal
import java.util.UUID

class BillingAccountResolverTest : StringSpec({

    val customerId = "cus_1"
    val eventType = "subscription_created"
    val eventId = "evt_1"

    "existing account by chargebee_customer_id is returned as-is" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val account = BillingAccount(
            id = 42L,
            accountUid = UUID.randomUUID(),
            chargebeeCustomerId = customerId,
            currentBalance = BigDecimal("10")
        )
        coEvery { billingAccountRepository.findByChargebeeCustomerId(customerId) } returns account

        val result = BillingAccountResolver(billingAccountRepository, mockk<BillingBalanceHistoryRepository>(), mockk<BillingProductCatalogRepository>(), ChargebeePassThru(ObjectMapper()))
            .findOrCreate(customerId, null, eventType, eventId)

        result shouldBe account
        coVerify(exactly = 0) { billingAccountRepository.save(any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
    }

    "no account and no accountUid in pass_thru — returns null" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        coEvery { billingAccountRepository.findByChargebeeCustomerId(customerId) } returns null

        val result = BillingAccountResolver(billingAccountRepository, mockk<BillingBalanceHistoryRepository>(), mockk<BillingProductCatalogRepository>(), ChargebeePassThru(ObjectMapper()))
            .findOrCreate(customerId, null, eventType, eventId)

        result shouldBe null
        coVerify(exactly = 0) { billingAccountRepository.save(any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
    }

    "invalid pass_thru JSON — returns null" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        coEvery { billingAccountRepository.findByChargebeeCustomerId(customerId) } returns null

        val result = BillingAccountResolver(billingAccountRepository, mockk<BillingBalanceHistoryRepository>(), mockk<BillingProductCatalogRepository>(), ChargebeePassThru(ObjectMapper()))
            .findOrCreate(customerId, "not-json", eventType, eventId)

        result shouldBe null
        coVerify(exactly = 0) { billingAccountRepository.save(any()) }
    }

    "account found by accountUid — links chargebee_customer_id via update" {
        val accountUid = UUID.randomUUID()
        val unlinked = BillingAccount(
            id = 55L,
            accountUid = accountUid,
            chargebeeCustomerId = null,
            currentBalance = BigDecimal("7")
        )
        val billingAccountRepository = mockk<BillingAccountRepository>()
        coEvery { billingAccountRepository.findByChargebeeCustomerId(customerId) } returns null
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns unlinked
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }

        val result = BillingAccountResolver(billingAccountRepository, mockk<BillingBalanceHistoryRepository>(), mockk<BillingProductCatalogRepository>(), ChargebeePassThru(ObjectMapper()))
            .findOrCreate(customerId, """{"accountUid":"$accountUid"}""", eventType, eventId)

        val updateSlot = slot<BillingAccount>()
        coVerify { billingAccountRepository.update(capture(updateSlot)) }
        updateSlot.captured.id shouldBe 55L
        updateSlot.captured.chargebeeCustomerId shouldBe customerId
        updateSlot.captured.currentBalance shouldBe BigDecimal("7")

        result?.chargebeeCustomerId shouldBe customerId
        coVerify(exactly = 0) { billingAccountRepository.save(any()) }
    }

    "no account anywhere, accountUid present — creates new account" {
        val accountUid = UUID.randomUUID()
        val billingAccountRepository = mockk<BillingAccountRepository>()
        coEvery { billingAccountRepository.findByChargebeeCustomerId(customerId) } returns null
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns null
        coEvery { billingAccountRepository.save(any()) } answers { firstArg<BillingAccount>().copy(id = 77L) }

        val result = BillingAccountResolver(billingAccountRepository, mockk<BillingBalanceHistoryRepository>(), mockk<BillingProductCatalogRepository>(), ChargebeePassThru(ObjectMapper()))
            .findOrCreate(customerId, """{"accountUid":"$accountUid","flow":"topup"}""", eventType, eventId)

        val saveSlot = slot<BillingAccount>()
        coVerify { billingAccountRepository.save(capture(saveSlot)) }
        saveSlot.captured.accountUid shouldBe accountUid
        saveSlot.captured.chargebeeCustomerId shouldBe customerId

        result?.id shouldBe 77L
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
    }

    "findOrCreateWithDefaultPlan returns existing account without inserting or granting the default plan" {
        val accountUid = UUID.randomUUID()
        val existing = BillingAccount(
            id = 33L,
            accountUid = accountUid,
            currentBalance = BigDecimal("42"),
        )
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns existing

        val result = BillingAccountResolver(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingProductCatalogRepository, ChargebeePassThru(ObjectMapper())
        ).findOrCreateWithDefaultPlan(accountUid)

        result.first shouldBe existing
        result.second shouldBe false
        coVerify(exactly = 0) { billingAccountRepository.insertIfAbsent(any(), any(), any(), any(), any()) }
        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingProductCatalogRepository.findByCode(any()) }
    }

    "findOrCreateWithDefaultPlan creates account with pay-as-you-go credits and writes the grant history when not found" {
        val accountUid = UUID.randomUUID()
        val defaultProduct = BillingProductCatalog(
            code = "pay_as_you_go",
            name = "Pay As You Go",
            creditsAmount = BigDecimal("50"),
            productType = ProductType.PAY_AS_YOU_GO,
        )
        val createdAccount = BillingAccount(
            id = 88L,
            accountUid = accountUid,
            currentBalance = BigDecimal("50"),
            accessStatus = AccessStatus.ACTIVE,
        )
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns null andThen createdAccount
        coEvery { billingProductCatalogRepository.findByCode("pay_as_you_go") } returns defaultProduct
        coEvery {
            billingAccountRepository.insertIfAbsent(
                accountUid,
                BigDecimal("50"),
                AccessStatus.ACTIVE.name,
                "pay_as_you_go",
                BillingPlanStatus.ACTIVE.name,
            )
        } returns 1
        coEvery { billingBalanceHistoryRepository.save(any()) } answers { firstArg<BillingBalanceHistory>().copy(id = 100L) }

        val result = BillingAccountResolver(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingProductCatalogRepository, ChargebeePassThru(ObjectMapper())
        ).findOrCreateWithDefaultPlan(accountUid)

        result.first shouldBe createdAccount
        result.second shouldBe true

        val historySlot = slot<BillingBalanceHistory>()
        coVerify { billingBalanceHistoryRepository.save(capture(historySlot)) }
        historySlot.captured.billingAccountId shouldBe 88L
        historySlot.captured.operationType shouldBe OperationType.PAY_AS_YOU_GO_GRANT
        historySlot.captured.amountDelta shouldBe BigDecimal("50")
        historySlot.captured.balanceBefore shouldBe BigDecimal.ZERO
        historySlot.captured.balanceAfter shouldBe BigDecimal("50")
        historySlot.captured.sourceType shouldBe BalanceSourceType.PAY_AS_YOU_GO
        historySlot.captured.productCode shouldBe "pay_as_you_go"
        historySlot.captured.idempotencyKey shouldBe null
    }

    "findOrCreateWithDefaultPlan does NOT write grant history when concurrent insert lost the race" {
        // Race-loser path: insertIfAbsent returns 0 — the grant must NOT be applied twice.
        val accountUid = UUID.randomUUID()
        val defaultProduct = BillingProductCatalog(
            code = "pay_as_you_go",
            name = "Pay As You Go",
            creditsAmount = BigDecimal("50"),
            productType = ProductType.PAY_AS_YOU_GO,
        )
        val existingFromOther = BillingAccount(
            id = 99L,
            accountUid = accountUid,
            currentBalance = BigDecimal("50"),
        )
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns null andThen existingFromOther
        coEvery { billingProductCatalogRepository.findByCode("pay_as_you_go") } returns defaultProduct
        coEvery {
            billingAccountRepository.insertIfAbsent(
                accountUid,
                BigDecimal("50"),
                AccessStatus.ACTIVE.name,
                "pay_as_you_go",
                BillingPlanStatus.ACTIVE.name,
            )
        } returns 0

        val result = BillingAccountResolver(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingProductCatalogRepository, ChargebeePassThru(ObjectMapper())
        ).findOrCreateWithDefaultPlan(accountUid)

        result.first shouldBe existingFromOther
        result.second shouldBe false
        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }
    }
})
