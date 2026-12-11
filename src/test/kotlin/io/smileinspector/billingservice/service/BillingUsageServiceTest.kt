package io.smileinspector.billingservice.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import io.smileinspector.billingservice.client.UsersApiClient
import io.smileinspector.billingservice.client.dto.UserUidsRequest
import io.smileinspector.billingservice.client.dto.UserUidsResponse
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BalanceSourceType
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingBalanceHistory
import io.smileinspector.billingservice.entity.BillingOperationCatalog
import io.smileinspector.billingservice.entity.BillingOperationPriceOverride
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.exceptions.InsufficientBalanceException
import io.micronaut.data.model.Page
import io.micronaut.data.model.Pageable
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import io.smileinspector.billingservice.repository.BillingOperationCatalogRepository
import io.smileinspector.billingservice.repository.BillingOperationPriceOverrideRepository
import io.smileinspector.billingservice.service.billingprofile.BillingProfileMessageProducer
import io.smileinspector.billingservice.service.chargebee.BillingAccountResolver
import java.math.BigDecimal
import java.time.Duration
import java.time.OffsetDateTime
import java.util.UUID

class BillingUsageServiceTest : StringSpec({

    val accountUid = UUID.fromString("11111111-1111-1111-1111-111111111111")
    val actorUserUid = UUID.fromString("99999999-9999-9999-9999-999999999999")
    val accountId = 42L
    val operationCode = "ai_case_analysis"
    val idempotencyKey = "req-001"

    fun account(balance: String = "100") = BillingAccount(
        id = accountId,
        accountUid = accountUid,
        chargebeeCustomerId = "cus_x",
        currentBalance = BigDecimal(balance),
        currentPlanCode = "pay_as_you_go",
        currentPlanStatus = BillingPlanStatus.ACTIVE,
        accessStatus = AccessStatus.ACTIVE
    )

    val catalog = BillingOperationCatalog(
        operationCode = operationCode,
        name = "AI case analysis",
        defaultCreditsCost = BigDecimal("10")
    )

    fun newService(
        billingAccountRepository: BillingAccountRepository,
        billingBalanceHistoryRepository: BillingBalanceHistoryRepository,
        billingOperationCatalogRepository: BillingOperationCatalogRepository,
        billingOperationPriceOverrideRepository: BillingOperationPriceOverrideRepository,
        billingAccountResolver: BillingAccountResolver = mockk {
            coEvery { findOrCreateWithDefaultPlan(accountUid) } returns (account() to false)
        },
        billingProfileMessageProducer: BillingProfileMessageProducer = mockk(relaxUnitFun = true),
        usersApiClient: UsersApiClient = mockk {
            coEvery { getUsersByUids(any()) } returns UserUidsResponse(emptyList())
        },
    ) = BillingUsageService(
        billingAccountRepository,
        billingBalanceHistoryRepository,
        billingOperationCatalogRepository,
        billingOperationPriceOverrideRepository,
        billingAccountResolver,
        billingProfileMessageProducer,
        ActorUserService(usersApiClient),
        Duration.ofHours(1)
    )

    "happy path with default price — debits balance and writes history" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingOperationCatalogRepository = mockk<BillingOperationCatalogRepository>()
        val billingOperationPriceOverrideRepository = mockk<BillingOperationPriceOverrideRepository>()

        coEvery { billingBalanceHistoryRepository.findByIdempotencyKey(idempotencyKey) } returns null
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns account("100")
        coEvery { billingOperationCatalogRepository.findByOperationCodeAndIsActiveTrue(operationCode) } returns catalog
        coEvery {
            billingOperationPriceOverrideRepository.findByBillingAccountIdAndOperationCode(accountId, operationCode)
        } returns null
        coEvery { billingAccountRepository.findByIdForUpdate(accountId) } returns account("100")
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }
        coEvery { billingBalanceHistoryRepository.save(any()) } answers { firstArg<BillingBalanceHistory>().copy(id = 7L) }

        val service = newService(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingOperationCatalogRepository, billingOperationPriceOverrideRepository
        )
        val result = service.performOperation(accountUid, actorUserUid, operationCode, idempotencyKey, sourceReference = "case_42")

        result.chargedCredits shouldBe BigDecimal("10")
        result.balanceAfter shouldBe BigDecimal("90")

        val historySlot = slot<BillingBalanceHistory>()
        coVerify { billingBalanceHistoryRepository.save(capture(historySlot)) }
        historySlot.captured.operationType shouldBe operationCode
        historySlot.captured.amountDelta shouldBe BigDecimal("-10")
        historySlot.captured.balanceBefore shouldBe BigDecimal("100")
        historySlot.captured.balanceAfter shouldBe BigDecimal("90")
        historySlot.captured.sourceType shouldBe BalanceSourceType.USAGE
        historySlot.captured.sourceRef shouldBe "case_42"
        historySlot.captured.idempotencyKey shouldBe idempotencyKey
        historySlot.captured.actorUserUid shouldBe actorUserUid
        historySlot.captured.productCode shouldBe null

        val accountSlot = slot<BillingAccount>()
        coVerify { billingAccountRepository.update(capture(accountSlot)) }
        accountSlot.captured.currentBalance shouldBe BigDecimal("90")
    }

    "override price applies when present" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingOperationCatalogRepository = mockk<BillingOperationCatalogRepository>()
        val billingOperationPriceOverrideRepository = mockk<BillingOperationPriceOverrideRepository>()

        val override = BillingOperationPriceOverride(
            id = 1L,
            billingAccountId = accountId,
            operationCode = operationCode,
            creditsCost = BigDecimal("3")
        )

        coEvery { billingBalanceHistoryRepository.findByIdempotencyKey(idempotencyKey) } returns null
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns account("100")
        coEvery { billingOperationCatalogRepository.findByOperationCodeAndIsActiveTrue(operationCode) } returns catalog
        coEvery {
            billingOperationPriceOverrideRepository.findByBillingAccountIdAndOperationCode(accountId, operationCode)
        } returns override
        coEvery { billingAccountRepository.findByIdForUpdate(accountId) } returns account("100")
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }
        coEvery { billingBalanceHistoryRepository.save(any()) } answers { firstArg<BillingBalanceHistory>().copy(id = 8L) }

        val service = newService(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingOperationCatalogRepository, billingOperationPriceOverrideRepository
        )
        val result = service.performOperation(accountUid, actorUserUid, operationCode, idempotencyKey)

        result.chargedCredits shouldBe BigDecimal("3")
        result.balanceAfter shouldBe BigDecimal("97")

        val historySlot = slot<BillingBalanceHistory>()
        coVerify { billingBalanceHistoryRepository.save(capture(historySlot)) }
        historySlot.captured.amountDelta shouldBe BigDecimal("-3")
    }

    "first operation that exceeds balance is allowed — balance dips into negative" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingOperationCatalogRepository = mockk<BillingOperationCatalogRepository>()
        val billingOperationPriceOverrideRepository = mockk<BillingOperationPriceOverrideRepository>()

        coEvery { billingBalanceHistoryRepository.findByIdempotencyKey(idempotencyKey) } returns null
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns account("5")
        coEvery { billingOperationCatalogRepository.findByOperationCodeAndIsActiveTrue(operationCode) } returns catalog
        coEvery {
            billingOperationPriceOverrideRepository.findByBillingAccountIdAndOperationCode(accountId, operationCode)
        } returns null
        coEvery { billingAccountRepository.findByIdForUpdate(accountId) } returns account("5")
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }
        coEvery { billingBalanceHistoryRepository.save(any()) } answers { firstArg<BillingBalanceHistory>().copy(id = 11L) }

        val service = newService(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingOperationCatalogRepository, billingOperationPriceOverrideRepository
        )
        val result = service.performOperation(accountUid, actorUserUid, operationCode, idempotencyKey)

        result.chargedCredits shouldBe BigDecimal("10")
        result.balanceAfter shouldBe BigDecimal("-5")

        val historySlot = slot<BillingBalanceHistory>()
        coVerify { billingBalanceHistoryRepository.save(capture(historySlot)) }
        historySlot.captured.amountDelta shouldBe BigDecimal("-10")
        historySlot.captured.balanceBefore shouldBe BigDecimal("5")
        historySlot.captured.balanceAfter shouldBe BigDecimal("-5")

        val accountSlot = slot<BillingAccount>()
        coVerify { billingAccountRepository.update(capture(accountSlot)) }
        accountSlot.captured.currentBalance shouldBe BigDecimal("-5")
    }

    "operation rejected with InsufficientBalanceException when balance is already negative" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingOperationCatalogRepository = mockk<BillingOperationCatalogRepository>()
        val billingOperationPriceOverrideRepository = mockk<BillingOperationPriceOverrideRepository>()

        coEvery { billingBalanceHistoryRepository.findByIdempotencyKey(idempotencyKey) } returns null
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns account("-1")
        coEvery { billingOperationCatalogRepository.findByOperationCodeAndIsActiveTrue(operationCode) } returns catalog
        coEvery {
            billingOperationPriceOverrideRepository.findByBillingAccountIdAndOperationCode(accountId, operationCode)
        } returns null
        coEvery { billingAccountRepository.findByIdForUpdate(accountId) } returns account("-1")

        val service = newService(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingOperationCatalogRepository, billingOperationPriceOverrideRepository
        )

        shouldThrow<InsufficientBalanceException> {
            service.performOperation(accountUid, actorUserUid, operationCode, idempotencyKey)
        }

        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
    }

    "operation allowed when balance is exactly zero — balance goes negative" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingOperationCatalogRepository = mockk<BillingOperationCatalogRepository>()
        val billingOperationPriceOverrideRepository = mockk<BillingOperationPriceOverrideRepository>()

        coEvery { billingBalanceHistoryRepository.findByIdempotencyKey(idempotencyKey) } returns null
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns account("0")
        coEvery { billingOperationCatalogRepository.findByOperationCodeAndIsActiveTrue(operationCode) } returns catalog
        coEvery {
            billingOperationPriceOverrideRepository.findByBillingAccountIdAndOperationCode(accountId, operationCode)
        } returns null
        coEvery { billingAccountRepository.findByIdForUpdate(accountId) } returns account("0")
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }
        coEvery { billingBalanceHistoryRepository.save(any()) } answers { firstArg<BillingBalanceHistory>().copy(id = 12L) }

        val service = newService(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingOperationCatalogRepository, billingOperationPriceOverrideRepository
        )
        val result = service.performOperation(accountUid, actorUserUid, operationCode, idempotencyKey)

        result.balanceAfter shouldBe BigDecimal("-10")
    }

    "zero-price operation bypasses the balance check even when balance is already negative" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingOperationCatalogRepository = mockk<BillingOperationCatalogRepository>()
        val billingOperationPriceOverrideRepository = mockk<BillingOperationPriceOverrideRepository>()

        val freeCatalog = BillingOperationCatalog(
            operationCode = operationCode,
            name = "Case Export: Model Preparation",
            defaultCreditsCost = BigDecimal.ZERO
        )

        coEvery { billingBalanceHistoryRepository.findByIdempotencyKey(idempotencyKey) } returns null
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns account("-50")
        coEvery { billingOperationCatalogRepository.findByOperationCodeAndIsActiveTrue(operationCode) } returns freeCatalog
        coEvery {
            billingOperationPriceOverrideRepository.findByBillingAccountIdAndOperationCode(accountId, operationCode)
        } returns null
        coEvery { billingAccountRepository.findByIdForUpdate(accountId) } returns account("-50")
        coEvery { billingBalanceHistoryRepository.save(any()) } answers { firstArg<BillingBalanceHistory>().copy(id = 13L) }

        val service = newService(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingOperationCatalogRepository, billingOperationPriceOverrideRepository
        )
        val result = service.performOperation(accountUid, actorUserUid, operationCode, idempotencyKey)

        result.chargedCredits shouldBe BigDecimal.ZERO
        result.balanceAfter shouldBe BigDecimal("-50")

        val historySlot = slot<BillingBalanceHistory>()
        coVerify { billingBalanceHistoryRepository.save(capture(historySlot)) }
        historySlot.captured.amountDelta shouldBe BigDecimal.ZERO
        historySlot.captured.balanceBefore shouldBe BigDecimal("-50")
        historySlot.captured.balanceAfter shouldBe BigDecimal("-50")
        historySlot.captured.sourceType shouldBe BalanceSourceType.USAGE

        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
    }

    "idempotency hit returns existing result without writing again" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingOperationCatalogRepository = mockk<BillingOperationCatalogRepository>()
        val billingOperationPriceOverrideRepository = mockk<BillingOperationPriceOverrideRepository>()

        val existing = BillingBalanceHistory(
            id = 99L,
            billingAccountId = accountId,
            operationType = operationCode,
            amountDelta = BigDecimal("-10"),
            balanceBefore = BigDecimal("100"),
            balanceAfter = BigDecimal("90"),
            sourceType = BalanceSourceType.USAGE,
            sourceRef = "case_42",
            idempotencyKey = idempotencyKey
        )

        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns account()
        coEvery { billingBalanceHistoryRepository.findByIdempotencyKey(idempotencyKey) } returns existing

        val service = newService(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingOperationCatalogRepository, billingOperationPriceOverrideRepository
        )
        val result = service.performOperation(accountUid, actorUserUid, operationCode, idempotencyKey, sourceReference = "case_42")

        result.chargedCredits shouldBe BigDecimal("10")
        result.balanceAfter shouldBe BigDecimal("90")

        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
        coVerify(exactly = 0) { billingAccountRepository.findByIdForUpdate(any()) }
    }

    "unknown or inactive operation throws IllegalArgumentException" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingOperationCatalogRepository = mockk<BillingOperationCatalogRepository>()
        val billingOperationPriceOverrideRepository = mockk<BillingOperationPriceOverrideRepository>()

        coEvery { billingBalanceHistoryRepository.findByIdempotencyKey(idempotencyKey) } returns null
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns account("100")
        coEvery { billingOperationCatalogRepository.findByOperationCodeAndIsActiveTrue(operationCode) } returns null

        val service = newService(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingOperationCatalogRepository, billingOperationPriceOverrideRepository
        )

        shouldThrow<IllegalArgumentException> {
            service.performOperation(accountUid, actorUserUid, operationCode, idempotencyKey)
        }

        coVerify(exactly = 0) { billingBalanceHistoryRepository.save(any()) }
        coVerify(exactly = 0) { billingAccountRepository.update(any()) }
    }

    "missing billing account is lazy-created and operation proceeds" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingOperationCatalogRepository = mockk<BillingOperationCatalogRepository>()
        val billingOperationPriceOverrideRepository = mockk<BillingOperationPriceOverrideRepository>()
        val billingAccountResolver = mockk<BillingAccountResolver> {
            coEvery { findOrCreateWithDefaultPlan(accountUid) } returns (account("5") to false)
        }

        coEvery { billingBalanceHistoryRepository.findByIdempotencyKey(idempotencyKey) } returns null
        coEvery { billingOperationCatalogRepository.findByOperationCodeAndIsActiveTrue(operationCode) } returns catalog
        coEvery {
            billingOperationPriceOverrideRepository.findByBillingAccountIdAndOperationCode(accountId, operationCode)
        } returns null
        coEvery { billingAccountRepository.findByIdForUpdate(accountId) } returns account("5")
        coEvery { billingAccountRepository.update(any()) } answers { firstArg() }
        coEvery { billingBalanceHistoryRepository.save(any()) } answers { firstArg<BillingBalanceHistory>().copy(id = 13L) }

        val service = newService(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingOperationCatalogRepository, billingOperationPriceOverrideRepository,
            billingAccountResolver
        )
        val result = service.performOperation(accountUid, actorUserUid, operationCode, idempotencyKey)

        result.balanceAfter shouldBe BigDecimal("-5")
        coVerify(exactly = 1) { billingAccountResolver.findOrCreateWithDefaultPlan(accountUid) }
        coVerify(exactly = 1) { billingBalanceHistoryRepository.save(any()) }
        coVerify(exactly = 1) { billingAccountRepository.update(any()) }
    }

    "listOperationsBySourceRef maps entries scoped to caller account" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingOperationCatalogRepository = mockk<BillingOperationCatalogRepository>()
        val billingOperationPriceOverrideRepository = mockk<BillingOperationPriceOverrideRepository>()

        val sourceRef = "case_42"
        val now = OffsetDateTime.parse("2026-05-07T12:00:00Z")
        val billingBalanceHistory = BillingBalanceHistory(
            id = 1L,
            billingAccountId = accountId,
            operationType = operationCode,
            amountDelta = BigDecimal("-10"),
            balanceBefore = BigDecimal("100"),
            balanceAfter = BigDecimal("90"),
            sourceType = BalanceSourceType.USAGE,
            sourceRef = sourceRef,
            idempotencyKey = "req-001",
            reason = null,
            createdAt = now,
        )

        val pageable = Pageable.from(0, 10)
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns account()
        coEvery {
            billingBalanceHistoryRepository.findByBillingAccountIdAndSourceRefOrderByCreatedAtDesc(
                accountId, sourceRef, pageable
            )
        } returns Page.of(listOf(billingBalanceHistory), pageable, 1L)

        val service = newService(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingOperationCatalogRepository, billingOperationPriceOverrideRepository
        )

        val result = service.listOperationsBySourceRef(accountUid, sourceRef, pageable)

        result.totalCount shouldBe 1L
        result.page shouldBe 0
        result.pageSize shouldBe 10
        result.items.size shouldBe 1
        result.items[0].operationType shouldBe operationCode
        result.items[0].sourceType shouldBe BalanceSourceType.USAGE
        result.items[0].amountDelta shouldBe BigDecimal("-10")
        result.items[0].balanceBefore shouldBe BigDecimal("100")
        result.items[0].balanceAfter shouldBe BigDecimal("90")
        result.items[0].reason shouldBe null
        result.items[0].createdAt shouldBe now
    }

    "listOperationsBySourceRef returns empty list when nothing matches" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingOperationCatalogRepository = mockk<BillingOperationCatalogRepository>()
        val billingOperationPriceOverrideRepository = mockk<BillingOperationPriceOverrideRepository>()

        val pageable = Pageable.from(0, 10)
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns account()
        coEvery {
            billingBalanceHistoryRepository.findByBillingAccountIdAndSourceRefOrderByCreatedAtDesc(
                accountId, "case_unknown", pageable
            )
        } returns Page.of(emptyList(), pageable, 0L)

        val service = newService(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingOperationCatalogRepository, billingOperationPriceOverrideRepository
        )

        val result = service.listOperationsBySourceRef(accountUid, "case_unknown", pageable)

        result.totalCount shouldBe 0L
        result.items shouldBe emptyList()
    }

    "listOperationsByAccountUid populates actorUserName from users-api, falling back to email" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingOperationCatalogRepository = mockk<BillingOperationCatalogRepository>()
        val billingOperationPriceOverrideRepository = mockk<BillingOperationPriceOverrideRepository>()

        val withName = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa")
        val withoutName = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb")
        val unknown = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc")
        val now = OffsetDateTime.parse("2026-05-07T12:00:00Z")
        val rowFullName = BillingBalanceHistory(
            id = 1L, billingAccountId = accountId, operationType = "MANUAL_ADJUSTMENT",
            amountDelta = BigDecimal("10"), balanceBefore = BigDecimal("0"), balanceAfter = BigDecimal("10"),
            sourceType = BalanceSourceType.MANUAL, actorUserUid = withName, createdAt = now,
        )
        val rowEmailFallback = BillingBalanceHistory(
            id = 2L, billingAccountId = accountId, operationType = "MANUAL_ADJUSTMENT",
            amountDelta = BigDecimal("5"), balanceBefore = BigDecimal("10"), balanceAfter = BigDecimal("15"),
            sourceType = BalanceSourceType.MANUAL, actorUserUid = withoutName, createdAt = now,
        )
        val rowUnknownActor = BillingBalanceHistory(
            id = 3L, billingAccountId = accountId, operationType = "MANUAL_ADJUSTMENT",
            amountDelta = BigDecimal("1"), balanceBefore = BigDecimal("15"), balanceAfter = BigDecimal("16"),
            sourceType = BalanceSourceType.MANUAL, actorUserUid = unknown, createdAt = now,
        )
        val rowNoActor = BillingBalanceHistory(
            id = 4L, billingAccountId = accountId, operationType = "ai_case_analysis",
            amountDelta = BigDecimal("-3"), balanceBefore = BigDecimal("16"), balanceAfter = BigDecimal("13"),
            sourceType = BalanceSourceType.USAGE, actorUserUid = null, createdAt = now,
        )
        val pageable = Pageable.from(0, 10)
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns account()
        coEvery {
            billingBalanceHistoryRepository.findByBillingAccountIdOrderByCreatedAtDesc(accountId, pageable)
        } returns Page.of(listOf(rowFullName, rowEmailFallback, rowUnknownActor, rowNoActor), pageable, 4L)

        val usersApiClient = mockk<UsersApiClient> {
            coEvery { getUsersByUids(any()) } returns UserUidsResponse(
                listOf(
                    UserUidsResponse.User(uid = withName, firstName = "Ada", lastName = "Lovelace", email = "ada@example.com"),
                    UserUidsResponse.User(uid = withoutName, firstName = null, lastName = "Hopper", email = "grace@example.com"),
                )
            )
        }

        val service = newService(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingOperationCatalogRepository, billingOperationPriceOverrideRepository,
            usersApiClient = usersApiClient,
        )

        val result = service.listOperationsByAccountUid(accountUid, pageable)

        result.items[0].actorUserName shouldBe "Ada Lovelace"
        result.items[1].actorUserName shouldBe "grace@example.com"
        result.items[2].actorUserName shouldBe null
        result.items[3].actorUserName shouldBe null

        coVerify(exactly = 1) {
            usersApiClient.getUsersByUids(match { it.uids.toSet() == setOf(withName, withoutName, unknown) })
        }
    }

    "listOperationsByAccountUid skips users-api call when no actor uids are present" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingOperationCatalogRepository = mockk<BillingOperationCatalogRepository>()
        val billingOperationPriceOverrideRepository = mockk<BillingOperationPriceOverrideRepository>()

        val pageable = Pageable.from(0, 10)
        val row = BillingBalanceHistory(
            id = 1L, billingAccountId = accountId, operationType = "ai_case_analysis",
            amountDelta = BigDecimal("-1"), balanceBefore = BigDecimal("10"), balanceAfter = BigDecimal("9"),
            sourceType = BalanceSourceType.USAGE, actorUserUid = null,
            createdAt = OffsetDateTime.parse("2026-05-07T12:00:00Z"),
        )
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns account()
        coEvery {
            billingBalanceHistoryRepository.findByBillingAccountIdOrderByCreatedAtDesc(accountId, pageable)
        } returns Page.of(listOf(row), pageable, 1L)

        val usersApiClient = mockk<UsersApiClient>()

        val service = newService(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingOperationCatalogRepository, billingOperationPriceOverrideRepository,
            usersApiClient = usersApiClient,
        )

        service.listOperationsByAccountUid(accountUid, pageable).items[0].actorUserName shouldBe null

        coVerify(exactly = 0) { usersApiClient.getUsersByUids(any()) }
    }

    "listOperationsByAccountUid maps full account history scoped to caller account" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingOperationCatalogRepository = mockk<BillingOperationCatalogRepository>()
        val billingOperationPriceOverrideRepository = mockk<BillingOperationPriceOverrideRepository>()

        val now = OffsetDateTime.parse("2026-05-07T12:00:00Z")
        val trialRow = BillingBalanceHistory(
            id = 1L,
            billingAccountId = accountId,
            operationType = "TRIAL_GRANT",
            amountDelta = BigDecimal("50"),
            balanceBefore = BigDecimal.ZERO,
            balanceAfter = BigDecimal("50"),
            sourceType = BalanceSourceType.TRIAL,
            productCode = "trial",
            reason = "Initial trial plan grant",
            createdAt = now.minusMinutes(10),
        )
        val usageRow = BillingBalanceHistory(
            id = 2L,
            billingAccountId = accountId,
            operationType = operationCode,
            amountDelta = BigDecimal("-3"),
            balanceBefore = BigDecimal("50"),
            balanceAfter = BigDecimal("47"),
            sourceType = BalanceSourceType.USAGE,
            sourceRef = "case_42",
            idempotencyKey = "req-001",
            reason = null,
            createdAt = now,
        )

        val pageable = Pageable.from(0, 10)
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns account()
        coEvery {
            billingBalanceHistoryRepository.findByBillingAccountIdOrderByCreatedAtDesc(accountId, pageable)
        } returns Page.of(listOf(usageRow, trialRow), pageable, 2L)

        val service = newService(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingOperationCatalogRepository, billingOperationPriceOverrideRepository
        )

        val result = service.listOperationsByAccountUid(accountUid, pageable)

        result.totalCount shouldBe 2L
        result.page shouldBe 0
        result.pageSize shouldBe 10
        result.items.size shouldBe 2
        result.items[0].sourceType shouldBe BalanceSourceType.USAGE
        result.items[0].amountDelta shouldBe BigDecimal("-3")
        result.items[0].reason shouldBe null
        result.items[1].sourceType shouldBe BalanceSourceType.TRIAL
        result.items[1].amountDelta shouldBe BigDecimal("50")
        result.items[1].reason shouldBe "Initial trial plan grant"
    }

    "listOperationsByAccountUid totalCount is full account count even when page returns fewer rows" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingOperationCatalogRepository = mockk<BillingOperationCatalogRepository>()
        val billingOperationPriceOverrideRepository = mockk<BillingOperationPriceOverrideRepository>()

        val row = BillingBalanceHistory(
            id = 1L,
            billingAccountId = accountId,
            operationType = operationCode,
            amountDelta = BigDecimal("-1"),
            balanceBefore = BigDecimal("100"),
            balanceAfter = BigDecimal("99"),
            sourceType = BalanceSourceType.USAGE,
            createdAt = OffsetDateTime.parse("2026-05-07T12:00:00Z"),
        )
        val pageable = Pageable.from(2, 10)
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns account()
        coEvery {
            billingBalanceHistoryRepository.findByBillingAccountIdOrderByCreatedAtDesc(accountId, pageable)
        } returns Page.of(listOf(row), pageable, 137L)

        val service = newService(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingOperationCatalogRepository, billingOperationPriceOverrideRepository
        )

        val result = service.listOperationsByAccountUid(accountUid, pageable)

        result.totalCount shouldBe 137L
        result.page shouldBe 2
        result.pageSize shouldBe 10
        result.items.size shouldBe 1
    }

    "listOperationsByAccountUid returns empty page when offset is past the end" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingOperationCatalogRepository = mockk<BillingOperationCatalogRepository>()
        val billingOperationPriceOverrideRepository = mockk<BillingOperationPriceOverrideRepository>()

        val pageable = Pageable.from(0, 10)
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns account()
        coEvery {
            billingBalanceHistoryRepository.findByBillingAccountIdOrderByCreatedAtDesc(accountId, pageable)
        } returns Page.of(emptyList(), pageable, 0L)

        val service = newService(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingOperationCatalogRepository, billingOperationPriceOverrideRepository
        )

        val result = service.listOperationsByAccountUid(accountUid, pageable)

        result.totalCount shouldBe 0L
        result.items shouldBe emptyList()
    }

    "listOperationsByAccountUid returns empty page when account is missing" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingOperationCatalogRepository = mockk<BillingOperationCatalogRepository>()
        val billingOperationPriceOverrideRepository = mockk<BillingOperationPriceOverrideRepository>()

        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns null

        val service = newService(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingOperationCatalogRepository, billingOperationPriceOverrideRepository
        )

        val result = service.listOperationsByAccountUid(accountUid, Pageable.from(2, 25))

        result.items shouldBe emptyList()
        result.totalCount shouldBe 0L
        result.page shouldBe 2
        result.pageSize shouldBe 25

        coVerify(exactly = 0) {
            billingBalanceHistoryRepository.findByBillingAccountIdOrderByCreatedAtDesc(any(), any())
        }
    }

    "listOperationsBySourceRef returns empty page when account is missing" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingBalanceHistoryRepository = mockk<BillingBalanceHistoryRepository>()
        val billingOperationCatalogRepository = mockk<BillingOperationCatalogRepository>()
        val billingOperationPriceOverrideRepository = mockk<BillingOperationPriceOverrideRepository>()

        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns null

        val service = newService(
            billingAccountRepository, billingBalanceHistoryRepository,
            billingOperationCatalogRepository, billingOperationPriceOverrideRepository
        )

        val result = service.listOperationsBySourceRef(accountUid, "case_42", Pageable.from(0, 10))

        result.items shouldBe emptyList()
        result.totalCount shouldBe 0L
        result.page shouldBe 0
        result.pageSize shouldBe 10

        coVerify(exactly = 0) {
            billingBalanceHistoryRepository.findByBillingAccountIdAndSourceRefOrderByCreatedAtDesc(any(), any(), any())
        }
    }
})
