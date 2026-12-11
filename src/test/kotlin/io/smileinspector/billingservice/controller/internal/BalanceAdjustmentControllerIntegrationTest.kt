package io.smileinspector.billingservice.controller.internal

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.micronaut.context.env.Environment
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.test.annotation.MockBean
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.mockk.coEvery
import io.mockk.mockk
import io.smileinspector.billingservice.auth.Permission
import io.smileinspector.billingservice.client.UsersApiClient
import io.smileinspector.billingservice.client.dto.AccountResponse
import io.smileinspector.billingservice.dto.BalanceAdjustmentResponse
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BalanceSourceType
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingBalanceHistory
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import io.smileinspector.billingservice.service.UserSecurityContext
import java.math.BigDecimal
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class BalanceAdjustmentControllerIntegrationTest(
    @param:Client("/") private val client: HttpClient,
    private val billingAccountRepository: BillingAccountRepository,
    private val billingBalanceHistoryRepository: BillingBalanceHistoryRepository,
    private val userSecurityContext: UserSecurityContext,
) : DescribeSpec() {

    @MockBean(UserSecurityContext::class)
    fun userSecurityContext(): UserSecurityContext = mockk()

    @MockBean(UsersApiClient::class)
    fun usersApiClient(): UsersApiClient = mockk {
        coEvery { getAccount(any()) } answers {
            umsAccounts[firstArg()]
                ?: throw HttpClientResponseException("Forbidden", HttpResponse.status<Any>(HttpStatus.FORBIDDEN))
        }
    }

    init {
        beforeTest {
            coEvery { userSecurityContext.isRegionRestricted() } returns false
            billingBalanceHistoryRepository.deleteAll()
            billingAccountRepository.deleteAll()
            umsAccounts.clear()
            coEvery { userSecurityContext.hasRootPermission() } returns true
        }

        describe("POST /v1/billing/balance/adjustments as a sub-account manager") {
            val parentAccountUid = UUID.randomUUID()

            suspend fun saveSubAccount(balance: String): UUID {
                val subAccountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = subAccountUid,
                        currentBalance = BigDecimal(balance),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                umsAccounts[subAccountUid] = AccountResponse(uid = subAccountUid, accountName = "Sub", parentAccountUid = parentAccountUid)
                return subAccountUid
            }

            fun actAsSubAccountManager() {
                coEvery { userSecurityContext.hasRootPermission() } returns false
                coEvery { userSecurityContext.hasPermission(Permission.MANAGE_SUB_ACCOUNTS) } returns true
                coEvery { userSecurityContext.getAccountUid() } returns parentAccountUid
                coEvery { userSecurityContext.getCurrentUserUid() } returns UUID.randomUUID()
            }

            fun adjust(accountUid: UUID, amount: Int, idempotencyKey: String) = client.toBlocking().exchange(
                HttpRequest.POST(
                    "/v1/billing/balance/adjustments",
                    mapOf(
                        "accountUid" to accountUid,
                        "amount" to amount,
                        "reason" to "Sub-account adjustment",
                        "idempotencyKey" to idempotencyKey,
                    ),
                ),
                BalanceAdjustmentResponse::class.java,
            )

            it("[200] tops up an own sub-account up to the max balance") {
                val subAccountUid = saveSubAccount("100")
                actAsSubAccountManager()

                val resp = adjust(subAccountUid, 400, "sub-topup-to-max")

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.balanceAfter shouldBe BigDecimal("500")
            }

            it("[200] deducts from an own sub-account down to zero") {
                val subAccountUid = saveSubAccount("100")
                actAsSubAccountManager()

                val resp = adjust(subAccountUid, -100, "sub-deduct-to-zero")

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.balanceAfter shouldBe BigDecimal("0")
            }

            it("[400] rejects a top-up that exceeds the max balance and keeps the balance") {
                val subAccountUid = saveSubAccount("100")
                actAsSubAccountManager()

                val ex = shouldThrow<HttpClientResponseException> { adjust(subAccountUid, 401, "sub-topup-over-max") }

                ex.status shouldBe HttpStatus.BAD_REQUEST
                billingAccountRepository.findByAccountUid(subAccountUid)!!.currentBalance shouldBe BigDecimal("100")
                billingBalanceHistoryRepository.findByIdempotencyKey("sub-topup-over-max") shouldBe null
            }

            it("[400] rejects a deduction below zero") {
                val subAccountUid = saveSubAccount("100")
                actAsSubAccountManager()

                val ex = shouldThrow<HttpClientResponseException> { adjust(subAccountUid, -101, "sub-deduct-below-zero") }

                ex.status shouldBe HttpStatus.BAD_REQUEST
                billingAccountRepository.findByAccountUid(subAccountUid)!!.currentBalance shouldBe BigDecimal("100")
            }

            it("[403] rejects an account whose parent is another account") {
                val foreignAccountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = foreignAccountUid,
                        currentBalance = BigDecimal("100"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                umsAccounts[foreignAccountUid] = AccountResponse(uid = foreignAccountUid, accountName = "Sub", parentAccountUid = UUID.randomUUID())
                actAsSubAccountManager()

                val ex = shouldThrow<HttpClientResponseException> { adjust(foreignAccountUid, 10, "foreign-topup") }

                ex.status shouldBe HttpStatus.FORBIDDEN
                billingAccountRepository.findByAccountUid(foreignAccountUid)!!.currentBalance shouldBe BigDecimal("100")
            }

            it("[200] root admin is not limited by the sub-account max balance") {
                val subAccountUid = saveSubAccount("100")
                coEvery { userSecurityContext.getCurrentUserUid() } returns UUID.randomUUID()

                val resp = adjust(subAccountUid, 1000, "root-topup-over-max")

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.balanceAfter shouldBe BigDecimal("1100")
            }
        }

        describe("POST /v1/billing/balance/adjustments") {
            it("[200] credit (amount > 0): balance increases, MANUAL row persisted with actor and reason") {
                val accountUid = UUID.randomUUID()
                val actorUid = UUID.randomUUID()
                val billingAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("100"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/balance/adjustments",
                        mapOf(
                            "accountUid" to accountUid,
                            "amount" to 50,
                            "reason" to "Goodwill credit",
                            "idempotencyKey" to "manual-credit-001",
                        ),
                    ),
                    BalanceAdjustmentResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.accountUid shouldBe accountUid
                resp.body()!!.amountApplied shouldBe BigDecimal("50")
                resp.body()!!.balanceBefore shouldBe BigDecimal("100")
                resp.body()!!.balanceAfter shouldBe BigDecimal("150")

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)
                accountAfter!!.currentBalance shouldBe BigDecimal("150")

                val history = billingBalanceHistoryRepository.findByIdempotencyKey("manual-credit-001")
                history shouldNotBe null
                history!!.billingAccountId shouldBe billingAccount.id
                history.sourceType shouldBe BalanceSourceType.MANUAL
                history.operationType shouldBe "MANUAL_ADJUSTMENT"
                history.amountDelta shouldBe BigDecimal("50")
                history.balanceBefore shouldBe BigDecimal("100")
                history.balanceAfter shouldBe BigDecimal("150")
                history.sourceRef shouldBe null
                history.actorUserUid shouldBe actorUid
                history.reason shouldBe "Goodwill credit"
            }

            it("[200] debit (amount < 0): balance decreases, MANUAL row has negative amountDelta") {
                val accountUid = UUID.randomUUID()
                val actorUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("500"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/balance/adjustments",
                        mapOf(
                            "accountUid" to accountUid,
                            "amount" to -200,
                            "reason" to "Refund chargeback",
                            "idempotencyKey" to "manual-debit-001",
                        ),
                    ),
                    BalanceAdjustmentResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.amountApplied shouldBe BigDecimal("-200")
                resp.body()!!.balanceBefore shouldBe BigDecimal("500")
                resp.body()!!.balanceAfter shouldBe BigDecimal("300")

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)
                accountAfter!!.currentBalance shouldBe BigDecimal("300")

                val history = billingBalanceHistoryRepository.findByIdempotencyKey("manual-debit-001")
                history shouldNotBe null
                history!!.sourceType shouldBe BalanceSourceType.MANUAL
                history.operationType shouldBe "MANUAL_ADJUSTMENT"
                history.amountDelta shouldBe BigDecimal("-200")
                history.actorUserUid shouldBe actorUid
                history.reason shouldBe "Refund chargeback"
            }

            it("[200] idempotent replay: same idempotencyKey returns original response and does not double-apply") {
                val accountUid = UUID.randomUUID()
                val actorUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("100"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUid

                val body = mapOf(
                    "accountUid" to accountUid,
                    "amount" to 25,
                    "reason" to "Replay test",
                    "idempotencyKey" to "manual-replay-001",
                )

                val first = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/billing/balance/adjustments", body),
                    BalanceAdjustmentResponse::class.java,
                )
                val second = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/billing/balance/adjustments", body),
                    BalanceAdjustmentResponse::class.java,
                )

                first.body()!!.balanceAfter shouldBe BigDecimal("125")
                second.status shouldBe HttpStatus.OK
                second.body()!!.amountApplied shouldBe BigDecimal("25")
                second.body()!!.balanceBefore shouldBe BigDecimal("100")
                second.body()!!.balanceAfter shouldBe BigDecimal("125")

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)
                accountAfter!!.currentBalance shouldBe BigDecimal("125")
            }

            it("[200] missing billing account is lazy-created with pay-as-you-go balance, then adjustment applies on top") {
                val accountUid = UUID.randomUUID()
                val actorUid = UUID.randomUUID()
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/balance/adjustments",
                        mapOf(
                            "accountUid" to accountUid,
                            "amount" to 20,
                            "reason" to "Goodwill bonus for new user",
                            "idempotencyKey" to "manual-newuser-001",
                        ),
                    ),
                    BalanceAdjustmentResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.balanceBefore shouldBe BigDecimal("50")
                resp.body()!!.balanceAfter shouldBe BigDecimal("70")
                resp.body()!!.amountApplied shouldBe BigDecimal("20")

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)
                accountAfter shouldNotBe null
                accountAfter!!.currentBalance shouldBe BigDecimal("70")
                accountAfter.accessStatus shouldBe AccessStatus.ACTIVE
                accountAfter.chargebeeCustomerId shouldBe null

                val rows = billingBalanceHistoryRepository.findByBillingAccountIdOrderByCreatedAtAsc(accountAfter.id!!)
                rows.size shouldBe 2
                rows[0].sourceType shouldBe BalanceSourceType.PAY_AS_YOU_GO
                rows[0].amountDelta shouldBe BigDecimal("50")
                rows[0].balanceBefore shouldBe BigDecimal.ZERO
                rows[0].balanceAfter shouldBe BigDecimal("50")
                rows[0].productCode shouldBe "pay_as_you_go"
                rows[0].reason shouldBe "Initial pay-as-you-go plan grant"
                rows[1].sourceType shouldBe BalanceSourceType.MANUAL
                rows[1].amountDelta shouldBe BigDecimal("20")
                rows[1].balanceBefore shouldBe BigDecimal("50")
                rows[1].balanceAfter shouldBe BigDecimal("70")
                rows[1].reason shouldBe "Goodwill bonus for new user"
            }

            it("[200] debit can push a positive balance negative — no floor (admin/testing override)") {
                val accountUid = UUID.randomUUID()
                val actorUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("50"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/balance/adjustments",
                        mapOf(
                            "accountUid" to accountUid,
                            "amount" to -100,
                            "reason" to "Force negative",
                            "idempotencyKey" to "manual-broke-001",
                        ),
                    ),
                    BalanceAdjustmentResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.balanceAfter shouldBe BigDecimal("-50")

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)
                accountAfter!!.currentBalance shouldBe BigDecimal("-50")

                val history = billingBalanceHistoryRepository.findByIdempotencyKey("manual-broke-001")!!
                history.amountDelta shouldBe BigDecimal("-100")
                history.balanceBefore shouldBe BigDecimal("50")
                history.balanceAfter shouldBe BigDecimal("-50")
            }

            it("[200] credit raises an already-negative balance — partial credit allowed (admin recovers user toward zero)") {
                val accountUid = UUID.randomUUID()
                val actorUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("-10"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/balance/adjustments",
                        mapOf(
                            "accountUid" to accountUid,
                            "amount" to 3,
                            "reason" to "Partial credit on negative account",
                            "idempotencyKey" to "manual-partial-001",
                        ),
                    ),
                    BalanceAdjustmentResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.amountApplied shouldBe BigDecimal("3")

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)
                accountAfter!!.currentBalance shouldBe BigDecimal("-7")

                val history = billingBalanceHistoryRepository.findByIdempotencyKey("manual-partial-001")!!
                history.amountDelta shouldBe BigDecimal("3")
                history.balanceBefore shouldBe BigDecimal("-10")
                history.balanceAfter shouldBe BigDecimal("-7")
            }

            it("[200] debit can push an already-negative balance further negative — no floor") {
                val accountUid = UUID.randomUUID()
                val actorUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("-5"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/balance/adjustments",
                        mapOf(
                            "accountUid" to accountUid,
                            "amount" to -1,
                            "reason" to "Worsen negative",
                            "idempotencyKey" to "manual-worsen-001",
                        ),
                    ),
                    BalanceAdjustmentResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.balanceAfter shouldBe BigDecimal("-6")

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)
                accountAfter!!.currentBalance shouldBe BigDecimal("-6")

                val history = billingBalanceHistoryRepository.findByIdempotencyKey("manual-worsen-001")!!
                history.amountDelta shouldBe BigDecimal("-1")
                history.balanceBefore shouldBe BigDecimal("-5")
                history.balanceAfter shouldBe BigDecimal("-6")
            }

            it("[404] idempotencyKey already used on another account does NOT lazy-create a billing_account for the caller") {
                val ownerAccountUid = UUID.randomUUID()
                val foreignAccountUid = UUID.randomUUID()
                val ownerAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = ownerAccountUid,
                        currentBalance = BigDecimal("100"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                billingBalanceHistoryRepository.save(
                    BillingBalanceHistory(
                        billingAccountId = ownerAccount.id!!,
                        operationType = "MANUAL_ADJUSTMENT",
                        amountDelta = BigDecimal("25"),
                        balanceBefore = BigDecimal("75"),
                        balanceAfter = BigDecimal("100"),
                        sourceType = BalanceSourceType.MANUAL,
                        idempotencyKey = "shared-key",
                        actorUserUid = UUID.randomUUID(),
                        reason = "Initial credit",
                    )
                )
                coEvery { userSecurityContext.getCurrentUserUid() } returns UUID.randomUUID()

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/balance/adjustments",
                            mapOf(
                                "accountUid" to foreignAccountUid,
                                "amount" to 50,
                                "reason" to "Replay probe",
                                "idempotencyKey" to "shared-key",
                            ),
                        ),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.NOT_FOUND

                billingAccountRepository.findByAccountUid(foreignAccountUid) shouldBe null
            }
        }
    }

    companion object {
        private val umsAccounts = mutableMapOf<UUID, AccountResponse>()
    }
}
