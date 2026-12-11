package io.smileinspector.billingservice.controller

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.micronaut.context.env.Environment
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.smileinspector.billingservice.dto.BillingProductItem
import io.smileinspector.billingservice.dto.BillingProductListResponse
import io.smileinspector.billingservice.entity.BillingProductCatalog
import io.smileinspector.billingservice.entity.ChargebeePriceMapping
import io.smileinspector.billingservice.entity.GrantTrigger
import io.smileinspector.billingservice.entity.ProductType
import io.smileinspector.billingservice.repository.BillingProductCatalogRepository
import io.smileinspector.billingservice.repository.ChargebeePriceMappingRepository
import java.math.BigDecimal

@MicronautTest(transactional = false, environments = [Environment.TEST])
class BillingProductControllerIntegrationTest(
    @param:Client("/") private val client: HttpClient,
    private val billingProductCatalogRepository: BillingProductCatalogRepository,
    private val chargebeePriceMappingRepository: ChargebeePriceMappingRepository,
) : DescribeSpec() {

    init {
        beforeTest {
            chargebeePriceMappingRepository.deleteAll()
            billingProductCatalogRepository.deleteAll()
            billingProductCatalogRepository.save(
                BillingProductCatalog(code = "pay_as_you_go", name = "Pay As You Go", creditsAmount = BigDecimal("50"), productType = ProductType.PAY_AS_YOU_GO)
            )
            billingProductCatalogRepository.save(
                BillingProductCatalog(code = "trial", name = "Trial", creditsAmount = BigDecimal("50"), productType = ProductType.TRIAL)
            )
            billingProductCatalogRepository.save(
                BillingProductCatalog(code = "beta", name = "Beta", creditsAmount = BigDecimal.ZERO, productType = ProductType.BETA)
            )
            billingProductCatalogRepository.save(
                BillingProductCatalog(code = "enterprise", name = "Enterprise", creditsAmount = BigDecimal.ZERO, productType = ProductType.ENTERPRISE)
            )
        }

        describe("GET /v1/billing/products") {
            it("[200] returns empty groups when no purchasable products exist (internal categories are excluded)") {
                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/products"),
                    BillingProductListResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                resp.body()!!.plans shouldBe emptyList()
                resp.body()!!.topups shouldBe emptyList()
            }

            it("[200] groups SUBSCRIPTION into plans and ONE_TIME into topups, attaches active mappings, excludes inactive rows") {
                billingProductCatalogRepository.save(
                    BillingProductCatalog(code = "pro_15", name = "Pro 15", creditsAmount = BigDecimal("15"), productType = ProductType.SUBSCRIPTION)
                )
                billingProductCatalogRepository.save(
                    BillingProductCatalog(code = "topup_10", name = "Top-up 10", creditsAmount = BigDecimal("10"), productType = ProductType.ONE_TIME)
                )
                billingProductCatalogRepository.save(
                    BillingProductCatalog(code = "legacy_plan", name = "Legacy", creditsAmount = BigDecimal("100"), productType = ProductType.SUBSCRIPTION, isActive = false)
                )

                chargebeePriceMappingRepository.save(
                    ChargebeePriceMapping(chargebeeItemPriceId = "Pro-15-USD-Monthly", internalProductCode = "pro_15", grantTrigger = GrantTrigger.SUBSCRIPTION_CREATED, currencyCode = "USD")
                )
                chargebeePriceMappingRepository.save(
                    ChargebeePriceMapping(chargebeeItemPriceId = "Pro-15-EUR-Monthly", internalProductCode = "pro_15", grantTrigger = GrantTrigger.SUBSCRIPTION_CREATED, currencyCode = "EUR")
                )
                chargebeePriceMappingRepository.save(
                    ChargebeePriceMapping(chargebeeItemPriceId = "topup_10-USD", internalProductCode = "topup_10", grantTrigger = GrantTrigger.PAYMENT_SUCCEEDED, currencyCode = "USD")
                )
                chargebeePriceMappingRepository.save(
                    ChargebeePriceMapping(chargebeeItemPriceId = "Pro-15-Old", internalProductCode = "pro_15", grantTrigger = GrantTrigger.SUBSCRIPTION_CREATED, currencyCode = "GBP", isActive = false)
                )

                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/products"),
                    BillingProductListResponse::class.java,
                )

                resp.status shouldBe HttpStatus.OK
                val body = resp.body()!!
                body.plans shouldHaveSize 1
                body.topups shouldHaveSize 1

                val pro = body.plans.single()
                pro.code shouldBe "pro_15"
                pro.name shouldBe "Pro 15"
                pro.creditsAmount shouldBe BigDecimal("15")
                pro.productType shouldBe ProductType.SUBSCRIPTION
                pro.mappings shouldHaveSize 2
                pro.mappings.map { it.currencyCode }.toSet() shouldBe setOf("USD", "EUR")

                val topup = body.topups.single()
                topup.code shouldBe "topup_10"
                topup.productType shouldBe ProductType.ONE_TIME
                topup.mappings shouldHaveSize 1
                topup.mappings.single().chargebeeItemPriceId shouldBe "topup_10-USD"
                topup.mappings.single().grantTrigger shouldBe GrantTrigger.PAYMENT_SUCCEEDED
            }
        }

        describe("POST /v1/billing/products") {
            it("[201] creates a SUBSCRIPTION product with multiple currency mappings atomically") {
                val resp = client.toBlocking().exchange(
                    HttpRequest.POST(
                        "/v1/billing/products",
                        mapOf(
                            "code" to "pro_20",
                            "name" to "Pro 20",
                            "creditsAmount" to "20",
                            "productType" to "SUBSCRIPTION",
                            "mappings" to listOf(
                                mapOf("chargebeeItemPriceId" to "Pro-20-USD", "currencyCode" to "USD", "grantTrigger" to "SUBSCRIPTION_CREATED"),
                                mapOf("chargebeeItemPriceId" to "Pro-20-EUR", "currencyCode" to "EUR", "grantTrigger" to "SUBSCRIPTION_CREATED"),
                            ),
                        ),
                    ),
                    BillingProductItem::class.java,
                )

                resp.status shouldBe HttpStatus.CREATED
                val body = resp.body()!!
                body.code shouldBe "pro_20"
                body.productType shouldBe ProductType.SUBSCRIPTION
                body.mappings shouldHaveSize 2

                billingProductCatalogRepository.findByCode("pro_20") shouldNotBe null
                chargebeePriceMappingRepository.findByInternalProductCode("pro_20") shouldHaveSize 2
            }

            it("[400] rejects admin-managed product types (TRIAL/BETA/ENTERPRISE)") {
                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/products",
                            mapOf(
                                "code" to "beta_v2",
                                "name" to "Beta v2",
                                "creditsAmount" to "0",
                                "productType" to "BETA",
                                "mappings" to listOf(
                                    mapOf("chargebeeItemPriceId" to "ignored", "currencyCode" to "USD", "grantTrigger" to "SUBSCRIPTION_CREATED"),
                                ),
                            ),
                        ),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST
                billingProductCatalogRepository.findByCode("beta_v2") shouldBe null
            }

            it("[400] rejects duplicate code") {
                billingProductCatalogRepository.save(
                    BillingProductCatalog(code = "pro_30", name = "Pro 30", creditsAmount = BigDecimal("30"), productType = ProductType.SUBSCRIPTION)
                )
                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/products",
                            mapOf(
                                "code" to "pro_30",
                                "name" to "Pro 30 again",
                                "creditsAmount" to "30",
                                "productType" to "SUBSCRIPTION",
                                "mappings" to listOf(
                                    mapOf("chargebeeItemPriceId" to "any", "currencyCode" to "USD", "grantTrigger" to "SUBSCRIPTION_CREATED"),
                                ),
                            ),
                        ),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[400] rejects empty mappings list") {
                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.POST(
                            "/v1/billing/products",
                            mapOf(
                                "code" to "pro_empty",
                                "name" to "Pro Empty",
                                "creditsAmount" to "5",
                                "productType" to "SUBSCRIPTION",
                                "mappings" to emptyList<Map<String, String>>(),
                            ),
                        ),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.BAD_REQUEST
                billingProductCatalogRepository.findByCode("pro_empty") shouldBe null
            }
        }

        describe("DELETE /v1/billing/products/{code}") {
            it("[204] soft-deletes catalog row and all its active mappings") {
                billingProductCatalogRepository.save(
                    BillingProductCatalog(code = "starter_99", name = "Starter 99", creditsAmount = BigDecimal("99"), productType = ProductType.SUBSCRIPTION)
                )
                chargebeePriceMappingRepository.save(
                    ChargebeePriceMapping(chargebeeItemPriceId = "Starter-99-USD", internalProductCode = "starter_99", grantTrigger = GrantTrigger.SUBSCRIPTION_CREATED, currencyCode = "USD")
                )
                chargebeePriceMappingRepository.save(
                    ChargebeePriceMapping(chargebeeItemPriceId = "Starter-99-EUR", internalProductCode = "starter_99", grantTrigger = GrantTrigger.SUBSCRIPTION_CREATED, currencyCode = "EUR")
                )

                val resp = client.toBlocking().exchange(
                    HttpRequest.DELETE<Any>("/v1/billing/products/starter_99"),
                    String::class.java,
                )

                resp.status shouldBe HttpStatus.NO_CONTENT
                billingProductCatalogRepository.findByCode("starter_99")!!.isActive shouldBe false
                chargebeePriceMappingRepository.findByInternalProductCode("starter_99")
                    .all { !it.isActive } shouldBe true
            }

            it("[204] is idempotent on already-deleted product") {
                billingProductCatalogRepository.save(
                    BillingProductCatalog(code = "starter_77", name = "Starter 77", creditsAmount = BigDecimal("77"), productType = ProductType.SUBSCRIPTION, isActive = false)
                )

                val resp = client.toBlocking().exchange(
                    HttpRequest.DELETE<Any>("/v1/billing/products/starter_77"),
                    String::class.java,
                )

                resp.status shouldBe HttpStatus.NO_CONTENT
                billingProductCatalogRepository.findByCode("starter_77")!!.isActive shouldBe false
            }

            it("[404] returns 404 when product code does not exist") {
                val ex = shouldThrow<HttpClientResponseException> {
                    client.toBlocking().exchange(
                        HttpRequest.DELETE<Any>("/v1/billing/products/does_not_exist"),
                        String::class.java,
                    )
                }
                ex.status shouldBe HttpStatus.NOT_FOUND
            }
        }
    }
}
