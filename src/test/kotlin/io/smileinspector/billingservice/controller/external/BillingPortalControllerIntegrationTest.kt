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
import io.mockk.coVerify
import io.mockk.mockk
import io.smileinspector.billingservice.dto.BillingPortalLinkResponse
import io.smileinspector.billingservice.exceptions.ChargebeeApiException
import io.smileinspector.billingservice.exceptions.ObjectNotFoundException
import io.smileinspector.billingservice.exceptions.BillingPortalUnavailableException
import io.smileinspector.billingservice.service.ChargebeePortalService
import io.smileinspector.billingservice.service.UserSecurityContext
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class BillingPortalControllerIntegrationTest(
    @param:Client("/") private val client: HttpClient,
    private val userSecurityContext: UserSecurityContext,
    private val chargebeePortalService: ChargebeePortalService,
) : DescribeSpec() {

    @MockBean(UserSecurityContext::class)
    fun userSecurityContext(): UserSecurityContext = mockk()

    @MockBean(ChargebeePortalService::class)
    fun chargebeePortalService(): ChargebeePortalService = mockk()

    init {
        describe("GET /v1/billing/portal/current") {
            it("[200] returns portal access_url") {
                val accountUid = UUID.randomUUID()
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery {
                    chargebeePortalService.createPortalSession(accountUid)
                } returns "https://chargebee.example/portal/v2/abc"

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/portal/current"),
                    BillingPortalLinkResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body().portalUrl shouldBe "https://chargebee.example/portal/v2/abc"

                coVerify(exactly = 1) { chargebeePortalService.createPortalSession(accountUid) }
            }

            it("[409] returns 409 when service raises PortalUnavailableException") {
                val accountUid = UUID.randomUUID()
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery {
                    chargebeePortalService.createPortalSession(accountUid)
                } throws BillingPortalUnavailableException("no Chargebee customer linked")

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/billing/portal/current"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.CONFLICT
            }

            it("[404] returns 404 when service raises ObjectNotFoundException") {
                val accountUid = UUID.randomUUID()
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery {
                    chargebeePortalService.createPortalSession(accountUid)
                } throws ObjectNotFoundException("Billing account not found")

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/billing/portal/current"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[502] returns 502 when service raises ChargebeeApiException") {
                val accountUid = UUID.randomUUID()
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery {
                    chargebeePortalService.createPortalSession(accountUid)
                } throws ChargebeeApiException(
                    message = "Chargebee error",
                    upstreamStatus = 500,
                    responseBody = """{"error":"oops"}""",
                )

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/billing/portal/current"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_GATEWAY
            }
        }
    }
}
