package io.smileinspector.billingservice.controller.internal

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.assertions.throwables.shouldThrowAny
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import java.sql.Connection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import io.micronaut.context.env.Environment
import io.micronaut.data.connection.ConnectionOperations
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
import io.smileinspector.billingservice.client.dto.UserUidsResponse
import io.smileinspector.billingservice.dto.BalanceHistoryListResponse
import io.smileinspector.billingservice.dto.PerformOperationResponse
import io.smileinspector.billingservice.dto.ReverseOperationResponse
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BalanceSourceType
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingBalanceHistory
import io.smileinspector.billingservice.entity.BillingOperationCatalog
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import io.smileinspector.billingservice.repository.BillingOperationCatalogRepository
import io.smileinspector.billingservice.repository.BillingOperationPriceOverrideRepository
import io.smileinspector.billingservice.service.UserSecurityContext
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class BillingUsageControllerIntegrationTest(
    @param:Client("/") private val client: HttpClient,
    private val billingAccountRepository: BillingAccountRepository,
    private val billingBalanceHistoryRepository: BillingBalanceHistoryRepository,
    private val billingOperationCatalogRepository: BillingOperationCatalogRepository,
    private val billingOperationPriceOverrideRepository: BillingOperationPriceOverrideRepository,
    private val userSecurityContext: UserSecurityContext,
    private val connectionOperations: ConnectionOperations<Connection>,
) : DescribeSpec() {

    @MockBean(UserSecurityContext::class)
    fun userSecurityContext(): UserSecurityContext = mockk()

    @MockBean(UsersApiClient::class)
    fun usersApiClient(): UsersApiClient = mockk {
        coEvery { getUsersByUids(any()) } returns UserUidsResponse(emptyList())
        coEvery { getAccount(any()) } answers {
            umsAccounts[firstArg()]
                ?: throw HttpClientResponseException("Forbidden", HttpResponse.status<Any>(HttpStatus.FORBIDDEN))
        }
    }

    init {
        beforeTest {
            coEvery { userSecurityContext.isRegionRestricted() } returns false
            billingBalanceHistoryRepository.deleteAll()
            billingOperationPriceOverrideRepository.deleteAll()
            billingOperationCatalogRepository.deleteAll()
            billingAccountRepository.deleteAll()
        }

        describe("POST /v1/billing/usage") {
            it("[200] charges balance, persists history with sourceRef, returns chargedCredits and balanceAfter") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        chargebeeCustomerId = "cus_test",
                        currentBalance = BigDecimal("100"),
                        currentPlanCode = "pro_monthly",
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                billingOperationCatalogRepository.save(
                    BillingOperationCatalog(
                        operationCode = "ai_case_analysis",
                        name = "AI case analysis",
                        defaultCreditsCost = BigDecimal("10"),
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUserUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/usage",
                        mapOf(
                            "operationCode" to "ai_case_analysis",
                            "idempotencyKey" to "req-001",
                            "sourceReference" to "case_42",
                        ),
                    ),
                    PerformOperationResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.chargedCredits shouldBe BigDecimal("10")
                resp.body()!!.balanceAfter shouldBe BigDecimal("90")

                val updatedAccount = billingAccountRepository.findByAccountUid(accountUid)
                updatedAccount shouldNotBe null
                updatedAccount!!.currentBalance shouldBe BigDecimal("90")

                val history = billingBalanceHistoryRepository.findByIdempotencyKey("req-001")
                history shouldNotBe null
                history!!.sourceRef shouldBe "case_42"
                history.operationType shouldBe "ai_case_analysis"
                history.amountDelta shouldBe BigDecimal("-10")
                history.balanceBefore shouldBe BigDecimal("100")
                history.balanceAfter shouldBe BigDecimal("90")
                history.sourceType shouldBe BalanceSourceType.USAGE
                history.actorUserUid shouldBe actorUserUid
            }

            it("[200] idempotent replay returns same response and does not double-charge") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("100"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                billingOperationCatalogRepository.save(
                    BillingOperationCatalog(
                        operationCode = "ai_case_analysis",
                        name = "AI case analysis",
                        defaultCreditsCost = BigDecimal("10"),
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUserUid

                val firstBody = mapOf(
                    "operationCode" to "ai_case_analysis",
                    "idempotencyKey" to "req-replay",
                    "sourceReference" to "case_replay",
                )

                val first = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/billing/usage", firstBody),
                    PerformOperationResponse::class.java,
                )
                val second = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/billing/usage", firstBody),
                    PerformOperationResponse::class.java,
                )

                first.body()!!.balanceAfter shouldBe BigDecimal("90")
                second.status shouldBe HttpStatus.OK
                second.body()!!.chargedCredits shouldBe BigDecimal("10")
                second.body()!!.balanceAfter shouldBe BigDecimal("90")

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)
                accountAfter!!.currentBalance shouldBe BigDecimal("90")
            }

            it("[400] returns 400 when operationCode is blank (NotBlank violation)") {
                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/usage",
                            mapOf(
                                "operationCode" to "",
                                "idempotencyKey" to "req-bad",
                            ),
                        ),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[400] returns 400 when sourceRef exceeds 255 chars (Size violation)") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("100"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUserUid

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/usage",
                            mapOf(
                                "operationCode" to "ai_case_analysis",
                                "idempotencyKey" to "req-too-long",
                                "sourceReference" to "x".repeat(256),
                            ),
                        ),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[400] returns 400 when operationCode is unknown") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("100"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUserUid

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/usage",
                            mapOf(
                                "operationCode" to "unknown_op",
                                "idempotencyKey" to "req-unknown",
                            ),
                        ),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[200] operation succeeds when balance is positive but smaller than cost — balance dips into negative") {
                val accountUid = UUID.randomUUID()
                val billingAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("5"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                billingOperationCatalogRepository.save(
                    BillingOperationCatalog(
                        operationCode = "ai_case_analysis",
                        name = "AI case analysis",
                        defaultCreditsCost = BigDecimal("10"),
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUserUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/usage",
                        mapOf(
                            "operationCode" to "ai_case_analysis",
                            "idempotencyKey" to "req-dip",
                        ),
                    ),
                    PerformOperationResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.chargedCredits shouldBe BigDecimal("10")
                resp.body()!!.balanceAfter shouldBe BigDecimal("-5")

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)
                accountAfter!!.currentBalance shouldBe BigDecimal("-5")

                val history = billingBalanceHistoryRepository.findByIdempotencyKey("req-dip")!!
                history.billingAccountId shouldBe billingAccount.id
                history.amountDelta shouldBe BigDecimal("-10")
                history.balanceBefore shouldBe BigDecimal("5")
                history.balanceAfter shouldBe BigDecimal("-5")
                history.sourceType shouldBe BalanceSourceType.USAGE
            }

            it("[402] returns 402 Payment Required when balance is already negative") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("-1"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                billingOperationCatalogRepository.save(
                    BillingOperationCatalog(
                        operationCode = "ai_case_analysis",
                        name = "AI case analysis",
                        defaultCreditsCost = BigDecimal("10"),
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUserUid

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/usage",
                            mapOf(
                                "operationCode" to "ai_case_analysis",
                                "idempotencyKey" to "req-broke",
                            ),
                        ),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.PAYMENT_REQUIRED

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)
                accountAfter!!.currentBalance shouldBe BigDecimal("-1")
                billingBalanceHistoryRepository.findByIdempotencyKey("req-broke") shouldBe null
            }

            it("[200] missing billing account is lazy-created on pay-as-you-go plan; operation debits credits (pay-as-you-go is metered)") {
                val accountUid = UUID.randomUUID()
                billingOperationCatalogRepository.save(
                    BillingOperationCatalog(
                        operationCode = "ai_case_analysis",
                        name = "AI case analysis",
                        defaultCreditsCost = BigDecimal("3"),
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUserUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/usage",
                        mapOf(
                            "operationCode" to "ai_case_analysis",
                            "idempotencyKey" to "req-newuser-001",
                            "sourceReference" to "case_99",
                        ),
                    ),
                    PerformOperationResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.chargedCredits shouldBe BigDecimal("3")
                resp.body()!!.balanceAfter shouldBe BigDecimal("47")

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)
                accountAfter shouldNotBe null
                accountAfter!!.currentBalance shouldBe BigDecimal("47")
                accountAfter.currentPlanCode shouldBe "pay_as_you_go"
                accountAfter.currentPlanStatus shouldBe BillingPlanStatus.ACTIVE
                accountAfter.accessStatus shouldBe AccessStatus.ACTIVE
                accountAfter.chargebeeCustomerId shouldBe null

                val rows = billingBalanceHistoryRepository.findByBillingAccountIdOrderByCreatedAtAsc(accountAfter.id!!)
                rows.size shouldBe 2
                rows[0].sourceType shouldBe BalanceSourceType.PAY_AS_YOU_GO
                rows[0].amountDelta shouldBe BigDecimal("50")
                rows[0].balanceAfter shouldBe BigDecimal("50")
                rows[0].productCode shouldBe "pay_as_you_go"
                rows[0].reason shouldBe "Initial pay-as-you-go plan grant"
                rows[1].sourceType shouldBe BalanceSourceType.USAGE
                rows[1].amountDelta shouldBe BigDecimal("-3")
                rows[1].balanceBefore shouldBe BigDecimal("50")
                rows[1].balanceAfter shouldBe BigDecimal("47")
                rows[1].idempotencyKey shouldBe "req-newuser-001"
                rows[1].reason shouldBe null
            }

            it("[404] returns 404 when idempotencyKey is reused across accounts — does not leak balance via replay") {
                val ownerAccountUid = UUID.randomUUID()
                val foreignAccountUid = UUID.randomUUID()
                val ownerAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = ownerAccountUid,
                        currentBalance = BigDecimal("90"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = foreignAccountUid,
                        currentBalance = BigDecimal("100"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                billingBalanceHistoryRepository.save(
                    BillingBalanceHistory(
                        billingAccountId = ownerAccount.id!!,
                        operationType = "ai_case_analysis",
                        amountDelta = BigDecimal("-10"),
                        balanceBefore = BigDecimal("100"),
                        balanceAfter = BigDecimal("90"),
                        sourceType = BalanceSourceType.USAGE,
                        idempotencyKey = "owner-key",
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns foreignAccountUid
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUserUid

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/usage",
                            mapOf(
                                "operationCode" to "ai_case_analysis",
                                "idempotencyKey" to "owner-key",
                            ),
                        ),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[200] enterprise account: performOperation returns chargedCredits=0, balance unchanged, USAGE row written with amount_delta=0") {
                val accountUid = UUID.randomUUID()
                val enterpriseAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("0"),
                        currentPlanCode = "enterprise",
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                billingOperationCatalogRepository.save(
                    BillingOperationCatalog(
                        operationCode = "ai_case_analysis",
                        name = "AI case analysis",
                        defaultCreditsCost = BigDecimal("10"),
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUserUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/usage",
                        mapOf(
                            "operationCode" to "ai_case_analysis",
                            "idempotencyKey" to "ent-usage-001",
                            "sourceReference" to "case_1",
                        ),
                    ),
                    PerformOperationResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.chargedCredits shouldBe BigDecimal.ZERO
                resp.body()!!.balanceAfter shouldBe BigDecimal.ZERO

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)!!
                accountAfter.currentBalance shouldBe BigDecimal.ZERO

                val row = billingBalanceHistoryRepository.findByIdempotencyKey("ent-usage-001")!!
                row.billingAccountId shouldBe enterpriseAccount.id
                row.sourceType shouldBe BalanceSourceType.USAGE
                row.operationType shouldBe "ai_case_analysis"
                row.amountDelta shouldBe BigDecimal.ZERO
                row.balanceBefore shouldBe BigDecimal.ZERO
                row.balanceAfter shouldBe BigDecimal.ZERO
                row.sourceRef shouldBe "case_1"
            }
        }

        describe("POST /v1/billing/usage/reverse") {
            it("[200] reverses a USAGE debit, writes a USAGE_REFUND row linked to the original, restores balance") {
                val accountUid = UUID.randomUUID()
                val billingAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("100"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                billingOperationCatalogRepository.save(
                    BillingOperationCatalog(
                        operationCode = "ai_case_analysis",
                        name = "AI case analysis",
                        defaultCreditsCost = BigDecimal("10"),
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUserUid

                client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/usage",
                        mapOf(
                            "operationCode" to "ai_case_analysis",
                            "idempotencyKey" to "op-001",
                            "sourceReference" to "case_42",
                        ),
                    ),
                    PerformOperationResponse::class.java,
                )

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/usage/reverse",
                        mapOf("accountUid" to accountUid.toString(), "idempotencyKey" to "op-001"),
                    ).header("Authorization", "test-reverse-token"),
                    ReverseOperationResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.reversedCredits shouldBe BigDecimal("10")
                resp.body()!!.balanceAfter shouldBe BigDecimal("100")

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)
                accountAfter!!.currentBalance shouldBe BigDecimal("100")

                val original = billingBalanceHistoryRepository.findByIdempotencyKey("op-001")
                original shouldNotBe null
                val reverseRow = billingBalanceHistoryRepository.findByIdempotencyKey("reverse:op-001")
                reverseRow shouldNotBe null
                reverseRow!!.sourceType shouldBe BalanceSourceType.USAGE_REFUND
                reverseRow.amountDelta shouldBe BigDecimal("10")
                reverseRow.balanceBefore shouldBe BigDecimal("90")
                reverseRow.balanceAfter shouldBe BigDecimal("100")
                reverseRow.reversesHistoryId shouldBe original!!.id
                reverseRow.sourceRef shouldBe "case_42"
                reverseRow.operationType shouldBe "ai_case_analysis"
                reverseRow.billingAccountId shouldBe billingAccount.id
            }

            it("[200] idempotent replay: second reversal returns same response and does not double-credit") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("100"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                billingOperationCatalogRepository.save(
                    BillingOperationCatalog(
                        operationCode = "ai_case_analysis",
                        name = "AI case analysis",
                        defaultCreditsCost = BigDecimal("10"),
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUserUid

                client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/usage",
                        mapOf(
                            "operationCode" to "ai_case_analysis",
                            "idempotencyKey" to "op-replay",
                            "sourceReference" to "case_replay",
                        ),
                    ),
                    PerformOperationResponse::class.java,
                )

                val reverseBody = mapOf("accountUid" to accountUid.toString(), "idempotencyKey" to "op-replay")
                val first = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/billing/usage/reverse", reverseBody)
                        .header("Authorization", "test-reverse-token"),
                    ReverseOperationResponse::class.java,
                )
                val second = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/billing/usage/reverse", reverseBody)
                        .header("Authorization", "test-reverse-token"),
                    ReverseOperationResponse::class.java,
                )

                first.body()!!.reversedCredits shouldBe BigDecimal("10")
                first.body()!!.balanceAfter shouldBe BigDecimal("100")
                second.status shouldBe HttpStatus.OK
                second.body()!!.reversedCredits shouldBe BigDecimal("10")
                second.body()!!.balanceAfter shouldBe BigDecimal("100")

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)
                accountAfter!!.currentBalance shouldBe BigDecimal("100")

                billingBalanceHistoryRepository.findByIdempotencyKey("reverse:op-replay") shouldNotBe null
            }

            it("[401] returns 401 when Authorization header is missing") {
                val accountUid = UUID.randomUUID()
                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/usage/reverse",
                            mapOf("accountUid" to accountUid.toString(), "idempotencyKey" to "any"),
                        ),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.UNAUTHORIZED
            }

            it("[401] returns 401 when bearer token does not match") {
                val accountUid = UUID.randomUUID()
                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/usage/reverse",
                            mapOf("accountUid" to accountUid.toString(), "idempotencyKey" to "any"),
                        ).header("Authorization", "wrong-token"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.UNAUTHORIZED
            }

            it("[404] returns 404 when idempotencyKey does not exist") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("100"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/usage/reverse",
                            mapOf("accountUid" to accountUid.toString(), "idempotencyKey" to "does-not-exist"),
                        ).header("Authorization", "test-reverse-token"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[404] returns 404 when the operation belongs to a different account AND has been reversed — does not leak balance via idempotent replay") {
                val callerAccountUid = UUID.randomUUID()
                val otherAccountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = callerAccountUid,
                        currentBalance = BigDecimal("100"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                val otherAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = otherAccountUid,
                        currentBalance = BigDecimal("60"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                val originalOnOther = billingBalanceHistoryRepository.save(
                    BillingBalanceHistory(
                        billingAccountId = otherAccount.id!!,
                        operationType = "ai_case_analysis",
                        amountDelta = BigDecimal("-10"),
                        balanceBefore = BigDecimal("60"),
                        balanceAfter = BigDecimal("50"),
                        sourceType = BalanceSourceType.USAGE,
                        idempotencyKey = "op-foreign",
                    )
                )
                billingBalanceHistoryRepository.save(
                    BillingBalanceHistory(
                        billingAccountId = otherAccount.id,
                        operationType = "ai_case_analysis",
                        amountDelta = BigDecimal("10"),
                        balanceBefore = BigDecimal("50"),
                        balanceAfter = BigDecimal("60"),
                        sourceType = BalanceSourceType.USAGE_REFUND,
                        idempotencyKey = "reverse:op-foreign",
                        reversesHistoryId = originalOnOther.id,
                    )
                )

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/usage/reverse",
                            mapOf("accountUid" to callerAccountUid.toString(), "idempotencyKey" to "op-foreign"),
                        ).header("Authorization", "test-reverse-token"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[404] returns 404 when the operation belongs to a different account") {
                val callerAccountUid = UUID.randomUUID()
                val otherAccountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = callerAccountUid,
                        currentBalance = BigDecimal("100"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                val otherAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = otherAccountUid,
                        currentBalance = BigDecimal("50"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                billingBalanceHistoryRepository.save(
                    BillingBalanceHistory(
                        billingAccountId = otherAccount.id!!,
                        operationType = "ai_case_analysis",
                        amountDelta = BigDecimal("-10"),
                        balanceBefore = BigDecimal("50"),
                        balanceAfter = BigDecimal("40"),
                        sourceType = BalanceSourceType.USAGE,
                        sourceRef = "case_42",
                        idempotencyKey = "op-other",
                    )
                )

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/usage/reverse",
                            mapOf("accountUid" to callerAccountUid.toString(), "idempotencyKey" to "op-other"),
                        ).header("Authorization", "test-reverse-token"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[400] returns 400 when reversing a CHARGEBEE row (cannot reverse a top-up)") {
                val accountUid = UUID.randomUUID()
                val billingAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("100"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                billingBalanceHistoryRepository.save(
                    BillingBalanceHistory(
                        billingAccountId = billingAccount.id!!,
                        operationType = "topup",
                        amountDelta = BigDecimal("100"),
                        balanceBefore = BigDecimal("0"),
                        balanceAfter = BigDecimal("100"),
                        sourceType = BalanceSourceType.CHARGEBEE,
                        idempotencyKey = "topup-001",
                    )
                )

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/usage/reverse",
                            mapOf("accountUid" to accountUid.toString(), "idempotencyKey" to "topup-001"),
                        ).header("Authorization", "test-reverse-token"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[400] returns 400 when attempting to reverse a USAGE_REFUND row (cannot reverse a reversal)") {
                val accountUid = UUID.randomUUID()
                val billingAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("100"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                val original = billingBalanceHistoryRepository.save(
                    BillingBalanceHistory(
                        billingAccountId = billingAccount.id!!,
                        operationType = "ai_case_analysis",
                        amountDelta = BigDecimal("-10"),
                        balanceBefore = BigDecimal("110"),
                        balanceAfter = BigDecimal("100"),
                        sourceType = BalanceSourceType.USAGE,
                        idempotencyKey = "op-A",
                    )
                )
                billingBalanceHistoryRepository.save(
                    BillingBalanceHistory(
                        billingAccountId = billingAccount.id,
                        operationType = "ai_case_analysis",
                        amountDelta = BigDecimal("10"),
                        balanceBefore = BigDecimal("100"),
                        balanceAfter = BigDecimal("110"),
                        sourceType = BalanceSourceType.USAGE_REFUND,
                        idempotencyKey = "reverse:op-A",
                        reversesHistoryId = original.id,
                    )
                )

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/usage/reverse",
                            mapOf("accountUid" to accountUid.toString(), "idempotencyKey" to "reverse:op-A"),
                        ).header("Authorization", "test-reverse-token"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[400] returns 400 when the original operation is older than the reversal window") {
                val accountUid = UUID.randomUUID()
                val billingAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("90"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                val savedRow = billingBalanceHistoryRepository.save(
                    BillingBalanceHistory(
                        billingAccountId = billingAccount.id!!,
                        operationType = "ai_case_analysis",
                        amountDelta = BigDecimal("-10"),
                        balanceBefore = BigDecimal("100"),
                        balanceAfter = BigDecimal("90"),
                        sourceType = BalanceSourceType.USAGE,
                        idempotencyKey = "op-old",
                    )
                )
                // Raw JDBC because @DateCreated is skipped by Micronaut Data on update().
                val backdatedTime = OffsetDateTime.now().minusHours(2)
                connectionOperations.executeWrite { status ->
                    status.connection.prepareStatement(
                        "UPDATE billing_balance_history SET created_at = ? WHERE id = ?"
                    ).use { stmt ->
                        stmt.setObject(1, backdatedTime)
                        stmt.setLong(2, savedRow.id!!)
                        stmt.executeUpdate()
                    }
                }

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/usage/reverse",
                            mapOf("accountUid" to accountUid.toString(), "idempotencyKey" to "op-old"),
                        ).header("Authorization", "test-reverse-token"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[200] concurrent reversals for the same idempotencyKey both succeed — FOR UPDATE on original serialises") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("100"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                billingOperationCatalogRepository.save(
                    BillingOperationCatalog(
                        operationCode = "ai_case_analysis",
                        name = "AI case analysis",
                        defaultCreditsCost = BigDecimal("10"),
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUserUid

                client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/usage",
                        mapOf(
                            "operationCode" to "ai_case_analysis",
                            "idempotencyKey" to "op-race",
                            "sourceReference" to "case_race",
                        ),
                    ),
                    PerformOperationResponse::class.java,
                )

                val reverseBody = mapOf("accountUid" to accountUid.toString(), "idempotencyKey" to "op-race")
                val responses = withContext(Dispatchers.IO) {
                    coroutineScope {
                        val a = async {
                            client.toBlocking().exchange(
                                HttpRequest.POST("/v1/billing/usage/reverse", reverseBody)
                                    .header("Authorization", "test-reverse-token"),
                                ReverseOperationResponse::class.java,
                            )
                        }
                        val b = async {
                            client.toBlocking().exchange(
                                HttpRequest.POST("/v1/billing/usage/reverse", reverseBody)
                                    .header("Authorization", "test-reverse-token"),
                                ReverseOperationResponse::class.java,
                            )
                        }
                        listOf(a, b).awaitAll()
                    }
                }

                responses.map { it.status } shouldContainExactlyInAnyOrder listOf(HttpStatus.OK, HttpStatus.OK)
                responses.forEach { resp ->
                    resp.body()!!.reversedCredits shouldBe BigDecimal("10")
                    resp.body()!!.balanceAfter shouldBe BigDecimal("100")
                }

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)
                accountAfter!!.currentBalance shouldBe BigDecimal("100")

                val original = billingBalanceHistoryRepository.findByIdempotencyKey("op-race")!!
                val reverseRow = billingBalanceHistoryRepository.findByReversesHistoryId(original.id!!)
                reverseRow shouldNotBe null
                reverseRow!!.idempotencyKey shouldBe "reverse:op-race"
                // The partial unique index on reverses_history_id makes findByReversesHistoryId
                // a sufficient "exactly one" check at the DB level.
            }

            it("partial unique index on reverses_history_id rejects a second reversal row for the same original") {
                val accountUid = UUID.randomUUID()
                val billingAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("100"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                val original = billingBalanceHistoryRepository.save(
                    BillingBalanceHistory(
                        billingAccountId = billingAccount.id!!,
                        operationType = "ai_case_analysis",
                        amountDelta = BigDecimal("-10"),
                        balanceBefore = BigDecimal("110"),
                        balanceAfter = BigDecimal("100"),
                        sourceType = BalanceSourceType.USAGE,
                        idempotencyKey = "op-uniq-1",
                    )
                )
                billingBalanceHistoryRepository.save(
                    BillingBalanceHistory(
                        billingAccountId = billingAccount.id,
                        operationType = "ai_case_analysis",
                        amountDelta = BigDecimal("10"),
                        balanceBefore = BigDecimal("100"),
                        balanceAfter = BigDecimal("110"),
                        sourceType = BalanceSourceType.USAGE_REFUND,
                        idempotencyKey = "reverse:op-uniq-1",
                        reversesHistoryId = original.id,
                    )
                )

                shouldThrowAny {
                    billingBalanceHistoryRepository.save(
                        BillingBalanceHistory(
                            billingAccountId = billingAccount.id,
                            operationType = "ai_case_analysis",
                            amountDelta = BigDecimal("10"),
                            balanceBefore = BigDecimal("100"),
                            balanceAfter = BigDecimal("110"),
                            sourceType = BalanceSourceType.USAGE_REFUND,
                            idempotencyKey = "reverse:op-uniq-1-DUP",
                            reversesHistoryId = original.id,
                        )
                    )
                }
            }

            it("[200] enterprise reverse: reverse of a zero-cost USAGE row writes USAGE_REFUND row with amount=0, balance unchanged") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("0"),
                        currentPlanCode = "enterprise",
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                billingOperationCatalogRepository.save(
                    BillingOperationCatalog(
                        operationCode = "ai_case_analysis",
                        name = "AI case analysis",
                        defaultCreditsCost = BigDecimal("10"),
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUserUid

                client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/usage",
                        mapOf("operationCode" to "ai_case_analysis", "idempotencyKey" to "ent-rev-001"),
                    ),
                    PerformOperationResponse::class.java,
                )

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/usage/reverse",
                        mapOf("accountUid" to accountUid.toString(), "idempotencyKey" to "ent-rev-001"),
                    ).header("Authorization", "test-reverse-token"),
                    ReverseOperationResponse::class.java,
                )

                resp.body()!!.reversedCredits shouldBe BigDecimal.ZERO
                resp.body()!!.balanceAfter shouldBe BigDecimal.ZERO

                val refundRow = billingBalanceHistoryRepository.findByIdempotencyKey("reverse:ent-rev-001")!!
                refundRow.sourceType shouldBe BalanceSourceType.USAGE_REFUND
                refundRow.amountDelta shouldBe BigDecimal.ZERO
            }
        }

        describe("GET /v1/billing/usage/{accountUid}") {
            it("[200] returns history for arbitrary account (root admin path)") {
                val targetAccountUid = UUID.randomUUID()
                val targetAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = targetAccountUid,
                        currentBalance = BigDecimal("20"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                billingBalanceHistoryRepository.save(
                    BillingBalanceHistory(
                        billingAccountId = targetAccount.id!!,
                        operationType = "ai_case_analysis",
                        amountDelta = BigDecimal("-2"),
                        balanceBefore = BigDecimal("22"),
                        balanceAfter = BigDecimal("20"),
                        sourceType = BalanceSourceType.USAGE,
                        sourceRef = "case_admin",
                        idempotencyKey = "req-admin-1",
                    )
                )
                // Admin path must use accountUid from URL, NOT from userSecurityContext.
                coEvery { userSecurityContext.getAccountUid() } returns UUID.randomUUID()
                coEvery { userSecurityContext.hasRootPermission() } returns true

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/usage/$targetAccountUid"),
                    BalanceHistoryListResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.totalCount shouldBe 1L
                resp.body()!!.items[0].amountDelta shouldBe BigDecimal("-2")
                resp.body()!!.items[0].sourceType shouldBe BalanceSourceType.USAGE
                resp.body()!!.items[0].reason shouldBe null
            }

            it("[200] returns empty list when the requested billing account does not exist") {
                val missing = UUID.randomUUID()
                coEvery { userSecurityContext.hasRootPermission() } returns true

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/usage/$missing"),
                    BalanceHistoryListResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.totalCount shouldBe 0L
                resp.body()!!.items shouldBe emptyList()
            }
        }

        describe("GET /v1/billing/usage/{accountUid} as a sub-account manager") {
            val parentAccountUid = UUID.randomUUID()

            suspend fun saveAccountWithHistory(accountUid: UUID) {
                val account = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("20"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                billingBalanceHistoryRepository.save(
                    BillingBalanceHistory(
                        billingAccountId = account.id!!,
                        operationType = "ai_case_analysis",
                        amountDelta = BigDecimal("-2"),
                        balanceBefore = BigDecimal("22"),
                        balanceAfter = BigDecimal("20"),
                        sourceType = BalanceSourceType.USAGE,
                        idempotencyKey = "req-sub-${accountUid}",
                    )
                )
            }

            fun actAsSubAccountManager(hasPermission: Boolean = true) {
                coEvery { userSecurityContext.hasRootPermission() } returns false
                coEvery { userSecurityContext.hasPermission(Permission.MANAGE_SUB_ACCOUNTS) } returns hasPermission
                coEvery { userSecurityContext.getAccountUid() } returns parentAccountUid
            }

            it("[200] returns history of an own sub-account") {
                val subAccountUid = UUID.randomUUID()
                saveAccountWithHistory(subAccountUid)
                actAsSubAccountManager()
                umsAccounts[subAccountUid] = AccountResponse(uid = subAccountUid, accountName = "Sub", parentAccountUid = parentAccountUid)

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/usage/$subAccountUid"),
                    BalanceHistoryListResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.totalCount shouldBe 1L
            }

            it("[403] rejects an account whose parent is another account") {
                val foreignAccountUid = UUID.randomUUID()
                saveAccountWithHistory(foreignAccountUid)
                actAsSubAccountManager()
                umsAccounts[foreignAccountUid] = AccountResponse(uid = foreignAccountUid, accountName = "Sub", parentAccountUid = UUID.randomUUID())

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/billing/usage/$foreignAccountUid"),
                        BalanceHistoryListResponse::class.java,
                    )
                }

                ex.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[403] rejects when UMS refuses to return the account") {
                val foreignAccountUid = UUID.randomUUID()
                actAsSubAccountManager()

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/billing/usage/$foreignAccountUid"),
                        BalanceHistoryListResponse::class.java,
                    )
                }

                ex.status shouldBe HttpStatus.FORBIDDEN
            }

            it("[403] rejects a caller without manage_sub_accounts") {
                val subAccountUid = UUID.randomUUID()
                actAsSubAccountManager(hasPermission = false)
                umsAccounts[subAccountUid] = AccountResponse(uid = subAccountUid, accountName = "Sub", parentAccountUid = parentAccountUid)

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/billing/usage/$subAccountUid"),
                        BalanceHistoryListResponse::class.java,
                    )
                }

                ex.status shouldBe HttpStatus.FORBIDDEN
            }
        }
    }

    companion object {
        private val actorUserUid: UUID = UUID.fromString("99999999-9999-9999-9999-999999999999")
        private val umsAccounts = mutableMapOf<UUID, AccountResponse>()
    }
}
