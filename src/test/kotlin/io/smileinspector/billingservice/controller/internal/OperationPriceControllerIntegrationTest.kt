package io.smileinspector.billingservice.controller.internal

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
import io.smileinspector.billingservice.dto.OperationPriceListResponse
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingOperationCatalog
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingOperationCatalogRepository
import io.smileinspector.billingservice.repository.BillingOperationPriceOverrideRepository
import io.smileinspector.billingservice.service.UserSecurityContext
import java.math.BigDecimal
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class OperationPriceControllerIntegrationTest(
    @param:Client("/") private val client: HttpClient,
    private val billingAccountRepository: BillingAccountRepository,
    private val billingOperationCatalogRepository: BillingOperationCatalogRepository,
    private val billingOperationPriceOverrideRepository: BillingOperationPriceOverrideRepository,
    private val userSecurityContext: UserSecurityContext,
) : DescribeSpec() {

    @MockBean(UserSecurityContext::class)
    fun userSecurityContext(): UserSecurityContext = mockk()

    private val aligner = "caseExport:ALIGNER"
    private val retainer = "caseExport:RETAINER"

    private fun pricesUrl(accountUid: UUID) = "/v1/billing/operation-prices/$accountUid"
    private fun overrideUrl(accountUid: UUID, operationCode: String) = "${pricesUrl(accountUid)}/$operationCode"

    private suspend fun createAccount(): UUID {
        val accountUid = UUID.randomUUID()
        billingAccountRepository.save(
            BillingAccount(
                accountUid = accountUid,
                currentBalance = BigDecimal.ZERO,
                currentPlanCode = "pay_as_you_go",
                currentPlanStatus = BillingPlanStatus.ACTIVE,
                accessStatus = AccessStatus.ACTIVE,
            )
        )
        return accountUid
    }

    private fun getPrices(accountUid: UUID): OperationPriceListResponse =
        client.toBlocking().retrieve(HttpRequest.GET<Any>(pricesUrl(accountUid)), OperationPriceListResponse::class.java)

    private fun putOverride(accountUid: UUID, operationCode: String, creditsCost: Any): OperationPriceListResponse =
        client.toBlocking().retrieve(
            HttpRequest.PUT(overrideUrl(accountUid, operationCode), mapOf("creditsCost" to creditsCost)),
            OperationPriceListResponse::class.java,
        )

    init {
        beforeTest {
            coEvery { userSecurityContext.isRegionRestricted() } returns false
            billingOperationPriceOverrideRepository.deleteAll()
            billingAccountRepository.deleteAll()
            billingOperationCatalogRepository.deleteAll()
            billingOperationCatalogRepository.save(BillingOperationCatalog(aligner, "Case export: Aligner", BigDecimal("30")))
            billingOperationCatalogRepository.save(BillingOperationCatalog(retainer, "Case export: Retainer", BigDecimal("2")))
            billingOperationCatalogRepository.save(
                BillingOperationCatalog("caseExport:OLD", "Old", BigDecimal("1"), isActive = false)
            )
        }

        describe("operation price overrides") {
            it("[200] lists active operations with catalog prices when the account has no overrides") {
                val accountUid = createAccount()

                val items = getPrices(accountUid).items

                items.map { it.operationCode } shouldBe listOf(aligner, retainer)
                items.all { it.overrideCreditsCost == null } shouldBe true
                items.first().effectiveCreditsCost.compareTo(BigDecimal("30")) shouldBe 0
            }

            it("[200] creates, updates and removes an override") {
                val accountUid = createAccount()

                putOverride(accountUid, aligner, 20)
                val updated = putOverride(accountUid, aligner, 25).items.first { it.operationCode == aligner }
                updated.overrideCreditsCost!!.compareTo(BigDecimal("25")) shouldBe 0
                updated.effectiveCreditsCost.compareTo(BigDecimal("25")) shouldBe 0
                billingOperationPriceOverrideRepository.count() shouldBe 1

                val removed = client.toBlocking().retrieve(
                    HttpRequest.DELETE<Any>(overrideUrl(accountUid, aligner)),
                    OperationPriceListResponse::class.java,
                ).items.first { it.operationCode == aligner }
                removed.overrideCreditsCost shouldBe null
                removed.effectiveCreditsCost.compareTo(BigDecimal("30")) shouldBe 0
                billingOperationPriceOverrideRepository.count() shouldBe 0
            }

            it("[404] rejects an override for an unknown operation") {
                val accountUid = createAccount()

                val ex = shouldThrow<HttpClientResponseException> { putOverride(accountUid, "caseExport:OLD", 5) }
                ex.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[404] rejects an override for an account without billing") {
                val ex = shouldThrow<HttpClientResponseException> { putOverride(UUID.randomUUID(), aligner, 5) }
                ex.status shouldBe HttpStatus.NOT_FOUND
            }

            it("[200] /current returns the prices of the caller's account with overrides applied") {
                val accountUid = createAccount()
                putOverride(accountUid, aligner, 300)
                coEvery { userSecurityContext.getAccountUid() } returns accountUid

                val items = client.toBlocking().retrieve(
                    HttpRequest.GET<Any>("/v1/billing/operation-prices/current"),
                    OperationPriceListResponse::class.java,
                ).items

                items.first { it.operationCode == aligner }.effectiveCreditsCost.compareTo(BigDecimal("300")) shouldBe 0
                items.first { it.operationCode == retainer }.effectiveCreditsCost.compareTo(BigDecimal("2")) shouldBe 0
            }

            it("[400] rejects a negative price") {
                val accountUid = createAccount()

                val ex = shouldThrow<HttpClientResponseException> { putOverride(accountUid, aligner, -1) }
                ex.status shouldBe HttpStatus.BAD_REQUEST
            }
        }
    }
}
