package io.smileinspector.billingservice.controller.external

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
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
import io.smileinspector.billingservice.dto.BillingProfileResponse
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.BillingSubscription
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingSubscriptionRepository
import io.smileinspector.billingservice.service.UserSecurityContext
import jakarta.inject.Singleton
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.Optional
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
@Property(name = "test.chargebee.cancel.mock", value = "true")
class BillingSubscriptionCancellationControllerIntegrationTest(
    @param:Client("/") private val client: HttpClient,
    private val billingAccountRepository: BillingAccountRepository,
    private val billingSubscriptionRepository: BillingSubscriptionRepository,
    private val userSecurityContext: UserSecurityContext,
    private val chargebeeApiClient: ChargebeeApiClient,
) : DescribeSpec() {

    companion object {
        val chargebeeApiClientMock: ChargebeeApiClient = mockk(relaxed = true)
    }

    @Factory
    @Requires(property = "test.chargebee.cancel.mock", value = "true")
    class TestChargebeeApiClientFactory {
        @Singleton
        @Replaces(ChargebeeApiClient::class)
        fun chargebeeApiClient(): ChargebeeApiClient = chargebeeApiClientMock
    }

    @MockBean(UserSecurityContext::class)
    fun userSecurityContext(): UserSecurityContext = mockk()

    init {
        beforeTest {
            clearMocks(chargebeeApiClientMock)
            billingSubscriptionRepository.deleteAll()
            billingAccountRepository.deleteAll()
        }

        describe("DELETE /v1/billing/checkout/plan") {
            it("[200] cancels the active Chargebee subscription, reverts to pay_as_you_go, leaves credits untouched") {
                val accountUid = UUID.randomUUID()
                val billingAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        chargebeeCustomerId = accountUid.toString(),
                        currentBalance = BigDecimal("30"),
                        currentPlanCode = "pro_15",
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                val subscription = billingSubscriptionRepository.save(
                    BillingSubscription(
                        billingAccountId = billingAccount.id!!,
                        chargebeeSubscriptionId = "cb-sub-${UUID.randomUUID()}",
                        planCode = "pro_15",
                        status = BillingPlanStatus.ACTIVE,
                        currentTermStart = OffsetDateTime.now().minusDays(5),
                        currentTermEnd = OffsetDateTime.now().plusDays(25),
                        cancelledAt = null,
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery {
                    chargebeeApiClient.cancelSubscriptionForItems(
                        subscription.chargebeeSubscriptionId,
                        mapOf("end_of_term" to "false"),
                    )
                } returns HttpResponse.ok("")

                val resp = client.toBlocking().exchange(
                    HttpRequest.DELETE<Any>("/v1/billing/checkout/plan"),
                    BillingProfileResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                val body = resp.body()
                body.currentPlanCode shouldBe "pay_as_you_go"
                body.currentPlanStatus shouldBe BillingPlanStatus.ACTIVE
                body.accessStatus shouldBe AccessStatus.ACTIVE
                body.currentBalance shouldBe BigDecimal("30")

                val subscriptionAfter = billingSubscriptionRepository.findById(subscription.id!!)!!
                subscriptionAfter.status shouldBe BillingPlanStatus.CANCELLED
                subscriptionAfter.cancelledAt shouldNotBe null

                coVerify(exactly = 1) {
                    chargebeeApiClient.cancelSubscriptionForItems(
                        subscription.chargebeeSubscriptionId,
                        mapOf("end_of_term" to "false"),
                    )
                }
            }

            it("[200] no active subscription — Chargebee is not called, account ends on pay_as_you_go, credits untouched") {
                val accountUid = UUID.randomUUID()
                billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("12"),
                        currentPlanCode = "pay_as_you_go",
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid

                val body = client.toBlocking().exchange(
                    HttpRequest.DELETE<Any>("/v1/billing/checkout/plan"),
                    BillingProfileResponse::class.java,
                ).body()

                body.currentPlanCode shouldBe "pay_as_you_go"
                body.currentBalance shouldBe BigDecimal("12")
                coVerify(exactly = 0) { chargebeeApiClient.cancelSubscriptionForItems(any(), any()) }
            }

            it("[404] no billing account for the caller") {
                coEvery { userSecurityContext.getAccountUid() } returns UUID.randomUUID()

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.DELETE<Any>("/v1/billing/checkout/plan"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[502] Chargebee cancel fails — endpoint returns 502 and local state is unchanged") {
                val accountUid = UUID.randomUUID()
                val billingAccount = billingAccountRepository.save(
                    BillingAccount(
                        accountUid = accountUid,
                        currentBalance = BigDecimal("30"),
                        currentPlanCode = "pro_15",
                        currentPlanStatus = BillingPlanStatus.ACTIVE,
                        accessStatus = AccessStatus.ACTIVE,
                    )
                )
                val subscription = billingSubscriptionRepository.save(
                    BillingSubscription(
                        billingAccountId = billingAccount.id!!,
                        chargebeeSubscriptionId = "cb-sub-${UUID.randomUUID()}",
                        planCode = "pro_15",
                        status = BillingPlanStatus.ACTIVE,
                        currentTermStart = OffsetDateTime.now().minusDays(5),
                        currentTermEnd = OffsetDateTime.now().plusDays(25),
                        cancelledAt = null,
                    )
                )
                coEvery { userSecurityContext.getAccountUid() } returns accountUid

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
                        HttpRequest.DELETE<Any>("/v1/billing/checkout/plan"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_GATEWAY

                val accountAfter = billingAccountRepository.findByAccountUid(accountUid)!!
                accountAfter.currentPlanCode shouldBe "pro_15"
                accountAfter.currentPlanStatus shouldBe BillingPlanStatus.ACTIVE

                val subscriptionAfter = billingSubscriptionRepository.findById(subscription.id!!)!!
                subscriptionAfter.status shouldBe BillingPlanStatus.ACTIVE
                subscriptionAfter.cancelledAt shouldBe null
            }
        }
    }
}
