package io.smileinspector.billingservice.controller.internal

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Property
import io.micronaut.context.annotation.Replaces
import io.micronaut.context.annotation.Requires
import io.micronaut.context.env.Environment
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.test.annotation.MockBean
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.smileinspector.billingservice.client.ChargebeeApiClient
import io.smileinspector.billingservice.client.dto.ChargebeeErrorResponse
import io.smileinspector.billingservice.dto.PlanAdjustmentResponse
import io.smileinspector.billingservice.dto.PlanCodeListResponse
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BalanceSourceType
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingPlanHistory
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.BillingProductCatalog
import io.smileinspector.billingservice.entity.BillingSubscription
import io.smileinspector.billingservice.entity.PlanHistoryEventType
import io.smileinspector.billingservice.entity.ProductType
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import io.smileinspector.billingservice.repository.BillingPlanHistoryRepository
import io.smileinspector.billingservice.repository.BillingProductCatalogRepository
import io.smileinspector.billingservice.repository.BillingSubscriptionRepository
import io.smileinspector.billingservice.service.UserSecurityContext
import jakarta.inject.Singleton
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.Optional
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
@Property(name = "test.chargebee.mock", value = "true")
class PlanAdjustmentControllerIntegrationTest(
    @param:Client("/") private val client: HttpClient,
    private val billingAccountRepository: BillingAccountRepository,
    private val billingBalanceHistoryRepository: BillingBalanceHistoryRepository,
    private val billingPlanHistoryRepository: BillingPlanHistoryRepository,
    private val billingProductCatalogRepository: BillingProductCatalogRepository,
    private val billingSubscriptionRepository: BillingSubscriptionRepository,
    private val userSecurityContext: UserSecurityContext,
    private val chargebeeApiClient: ChargebeeApiClient,
) : DescribeSpec() {

    companion object {
        val chargebeeApiClientMock: ChargebeeApiClient = mockk(relaxed = true)
    }

    @Factory
    @Requires(property = "test.chargebee.mock", value = "true")
    class TestChargebeeApiClientFactory {
        @Singleton
        @Replaces(ChargebeeApiClient::class)
        fun chargebeeApiClient(): ChargebeeApiClient = chargebeeApiClientMock
    }

    @MockBean(UserSecurityContext::class)
    fun userSecurityContext(): UserSecurityContext = mockk()

    init {
        beforeTest {
            coEvery { userSecurityContext.isRegionRestricted() } returns false
            clearMocks(chargebeeApiClientMock)
            billingPlanHistoryRepository.deleteAll()
            billingBalanceHistoryRepository.deleteAll()
            billingSubscriptionRepository.deleteAll()
            billingAccountRepository.deleteAll()
            ensureCatalogRow(BillingProductCatalog("pay_as_you_go", "Pay As You Go", BigDecimal("50"), ProductType.PAY_AS_YOU_GO))
            ensureCatalogRow(BillingProductCatalog("trial", "Trial", BigDecimal("50"), ProductType.TRIAL))
            ensureCatalogRow(BillingProductCatalog("beta", "Beta", BigDecimal.ZERO, ProductType.BETA))
            ensureCatalogRow(BillingProductCatalog("enterprise", "Enterprise", BigDecimal.ZERO, ProductType.ENTERPRISE))
        }

        describe("POST /v1/billing/plan/adjustments") {
            it("[200] sets BETA plan on existing account with no credit grant — plan_history row written, balance unchanged") {
                val accountUid = UUID.randomUUID()
                val actorUid = UUID.randomUUID()
                val billingAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("42"),
                        currentPlanCode = "pay_as_you_go",
                        currentPlanStatus = BillingPlanStatus.INACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/plan/adjustments",
                        mapOf(
                            "accountUid" to accountUid,
                            "planCode" to "beta",
                            "grantCatalogCredits" to false,
                            "idempotencyKey" to "plan-beta-001",
                        ),
                    ),
                    PlanAdjustmentResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.planCode shouldBe "beta"
                resp.body()!!.planStatus shouldBe BillingPlanStatus.ACTIVE
                resp.body()!!.creditsGranted shouldBe BigDecimal.ZERO
                resp.body()!!.balanceBefore shouldBe BigDecimal("42")
                resp.body()!!.balanceAfter shouldBe BigDecimal("42")

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)!!
                accountAfter.currentPlanCode shouldBe "beta"
                accountAfter.currentPlanStatus shouldBe BillingPlanStatus.ACTIVE
                accountAfter.currentBalance shouldBe BigDecimal("42")

                val history = billingPlanHistoryRepository.findByIdempotencyKey("plan-beta-001")!!
                history.billingAccountId shouldBe billingAccount.id
                history.planCode shouldBe "beta"
                history.subscriptionStatus shouldBe BillingPlanStatus.ACTIVE
                history.eventType shouldBe PlanHistoryEventType.MANUAL_OVERRIDE
                history.actorUserUid shouldBe actorUid

                billingBalanceHistoryRepository.findByIdempotencyKey("plan-grant:plan-beta-001") shouldBe null
            }

            it("[200] sets TRIAL plan with grantCatalogCredits=true — balance increases by catalog amount, MANUAL row written under plan-grant: namespace") {
                val accountUid = UUID.randomUUID()
                val actorUid = UUID.randomUUID()
                val billingAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("10"),
                        currentPlanCode = "pay_as_you_go",
                        currentPlanStatus = BillingPlanStatus.INACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/plan/adjustments",
                        mapOf(
                            "accountUid" to accountUid,
                            "planCode" to "trial",
                            "grantCatalogCredits" to true,
                            "idempotencyKey" to "plan-trial-grant-001",
                        ),
                    ),
                    PlanAdjustmentResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.planCode shouldBe "trial"
                resp.body()!!.creditsGranted shouldBe BigDecimal("50")
                resp.body()!!.balanceBefore shouldBe BigDecimal("10")
                resp.body()!!.balanceAfter shouldBe BigDecimal("60")

                billingAccountRepository.findByAccountUid(accountUid)!!.currentBalance shouldBe BigDecimal("60")

                val grant = billingBalanceHistoryRepository.findByIdempotencyKey("plan-grant:plan-trial-grant-001")!!
                grant.billingAccountId shouldBe billingAccount.id
                grant.sourceType shouldBe BalanceSourceType.MANUAL
                grant.operationType shouldBe "MANUAL_ADJUSTMENT"
                grant.amountDelta shouldBe BigDecimal("50")
                grant.balanceBefore shouldBe BigDecimal("10")
                grant.balanceAfter shouldBe BigDecimal("60")
                grant.productCode shouldBe "trial"
                grant.actorUserUid shouldBe actorUid
                grant.reason shouldBe "Plan adjustment grant"
            }

            it("[200] sets pay_as_you_go explicitly — account active on the default plan, history row with pay_as_you_go") {
                val accountUid = UUID.randomUUID()
                val actorUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("33"),
                        currentPlanCode = "enterprise",
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/plan/adjustments",
                        mapOf<String, Any?>(
                            "accountUid" to accountUid,
                            "planCode" to "pay_as_you_go",
                            "grantCatalogCredits" to false,
                            "idempotencyKey" to "plan-pay-as-you-go-001",
                        ),
                    ),
                    PlanAdjustmentResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.planCode shouldBe "pay_as_you_go"
                resp.body()!!.planStatus shouldBe BillingPlanStatus.ACTIVE
                resp.body()!!.balanceAfter shouldBe BigDecimal("33")

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)!!
                accountAfter.currentPlanCode shouldBe "pay_as_you_go"
                accountAfter.currentPlanStatus shouldBe BillingPlanStatus.ACTIVE

                val history = billingPlanHistoryRepository.findByIdempotencyKey("plan-pay-as-you-go-001")!!
                history.planCode shouldBe "pay_as_you_go"
                history.subscriptionStatus shouldBe BillingPlanStatus.ACTIVE
                history.eventType shouldBe PlanHistoryEventType.MANUAL_OVERRIDE
            }

            it("[200] switching to unlimited plan cancels active Chargebee subscription locally — snapshot stops leaking planExpiryDate") {
                val accountUid = UUID.randomUUID()
                val actorUid = UUID.randomUUID()
                val billingAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("5"),
                        currentPlanCode = "practice_10",
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                val subscription = billingSubscriptionRepository.save(
                    BillingSubscription(
                        billingAccountId = billingAccount.id!!,
                        chargebeeSubscriptionId = "cb-sub-${UUID.randomUUID()}",
                        planCode = "practice_10",
                        status = BillingPlanStatus.ACTIVE,
                        currentTermStart = OffsetDateTime.now().minusDays(5),
                        currentTermEnd = OffsetDateTime.now().plusDays(25),
                        cancelledAt = null,
                    )
                )
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUid

                coEvery {
                    chargebeeApiClient.cancelSubscriptionForItems(
                        subscription.chargebeeSubscriptionId,
                        mapOf("end_of_term" to "false"),
                    )
                } returns HttpResponse.ok("")

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/plan/adjustments",
                        mapOf(
                            "accountUid" to accountUid,
                            "planCode" to "enterprise",
                            "grantCatalogCredits" to false,
                            "idempotencyKey" to "plan-cancel-sub-001",
                        ),
                    ),
                    PlanAdjustmentResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.planCode shouldBe "enterprise"

                val subscriptionAfter = billingSubscriptionRepository.findById(subscription.id!!)!!
                subscriptionAfter.status shouldBe BillingPlanStatus.CANCELLED
                subscriptionAfter.cancelledAt shouldNotBe null

                billingSubscriptionRepository
                    .findFirstByBillingAccountIdAndCancelledAtIsNullOrderByCurrentTermEndDesc(billingAccount.id!!) shouldBe null

                coVerify(exactly = 1) {
                    chargebeeApiClient.cancelSubscriptionForItems(
                        subscription.chargebeeSubscriptionId,
                        mapOf("end_of_term" to "false"),
                    )
                }
            }

            it("[200] idempotent replay returns original response, does not double-apply credit grant") {
                val accountUid = UUID.randomUUID()
                val actorUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal.ZERO,
                        currentPlanStatus = BillingPlanStatus.INACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUid

                val body = mapOf(
                    "accountUid" to accountUid,
                    "planCode" to "trial",
                    "grantCatalogCredits" to true,
                    "idempotencyKey" to "plan-replay-001",
                )

                val first = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/billing/plan/adjustments", body),
                    PlanAdjustmentResponse::class.java,
                )
                val second = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/billing/plan/adjustments", body),
                    PlanAdjustmentResponse::class.java,
                )

                first.body()!!.balanceAfter shouldBe BigDecimal("50")
                second.body()!!.balanceAfter shouldBe BigDecimal("50")
                second.body()!!.creditsGranted shouldBe BigDecimal("50")

                billingAccountRepository.findByAccountUid(accountUid)!!.currentBalance shouldBe BigDecimal("50")
            }

            it("[200] missing billing account is lazy-created (pay-as-you-go grant first), then plan adjustment applied on top") {
                val accountUid = UUID.randomUUID()
                val actorUid = UUID.randomUUID()
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/plan/adjustments",
                        mapOf(
                            "accountUid" to accountUid,
                            "planCode" to "beta",
                            "grantCatalogCredits" to false,
                            "idempotencyKey" to "plan-newuser-001",
                        ),
                    ),
                    PlanAdjustmentResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.planCode shouldBe "beta"

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)!!
                accountAfter.currentPlanCode shouldBe "beta"
                accountAfter.currentPlanStatus shouldBe BillingPlanStatus.ACTIVE
                accountAfter.currentBalance shouldBe BigDecimal("50")

                val defaultGrant = billingBalanceHistoryRepository
                    .findByBillingAccountIdOrderByCreatedAtAsc(accountAfter.id!!)
                defaultGrant.size shouldBe 1
                defaultGrant[0].sourceType shouldBe BalanceSourceType.PAY_AS_YOU_GO
                defaultGrant[0].productCode shouldBe "pay_as_you_go"

                billingPlanHistoryRepository.findByIdempotencyKey("plan-newuser-001") shouldNotBe null
            }

            it("[200] lazy-created account with planCode=pay_as_you_go + grantCatalogCredits=true is NOT double-granted") {
                val accountUid = UUID.randomUUID()
                val actorUid = UUID.randomUUID()
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/plan/adjustments",
                        mapOf(
                            "accountUid" to accountUid,
                            "planCode" to "pay_as_you_go",
                            "grantCatalogCredits" to true,
                            "idempotencyKey" to "plan-newuser-nodouble-001",
                        ),
                    ),
                    PlanAdjustmentResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.creditsGranted shouldBe BigDecimal.ZERO

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)!!
                accountAfter.currentBalance shouldBe BigDecimal("50")
                val rows = billingBalanceHistoryRepository.findByBillingAccountIdOrderByCreatedAtAsc(accountAfter.id!!)
                rows.size shouldBe 1
                rows[0].sourceType shouldBe BalanceSourceType.PAY_AS_YOU_GO
                billingBalanceHistoryRepository.findByIdempotencyKey("plan-grant:plan-newuser-nodouble-001") shouldBe null
            }

            it("[400] rejects null planCode (planCode is required)") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(accountUid = accountUid, accessStatus = AccessStatus.ACTIVE)
                )
                coEvery { userSecurityContext.getCurrentUserUid() } returns UUID.randomUUID()

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/plan/adjustments",
                            mapOf<String, Any?>(
                                "accountUid" to accountUid,
                                "planCode" to null,
                                "grantCatalogCredits" to true,
                                "idempotencyKey" to "plan-bad-001",
                            ),
                        ),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST
                billingPlanHistoryRepository.findByIdempotencyKey("plan-bad-001") shouldBe null
            }

            it("[400] rejects Chargebee-managed plan codes (SUBSCRIPTION / ONE_TIME)") {
                ensureCatalogRow(
                    BillingProductCatalog(
                        code = "subscription_for_plan_test",
                        name = "Subscription Test",
                        creditsAmount = BigDecimal("100"),
                        productType = ProductType.SUBSCRIPTION,
                    )
                )
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(accountUid = accountUid, accessStatus = AccessStatus.ACTIVE)
                )
                coEvery { userSecurityContext.getCurrentUserUid() } returns UUID.randomUUID()

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/plan/adjustments",
                            mapOf(
                                "accountUid" to accountUid,
                                "planCode" to "subscription_for_plan_test",
                                "grantCatalogCredits" to false,
                                "idempotencyKey" to "plan-sub-001",
                            ),
                        ),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[404] plan code not in catalog") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(accountUid = accountUid, accessStatus = AccessStatus.ACTIVE)
                )
                coEvery { userSecurityContext.getCurrentUserUid() } returns UUID.randomUUID()

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/plan/adjustments",
                            mapOf(
                                "accountUid" to accountUid,
                                "planCode" to "ghost_plan",
                                "grantCatalogCredits" to false,
                                "idempotencyKey" to "plan-ghost-001",
                            ),
                        ),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[404] idempotencyKey already used on another account — replay path returns 404 and does NOT lazy-create") {
                val ownerAccountUid = UUID.randomUUID()
                val foreignAccountUid = UUID.randomUUID()
                val ownerAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = ownerAccountUid,
                        currentBalance = BigDecimal.ZERO,
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                billingPlanHistoryRepository.save(
                    BillingPlanHistory(
                        billingAccountId = ownerAccount.id!!,
                        planCode = "beta",
                        subscriptionStatus = BillingPlanStatus.ACTIVE,
                        eventType = PlanHistoryEventType.MANUAL_OVERRIDE,
                        actorUserUid = UUID.randomUUID(),
                        idempotencyKey = "shared-plan-key",
                    )
                )
                coEvery { userSecurityContext.getCurrentUserUid() } returns UUID.randomUUID()

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/plan/adjustments",
                            mapOf(
                                "accountUid" to foreignAccountUid,
                                "planCode" to "beta",
                                "grantCatalogCredits" to false,
                                "idempotencyKey" to "shared-plan-key",
                            ),
                        ),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.NOT_FOUND

                billingAccountRepository.findByAccountUid(foreignAccountUid) shouldBe null
            }

            it("[502] Chargebee cancel fails — admin endpoint returns 502 and local state is unchanged") {
                val accountUid = UUID.randomUUID()
                val actorUid = UUID.randomUUID()
                val billingAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("5"),
                        currentPlanCode = "practice_10",
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                val subscription = billingSubscriptionRepository.save(
                    BillingSubscription(
                        billingAccountId = billingAccount.id!!,
                        chargebeeSubscriptionId = "cb-sub-${UUID.randomUUID()}",
                        planCode = "practice_10",
                        status = BillingPlanStatus.ACTIVE,
                        currentTermStart = OffsetDateTime.now().minusDays(5),
                        currentTermEnd = OffsetDateTime.now().plusDays(25),
                        cancelledAt = null,
                    )
                )
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUid

                val response = mockk<HttpResponse<Any>>(relaxed = true)
                coEvery { response.getBody(String::class.java) } returns
                    Optional.of("""{"api_error_code":"internal_error"}""")
                coEvery { response.getBody(ChargebeeErrorResponse::class.java) } returns
                    Optional.of(ChargebeeErrorResponse(api_error_code = "internal_error"))
                coEvery { response.status } returns HttpStatus.INTERNAL_SERVER_ERROR
                coEvery { response.code() } returns 500
                coEvery {
                    chargebeeApiClient.cancelSubscriptionForItems(
                        subscription.chargebeeSubscriptionId,
                        mapOf("end_of_term" to "false"),
                    )
                } throws HttpClientResponseException("boom", response)

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/plan/adjustments",
                            mapOf(
                                "accountUid" to accountUid,
                                "planCode" to "enterprise",
                                "grantCatalogCredits" to false,
                                "idempotencyKey" to "plan-cancel-fail-001",
                            ),
                        ),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_GATEWAY

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)!!
                accountAfter.currentPlanCode shouldBe "practice_10"
                accountAfter.currentPlanStatus shouldBe BillingPlanStatus.ACTIVE

                val subscriptionAfter = billingSubscriptionRepository.findById(subscription.id!!)!!
                subscriptionAfter.status shouldBe BillingPlanStatus.ACTIVE
                subscriptionAfter.cancelledAt shouldBe null

                billingPlanHistoryRepository.findByIdempotencyKey("plan-cancel-fail-001") shouldBe null
            }

            it("[200] Chargebee returns 'already cancelled' — endpoint succeeds and local writes apply") {
                val accountUid = UUID.randomUUID()
                val actorUid = UUID.randomUUID()
                val billingAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("5"),
                        currentPlanCode = "practice_10",
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                val subscription = billingSubscriptionRepository.save(
                    BillingSubscription(
                        billingAccountId = billingAccount.id!!,
                        chargebeeSubscriptionId = "cb-sub-${UUID.randomUUID()}",
                        planCode = "practice_10",
                        status = BillingPlanStatus.ACTIVE,
                        cancelledAt = null,
                    )
                )
                coEvery { userSecurityContext.getCurrentUserUid() } returns actorUid

                val response = mockk<HttpResponse<Any>>(relaxed = true)
                coEvery { response.getBody(String::class.java) } returns
                    Optional.of("""{"api_error_code":"invalid_state_for_operation"}""")
                coEvery { response.getBody(ChargebeeErrorResponse::class.java) } returns
                    Optional.of(ChargebeeErrorResponse(api_error_code = "invalid_state_for_operation"))
                coEvery { response.status } returns HttpStatus.BAD_REQUEST
                coEvery { response.code() } returns 400
                coEvery {
                    chargebeeApiClient.cancelSubscriptionForItems(
                        subscription.chargebeeSubscriptionId,
                        mapOf("end_of_term" to "false"),
                    )
                } throws HttpClientResponseException("boom", response)

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/plan/adjustments",
                        mapOf(
                            "accountUid" to accountUid,
                            "planCode" to "enterprise",
                            "grantCatalogCredits" to false,
                            "idempotencyKey" to "plan-cancel-soft-001",
                        ),
                    ),
                    PlanAdjustmentResponse::class.java,
                )
                resp.status shouldBe HttpStatus.OK
                resp.body()!!.planCode shouldBe "enterprise"

                val subscriptionAfter = billingSubscriptionRepository.findById(subscription.id!!)!!
                subscriptionAfter.status shouldBe BillingPlanStatus.CANCELLED
                subscriptionAfter.cancelledAt shouldNotBe null
            }
        }

        describe("GET /v1/billing/plan/codes") {
            it("[200] returns active admin-managed plans (PAY_AS_YOU_GO/TRIAL/BETA/ENTERPRISE) ordered by code, with credits amount from catalog") {
                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/plan/codes"),
                    PlanCodeListResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                val body = resp.body()!!
                body.totalCount shouldBe 4
                body.items.map { it.code } shouldContainExactly listOf("beta", "enterprise", "pay_as_you_go", "trial")

                val trial = body.items.single { it.code == "trial" }
                trial.productType shouldBe ProductType.TRIAL
                trial.creditsAmount shouldBe BigDecimal("50")

                val beta = body.items.single { it.code == "beta" }
                beta.productType shouldBe ProductType.BETA

                val enterprise = body.items.single { it.code == "enterprise" }
                enterprise.productType shouldBe ProductType.ENTERPRISE

                val payAsYouGo = body.items.single { it.code == "pay_as_you_go" }
                payAsYouGo.productType shouldBe ProductType.PAY_AS_YOU_GO
                payAsYouGo.creditsAmount shouldBe BigDecimal("50")
            }

            it("[200] excludes purchasable products (SUBSCRIPTION / ONE_TIME) even when present in catalog") {
                ensureCatalogRow(
                    BillingProductCatalog(
                        code = "subscription_visibility_check",
                        name = "Sub Visibility",
                        creditsAmount = BigDecimal("100"),
                        productType = ProductType.SUBSCRIPTION,
                    )
                )
                ensureCatalogRow(
                    BillingProductCatalog(
                        code = "onetime_visibility_check",
                        name = "OneTime Visibility",
                        creditsAmount = BigDecimal("50"),
                        productType = ProductType.ONE_TIME,
                    )
                )

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/plan/codes"),
                    PlanCodeListResponse::class.java,
                )

                resp.body()!!.items.none { it.code == "subscription_visibility_check" } shouldBe true
                resp.body()!!.items.none { it.code == "onetime_visibility_check" } shouldBe true
            }

            it("[200] excludes inactive admin-managed rows") {
                ensureCatalogRow(
                    BillingProductCatalog(
                        code = "beta_legacy",
                        name = "Beta Legacy",
                        creditsAmount = BigDecimal.ZERO,
                        productType = ProductType.BETA,
                        isActive = false,
                    )
                )

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/plan/codes"),
                    PlanCodeListResponse::class.java,
                )

                resp.body()!!.items.none { it.code == "beta_legacy" } shouldBe true
            }
        }
    }

    private suspend fun ensureCatalogRow(row: BillingProductCatalog) {
        if (billingProductCatalogRepository.findByCode(row.code) == null) {
            billingProductCatalogRepository.save(row)
        }
    }
}
