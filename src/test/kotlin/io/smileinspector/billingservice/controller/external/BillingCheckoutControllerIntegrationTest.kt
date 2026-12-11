package io.smileinspector.billingservice.controller.external

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.micronaut.context.env.Environment
import io.micronaut.core.type.Argument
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
import io.smileinspector.billingservice.entity.BillingProductCatalog
import io.smileinspector.billingservice.entity.ChargebeePriceMapping
import io.smileinspector.billingservice.entity.GrantTrigger
import io.smileinspector.billingservice.entity.ProductType
import io.smileinspector.billingservice.repository.BillingProductCatalogRepository
import io.smileinspector.billingservice.repository.ChargebeePriceMappingRepository
import io.smileinspector.billingservice.service.ChargebeeCheckoutService
import io.smileinspector.billingservice.service.UserSecurityContext
import java.math.BigDecimal
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class BillingCheckoutControllerIntegrationTest(
    @param:Client("/") private val client: HttpClient,
    private val billingProductCatalogRepository: BillingProductCatalogRepository,
    private val chargebeePriceMappingRepository: ChargebeePriceMappingRepository,
    private val userSecurityContext: UserSecurityContext,
    private val chargebeeCheckoutService: ChargebeeCheckoutService,
) : DescribeSpec() {

    @MockBean(UserSecurityContext::class)
    fun userSecurityContext(): UserSecurityContext = mockk()

    @MockBean(ChargebeeCheckoutService::class)
    fun chargebeeCheckoutService(): ChargebeeCheckoutService = mockk()

    init {
        beforeTest {
            chargebeePriceMappingRepository.deleteAll()
            billingProductCatalogRepository.deleteAll()
            billingProductCatalogRepository.save(
                BillingProductCatalog(
                    code = "pay_as_you_go",
                    name = "Pay As You Go",
                    creditsAmount = BigDecimal("50"),
                    productType = ProductType.PAY_AS_YOU_GO,
                )
            )
            // Restore V17 trial row — other integration tests depend on it being present.
            billingProductCatalogRepository.save(
                BillingProductCatalog(
                    code = "trial",
                    name = "Trial Granted",
                    creditsAmount = BigDecimal("50"),
                    productType = ProductType.TRIAL,
                )
            )
            billingProductCatalogRepository.save(
                BillingProductCatalog(
                    code = "beta",
                    name = "Beta",
                    creditsAmount = BigDecimal.ZERO,
                    productType = ProductType.BETA,
                )
            )
            billingProductCatalogRepository.save(
                BillingProductCatalog(
                    code = "enterprise",
                    name = "Enterprise",
                    creditsAmount = BigDecimal.ZERO,
                    productType = ProductType.ENTERPRISE,
                )
            )
        }

        describe("GET /v1/billing/checkout/plan") {
            it("[200] resolves planCode via DB, calls subscription checkout, returns URL") {
                billingProductCatalogRepository.save(
                    BillingProductCatalog(
                        code = "starter_500",
                        name = "Starter 500",
                        creditsAmount = BigDecimal("500"),
                        productType = ProductType.SUBSCRIPTION,
                    )
                )
                chargebeePriceMappingRepository.save(
                    ChargebeePriceMapping(
                        chargebeeItemPriceId = "Starter-500-credits-USD-Monthly",
                        internalProductCode = "starter_500",
                        grantTrigger = GrantTrigger.SUBSCRIPTION_CREATED,
                        currencyCode = "USD",
                    )
                )

                val accountUid = UUID.randomUUID()
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery { userSecurityContext.getCurrentUserEmail() } returns "buyer@example.com"
                coEvery {
                    chargebeeCheckoutService.createSubscriptionCheckout(
                        accountUid = accountUid.toString(),
                        email = "buyer@example.com",
                        itemPriceId = "Starter-500-credits-USD-Monthly",
                    )
                } returns "https://chargebee.example/hosted/sub-abc"

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/checkout/plan?planCode=starter_500"),
                    Argument.mapOf(String::class.java, String::class.java),
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()["checkoutUrl"] shouldBe "https://chargebee.example/hosted/sub-abc"

                coVerify(exactly = 1) {
                    chargebeeCheckoutService.createSubscriptionCheckout(
                        accountUid = accountUid.toString(),
                        email = "buyer@example.com",
                        itemPriceId = "Starter-500-credits-USD-Monthly",
                    )
                }
            }

            it("[400] returns 400 when planCode is unknown") {
                val accountUid = UUID.randomUUID()
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery { userSecurityContext.getCurrentUserEmail() } returns "buyer@example.com"

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/billing/checkout/plan?planCode=nonexistent"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST

                coVerify(exactly = 0) {
                    chargebeeCheckoutService.createSubscriptionCheckout(any(), any(), any())
                }
            }

            it("[400] returns 400 when planCode query param is missing") {
                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/billing/checkout/plan"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST
            }
        }

        describe("GET /v1/billing/checkout/topup") {
            it("[200] resolves chargeCode via DB, passes currencyCode to topup checkout, returns URL") {
                billingProductCatalogRepository.save(
                    BillingProductCatalog(
                        code = "topup_500",
                        name = "Top-up 500",
                        creditsAmount = BigDecimal("500"),
                        productType = ProductType.ONE_TIME,
                    )
                )
                chargebeePriceMappingRepository.save(
                    ChargebeePriceMapping(
                        chargebeeItemPriceId = "topup_500-USD",
                        internalProductCode = "topup_500",
                        grantTrigger = GrantTrigger.PAYMENT_SUCCEEDED,
                        currencyCode = "USD",
                    )
                )

                val accountUid = UUID.randomUUID()
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery { userSecurityContext.getCurrentUserEmail() } returns "buyer@example.com"
                coEvery {
                    chargebeeCheckoutService.createTopUpCheckout(
                        accountUid = accountUid.toString(),
                        email = "buyer@example.com",
                        itemPriceId = "topup_500-USD",
                        currencyCode = "USD",
                    )
                } returns "https://chargebee.example/hosted/topup-xyz"

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/checkout/topup?chargeCode=topup_500"),
                    Argument.mapOf(String::class.java, String::class.java),
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()["checkoutUrl"] shouldBe "https://chargebee.example/hosted/topup-xyz"

                coVerify(exactly = 1) {
                    chargebeeCheckoutService.createTopUpCheckout(
                        accountUid = accountUid.toString(),
                        email = "buyer@example.com",
                        itemPriceId = "topup_500-USD",
                        currencyCode = "USD",
                    )
                }
            }

            it("[400] returns 400 when chargeCode is unknown") {
                val accountUid = UUID.randomUUID()
                coEvery { userSecurityContext.getAccountUid() } returns accountUid
                coEvery { userSecurityContext.getCurrentUserEmail() } returns "buyer@example.com"

                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.GET<Any>("/v1/billing/checkout/topup?chargeCode=nonexistent"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST

                coVerify(exactly = 0) {
                    chargebeeCheckoutService.createTopUpCheckout(any(), any(), any(), any())
                }
            }
        }
    }
}
