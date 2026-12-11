package io.smileinspector.billingservice.controller.internal

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.micronaut.context.env.Environment
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.test.annotation.MockBean
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.smileinspector.billingservice.auth.Permission
import io.smileinspector.billingservice.client.UsersApiClient
import io.smileinspector.billingservice.client.dto.AccountResponse
import io.smileinspector.billingservice.dto.BillingProfileResponse
import io.smileinspector.billingservice.dto.PaymentStatus as PaymentStatusDto
import io.smileinspector.billingservice.dto.RefreshSnapshotRequest
import io.smileinspector.billingservice.dto.RefreshSnapshotResponse
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.PaymentStatus
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import io.smileinspector.billingservice.service.UserSecurityContext
import java.math.BigDecimal
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class BillingProfileControllerIntegrationTest(
    @param:Client("/") private val client: HttpClient,
    private val billingAccountRepository: BillingAccountRepository,
    private val billingBalanceHistoryRepository: BillingBalanceHistoryRepository,
    private val userSecurityContext: UserSecurityContext,
) : DescribeSpec() {

    @MockBean(UserSecurityContext::class)
    fun userSecurityContext(): UserSecurityContext = mockk()

    @MockBean(UsersApiClient::class)
    fun usersApiClient(): UsersApiClient = mockk {
        coEvery { getAccount(any()) } answers { umsAccounts.getValue(firstArg()) }
    }

    init {
        beforeTest {
            coEvery { userSecurityContext.isRegionRestricted() } returns false
            billingBalanceHistoryRepository.deleteAll()
            billingAccountRepository.deleteAll()
            every { userSecurityContext.hasRootPermission() } returns true
        }

        describe("GET /v1/billing/profile/{accountUid}") {
            it("[200] returns profile body for existing account") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        chargebeeCustomerId = "cus_test_123",
                        currentBalance = BigDecimal("150"),
                        currentPlanCode = "pro_monthly",
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                        lastPaymentStatus = PaymentStatus.SUCCEEDED,
                    )
                )

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/profile/$accountUid"),
                    BillingProfileResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                val body = resp.body()
                body.accountUid shouldBe accountUid
                body.chargebeeCustomerId shouldBe "cus_test_123"
                body.currentPlanCode shouldBe "pro_monthly"
                body.currentPlanStatus shouldBe BillingPlanStatus.ACTIVE
                body.accessStatus shouldBe AccessStatus.ACTIVE
                body.lastPaymentStatus shouldBe PaymentStatusDto.SUCCEEDED
                body.currentBalance shouldBe BigDecimal("150")
                body.canPerformBillableOperations shouldBe true
            }

            it("[200] canPerformBillableOperations is true for paid plan with zero balance") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        chargebeeCustomerId = "cus_drained",
                        currentBalance = BigDecimal.ZERO,
                        currentPlanCode = "pro_monthly",
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )

                val body = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/profile/$accountUid"),
                    BillingProfileResponse::class.java,
                ).body()

                body.currentBalance shouldBe BigDecimal.ZERO
                body.canPerformBillableOperations shouldBe true
            }

            it("[200] canPerformBillableOperations is false for paid plan with strictly-negative balance") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        chargebeeCustomerId = "cus_overdrawn",
                        currentBalance = BigDecimal("-0.01"),
                        currentPlanCode = "pro_monthly",
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )

                val body = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/profile/$accountUid"),
                    BillingProfileResponse::class.java,
                ).body()

                body.currentBalance shouldBe BigDecimal("-0.01")
                body.canPerformBillableOperations shouldBe false
            }

            it("[200] canPerformBillableOperations is true for unlimited plan even with zero balance") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal.ZERO,
                        currentPlanCode = "enterprise",
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )

                val body = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/profile/$accountUid"),
                    BillingProfileResponse::class.java,
                ).body()

                body.currentPlanCode shouldBe "enterprise"
                body.currentBalance shouldBe BigDecimal.ZERO
                body.canPerformBillableOperations shouldBe true
            }

            it("[200] returns profile with nullable fields for freshly-created account") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(accountUid = accountUid)
                )

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/profile/$accountUid"),
                    BillingProfileResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                val body = resp.body()
                body.accountUid shouldBe accountUid
                body.chargebeeCustomerId shouldBe null
                body.currentPlanCode shouldBe "pay_as_you_go"
                body.currentPlanStatus shouldBe BillingPlanStatus.INACTIVE
                body.accessStatus shouldBe AccessStatus.INACTIVE
                body.lastPaymentStatus shouldBe null
                body.currentBalance shouldBe BigDecimal.ZERO
                body.canPerformBillableOperations shouldBe false
            }

            it("[404] returns 404 when account not found") {
                val missing = UUID.randomUUID()
                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/billing/profile/$missing"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[400] returns 400 when accountUid is not a valid UUID") {
                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/billing/profile/not-a-uuid"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[200] returns the profile of an own sub-account to a sub-account manager") {
                val parentAccountUid = UUID.randomUUID()
                val subAccountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = subAccountUid,
                        currentBalance = BigDecimal("7"),
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                every { userSecurityContext.hasRootPermission() } returns false
                every { userSecurityContext.hasPermission(Permission.MANAGE_SUB_ACCOUNTS) } returns true
                every { userSecurityContext.getAccountUid() } returns parentAccountUid
                umsAccounts[subAccountUid] = AccountResponse(uid = subAccountUid, accountName = "Sub", parentAccountUid = parentAccountUid)

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/profile/$subAccountUid"),
                    BillingProfileResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body().currentBalance shouldBe BigDecimal("7")
            }

            it("[403] rejects a sub-account manager reading a foreign account") {
                val foreignAccountUid = UUID.randomUUID()
                every { userSecurityContext.hasRootPermission() } returns false
                every { userSecurityContext.hasPermission(Permission.MANAGE_SUB_ACCOUNTS) } returns true
                every { userSecurityContext.getAccountUid() } returns UUID.randomUUID()
                umsAccounts[foreignAccountUid] = AccountResponse(uid = foreignAccountUid, accountName = "Sub", parentAccountUid = null)

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/billing/profile/$foreignAccountUid"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.FORBIDDEN
            }
        }

        describe("POST /v1/billing/profile/{accountUid}") {
            val internalAuthHeader = "Bearer test-internal-auth-token"

            it("[200] lazily creates a billing account with the pay-as-you-go plan when none exists") {
                val accountUid = UUID.randomUUID()

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST<Any>("/v1/billing/profile/$accountUid", null)
                        .header("Authorization", internalAuthHeader),
                    BillingProfileResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                val body = resp.body()
                body.accountUid shouldBe accountUid
                body.chargebeeCustomerId shouldBe null
                body.currentPlanCode shouldBe "pay_as_you_go"
                body.currentPlanStatus shouldBe BillingPlanStatus.ACTIVE
                body.accessStatus shouldBe AccessStatus.ACTIVE
                body.canPerformBillableOperations shouldBe true

                val persisted = billingAccountRepository.findByAccountUid(accountUid)
                persisted shouldNotBe null
                persisted!!.currentBalance shouldBe body.currentBalance
            }

            it("[200] creates a profile with zero balance and no grant when initialGrant=false") {
                val accountUid = UUID.randomUUID()

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST<Any>("/v1/billing/profile/$accountUid?initialGrant=false", null)
                        .header("Authorization", internalAuthHeader),
                    BillingProfileResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body().currentBalance.compareTo(BigDecimal.ZERO) shouldBe 0
                resp.body().currentPlanCode shouldBe "pay_as_you_go"
                billingBalanceHistoryRepository.count() shouldBe 0L
            }

            it("[200] accepts a non-JSON Content-Type since there is no request body") {
                val accountUid = UUID.randomUUID()

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST<Any>("/v1/billing/profile/$accountUid", null)
                        .header("Authorization", internalAuthHeader)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED_TYPE),
                    BillingProfileResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body().accountUid shouldBe accountUid
            }

            it("[200] is idempotent: returns the existing profile without re-granting trial") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        chargebeeCustomerId = "cus_existing",
                        currentBalance = BigDecimal("321"),
                        currentPlanCode = "pro_monthly",
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST<Any>("/v1/billing/profile/$accountUid", null)
                        .header("Authorization", internalAuthHeader),
                    BillingProfileResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                val body = resp.body()
                body.accountUid shouldBe accountUid
                body.chargebeeCustomerId shouldBe "cus_existing"
                body.currentPlanCode shouldBe "pro_monthly"
                body.currentBalance shouldBe BigDecimal("321")
            }

            it("[401] returns 401 when Authorization header is missing") {
                val accountUid = UUID.randomUUID()
                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST<Any>("/v1/billing/profile/$accountUid", null),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.UNAUTHORIZED
                billingAccountRepository.findByAccountUid(accountUid) shouldBe null
            }

            it("[401] returns 401 when the token is wrong (no account created)") {
                val accountUid = UUID.randomUUID()
                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST<Any>("/v1/billing/profile/$accountUid", null)
                            .header("Authorization", "Bearer wrong-token"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.UNAUTHORIZED
                billingAccountRepository.findByAccountUid(accountUid) shouldBe null
            }

            it("[401] returns 401 when the token is sent without the Bearer prefix") {
                val accountUid = UUID.randomUUID()
                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST<Any>("/v1/billing/profile/$accountUid", null)
                            .header("Authorization", "test-internal-auth-token"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.UNAUTHORIZED
            }

            it("[400] returns 400 when accountUid is not a valid UUID") {
                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST<Any>("/v1/billing/profile/not-a-uuid", null)
                            .header("Authorization", internalAuthHeader),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST
            }
        }

        describe("POST /v1/billing/profile/refresh") {
            suspend fun saveAccount(accountUid: UUID) =
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("10"),
                        currentPlanCode = "pro_monthly",
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )

            it("[200] publishes snapshots for existing accounts and reports missing ones in notFound") {
                val existing1 = UUID.randomUUID()
                val existing2 = UUID.randomUUID()
                val missing = UUID.randomUUID()
                saveAccount(existing1)
                saveAccount(existing2)

                val resp = client.toBlocking().exchange(
                    HttpRequest.POST("/v1/billing/profile/refresh", RefreshSnapshotRequest(listOf(existing1, missing, existing2))),
                    RefreshSnapshotResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                val body = resp.body()
                body.requested shouldBe 3
                body.published shouldBe 2
                body.notFound shouldBe listOf(missing)
            }

            it("[200] deduplicates repeated accountUids") {
                val existing = UUID.randomUUID()
                val missing = UUID.randomUUID()
                saveAccount(existing)

                val body = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/profile/refresh",
                        RefreshSnapshotRequest(listOf(existing, existing, missing, missing)),
                    ),
                    RefreshSnapshotResponse::class.java,
                ).body()

                body.requested shouldBe 2
                body.published shouldBe 1
                body.notFound shouldBe listOf(missing)
            }

            it("[400] rejects an empty accountUids list") {
                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST("/v1/billing/profile/refresh", RefreshSnapshotRequest(emptyList())),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[400] rejects more than 100 accountUids") {
                val tooMany = (1..101).map { UUID.randomUUID() }
                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST("/v1/billing/profile/refresh", RefreshSnapshotRequest(tooMany)),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST
            }
        }
    }

    companion object {
        private val umsAccounts = mutableMapOf<UUID, AccountResponse>()
    }
}
