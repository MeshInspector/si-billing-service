package io.smileinspector.billingservice.controller.external

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.micronaut.context.env.Environment
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.test.annotation.MockBean
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.mockk.coEvery
import io.mockk.mockk
import io.smileinspector.billingservice.client.UsersApiClient
import io.smileinspector.billingservice.client.dto.UserUidsResponse
import io.smileinspector.billingservice.dto.BalanceHistoryListResponse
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
class BillingUsageControllerIntegrationTest(
    @param:Client("/") private val client: HttpClient,
    private val billingAccountRepository: BillingAccountRepository,
    private val billingBalanceHistoryRepository: BillingBalanceHistoryRepository,
    private val userSecurityContext: UserSecurityContext,
) : DescribeSpec() {

    @MockBean(UserSecurityContext::class)
    fun userSecurityContext(): UserSecurityContext = mockk()

    @MockBean(UsersApiClient::class)
    fun usersApiClient(): UsersApiClient = mockk {
        coEvery { getUsersByUids(any()) } returns UserUidsResponse(emptyList())
    }

    init {
        beforeTest {
            billingBalanceHistoryRepository.deleteAll()
            billingAccountRepository.deleteAll()
        }

        describe("GET /v1/billing/usage") {
            it("[200] returns envelope with all entries for the given sourceRef, scoped to caller account") {
                val accountUid = UUID.randomUUID()
                val otherAccountUid = UUID.randomUUID()
                val billingAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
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
                        billingAccountId = billingAccount.id!!,
                        operationType = "ai_case_analysis",
                        amountDelta = BigDecimal("-10"),
                        balanceBefore = BigDecimal("100"),
                        balanceAfter = BigDecimal("90"),
                        sourceType = BalanceSourceType.USAGE,
                        sourceRef = "case_42",
                        idempotencyKey = "req-mine-1",
                    )
                )
                billingBalanceHistoryRepository.save(
                    BillingBalanceHistory(
                        billingAccountId = billingAccount.id,
                        operationType = "ai_case_analysis",
                        amountDelta = BigDecimal("-5"),
                        balanceBefore = BigDecimal("90"),
                        balanceAfter = BigDecimal("85"),
                        sourceType = BalanceSourceType.USAGE,
                        sourceRef = "case_42",
                        idempotencyKey = "req-mine-2",
                    )
                )
                // record on a different account with the same sourceRef — must NOT leak
                billingBalanceHistoryRepository.save(
                    BillingBalanceHistory(
                        billingAccountId = otherAccount.id!!,
                        operationType = "ai_case_analysis",
                        amountDelta = BigDecimal("-7"),
                        balanceBefore = BigDecimal("50"),
                        balanceAfter = BigDecimal("43"),
                        sourceType = BalanceSourceType.USAGE,
                        sourceRef = "case_42",
                        idempotencyKey = "req-other-1",
                    )
                )
                // record on caller account but different sourceRef — must NOT match
                billingBalanceHistoryRepository.save(
                    BillingBalanceHistory(
                        billingAccountId = billingAccount.id,
                        operationType = "ai_case_analysis",
                        amountDelta = BigDecimal("-1"),
                        balanceBefore = BigDecimal("85"),
                        balanceAfter = BigDecimal("84"),
                        sourceType = BalanceSourceType.USAGE,
                        sourceRef = "case_other",
                        idempotencyKey = "req-mine-3",
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/usage?sourceReference=case_42"),
                    BalanceHistoryListResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                val body = resp.body()!!
                body.totalCount shouldBe 2L
                body.items.size shouldBe 2
                body.items.all { it.sourceType == BalanceSourceType.USAGE } shouldBe true
                body.items.map { it.amountDelta }.toSet() shouldBe setOf(BigDecimal("-10"), BigDecimal("-5"))
            }

            it("[200] returns empty envelope when no entries match") {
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

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/usage?sourceReference=case_unknown"),
                    BalanceHistoryListResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.totalCount shouldBe 0L
                resp.body()!!.items shouldBe emptyList()
            }

            it("[400] returns 400 when sourceRef query param is missing") {
                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/billing/usage"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[200] returns empty list when caller billing account does not exist") {
                val accountUid = UUID.randomUUID()
                coEvery { userSecurityContext.getAccountUid() } returns accountUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/usage?sourceReference=case_42"),
                    BalanceHistoryListResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.totalCount shouldBe 0L
                resp.body()!!.items shouldBe emptyList()
            }
        }

        describe("GET /v1/billing/usage/account/current") {
            it("[200] returns full history for caller account, latest first, scoped by account") {
                val accountUid = UUID.randomUUID()
                val otherAccountUid = UUID.randomUUID()
                val billingAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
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
                        billingAccountId = billingAccount.id!!,
                        operationType = "TRIAL_GRANT",
                        amountDelta = BigDecimal("50"),
                        balanceBefore = BigDecimal.ZERO,
                        balanceAfter = BigDecimal("50"),
                        sourceType = BalanceSourceType.TRIAL,
                        productCode = "trial",
                        reason = "Initial trial plan grant",
                    )
                )
                billingBalanceHistoryRepository.save(
                    BillingBalanceHistory(
                        billingAccountId = billingAccount.id,
                        operationType = "ai_case_analysis",
                        amountDelta = BigDecimal("-3"),
                        balanceBefore = BigDecimal("50"),
                        balanceAfter = BigDecimal("47"),
                        sourceType = BalanceSourceType.USAGE,
                        sourceRef = "case_42",
                        idempotencyKey = "req-current-1",
                    )
                )
                billingBalanceHistoryRepository.save(
                    BillingBalanceHistory(
                        billingAccountId = otherAccount.id!!,
                        operationType = "ai_case_analysis",
                        amountDelta = BigDecimal("-7"),
                        balanceBefore = BigDecimal("50"),
                        balanceAfter = BigDecimal("43"),
                        sourceType = BalanceSourceType.USAGE,
                        sourceRef = "case_other",
                        idempotencyKey = "req-other-2",
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/usage/account/current"),
                    BalanceHistoryListResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                val body = resp.body()!!
                body.totalCount shouldBe 2L
                body.items.size shouldBe 2
                body.items[0].sourceType shouldBe BalanceSourceType.USAGE
                body.items[0].amountDelta shouldBe BigDecimal("-3")
                body.items[0].reason shouldBe null
                body.items[1].sourceType shouldBe BalanceSourceType.TRIAL
                body.items[1].amountDelta shouldBe BigDecimal("50")
                body.items[1].reason shouldBe "Initial trial plan grant"
            }

            it("[200] returns empty envelope when caller account has no history") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("5"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/usage/account/current"),
                    BalanceHistoryListResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.totalCount shouldBe 0L
                resp.body()!!.items shouldBe emptyList()
            }

            it("[200] returns empty list when caller billing account does not exist") {
                val accountUid = UUID.randomUUID()
                coEvery { userSecurityContext.getAccountUid() } returns accountUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/usage/account/current"),
                    BalanceHistoryListResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.totalCount shouldBe 0L
                resp.body()!!.items shouldBe emptyList()
            }

            it("[200] paginates correctly: totalCount is total across pages, each page has pageSize rows max") {
                val accountUid = UUID.randomUUID()
                val billingAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("100"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                (1..5).forEach { i ->
                    billingBalanceHistoryRepository.save(
                        BillingBalanceHistory(
                            billingAccountId = billingAccount.id!!,
                            operationType = "ai_case_analysis",
                            amountDelta = BigDecimal("-$i"),
                            balanceBefore = BigDecimal("100"),
                            balanceAfter = BigDecimal("${100 - i}"),
                            sourceType = BalanceSourceType.USAGE,
                            sourceRef = "case_$i",
                            idempotencyKey = "req-page-$i",
                        )
                    )
                }
                coEvery { userSecurityContext.getAccountUid() } returns accountUid

                val firstPage = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/usage/account/current?page=0&size=2"),
                    BalanceHistoryListResponse::class.java,
                ).body()!!
                firstPage.totalCount shouldBe 5L
                firstPage.page shouldBe 0
                firstPage.pageSize shouldBe 2
                firstPage.items.size shouldBe 2

                val secondPage = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/usage/account/current?page=1&size=2"),
                    BalanceHistoryListResponse::class.java,
                ).body()!!
                secondPage.totalCount shouldBe 5L
                secondPage.items.size shouldBe 2

                val lastPage = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/usage/account/current?page=2&size=2"),
                    BalanceHistoryListResponse::class.java,
                ).body()!!
                lastPage.totalCount shouldBe 5L
                lastPage.items.size shouldBe 1

                val allKeys = (firstPage.items + secondPage.items + lastPage.items)
                    .map { it.amountDelta }
                    .toSet()
                allKeys.size shouldBe 5
            }

            it("[200] caps page size to Micronaut's configured max when client asks for more") {
                // Non-obvious: Micronaut silently caps ?size to max-page-size (default 100), no 400 returned.
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("5"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/usage/account/current?size=500"),
                    BalanceHistoryListResponse::class.java,
                )
                resp.status shouldBe HttpStatus.OK
                resp.body()!!.pageSize shouldBe 100
            }
        }

    }
}
