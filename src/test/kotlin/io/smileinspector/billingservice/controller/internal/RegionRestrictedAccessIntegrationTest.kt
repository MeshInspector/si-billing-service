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
import io.mockk.every
import io.mockk.mockk
import io.smileinspector.billingservice.auth.Permission
import io.smileinspector.billingservice.client.UsersApiClient
import io.smileinspector.billingservice.client.dto.RegionRestrictedAccountsResponse
import io.smileinspector.billingservice.dto.BalanceAdjustmentRequest
import io.smileinspector.billingservice.dto.BillingProfileResponse
import io.smileinspector.billingservice.dto.PlanAdjustmentRequest
import io.smileinspector.billingservice.dto.RefreshSnapshotRequest
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.region.RegionRestrictedAccountsProvider
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import io.smileinspector.billingservice.service.UserSecurityContext
import java.math.BigDecimal
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
class RegionRestrictedAccessIntegrationTest(
    @param:Client("/") private val client: HttpClient,
    private val billingAccountRepository: BillingAccountRepository,
    private val billingBalanceHistoryRepository: BillingBalanceHistoryRepository,
    private val userSecurityContext: UserSecurityContext,
    private val regionRestrictedAccountsProvider: RegionRestrictedAccountsProvider,
) : DescribeSpec() {

    companion object {
        val usersApiClient: UsersApiClient = mockk()
    }

    private val ownAccountUid = UUID.randomUUID()
    private val usAccountUid = UUID.randomUUID()
    private val otherAccountUid = UUID.randomUUID()

    @MockBean(UserSecurityContext::class)
    fun userSecurityContext(): UserSecurityContext = mockk()

    @MockBean(UsersApiClient::class)
    fun usersApiClient(): UsersApiClient = usersApiClient

    private suspend fun saveBillingAccount(accountUid: UUID) {
        billingAccountRepository.save(
            BillingAccount(
                accountUid = accountUid,
                currentBalance = BigDecimal("10"),
                currentPlanCode = "pay_as_you_go",
                currentPlanStatus = BillingPlanStatus.ACTIVE,
                accessStatus = AccessStatus.ACTIVE,
            )
        )
    }

    private fun forbidden(request: HttpRequest<*>) {
        val e = shouldThrow<HttpClientResponseException> {
            client.toBlocking().exchange(request, String::class.java)
        }
        e.status shouldBe HttpStatus.FORBIDDEN
    }

    init {
        beforeTest {
            billingBalanceHistoryRepository.deleteAll()
            billingAccountRepository.deleteAll()
            regionRestrictedAccountsProvider.invalidateAll()
            every { userSecurityContext.hasRootPermission() } returns true
            every { userSecurityContext.isRegionRestricted() } returns true
            every { userSecurityContext.hasPermission(any()) } answers { firstArg<String>() == Permission.ROOT_ADMIN }
            every { userSecurityContext.getAccountUid() } returns ownAccountUid
            every { userSecurityContext.getCurrentUserUid() } returns UUID.randomUUID()
            coEvery { usersApiClient.getRegionRestrictedAccounts() } returns
                RegionRestrictedAccountsResponse(listOf(usAccountUid, ownAccountUid))
        }

        describe("region restricted root admin") {
            it("[403] cannot read the billing profile of a US account") {
                saveBillingAccount(usAccountUid)
                forbidden(HttpRequest.GET<Any>("/v1/billing/profile/$usAccountUid"))
            }

            it("[200] reads the billing profile of a non-US account") {
                saveBillingAccount(otherAccountUid)
                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/profile/$otherAccountUid"),
                    BillingProfileResponse::class.java,
                )
                resp.status shouldBe HttpStatus.OK
            }

            it("[200] reads the billing profile of its own US account") {
                saveBillingAccount(ownAccountUid)
                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/profile/$ownAccountUid"),
                    BillingProfileResponse::class.java,
                )
                resp.status shouldBe HttpStatus.OK
            }

            it("[403] cannot read the balance history of a US account") {
                saveBillingAccount(usAccountUid)
                forbidden(HttpRequest.GET<Any>("/v1/billing/usage/$usAccountUid"))
            }

            it("[403] cannot adjust the balance of a US account and creates nothing") {
                forbidden(
                    HttpRequest.POST(
                        "/v1/billing/balance/adjustments",
                        BalanceAdjustmentRequest(usAccountUid, BigDecimal("5"), "support", "key-${UUID.randomUUID()}"),
                    )
                )
                billingAccountRepository.findByAccountUid(usAccountUid) shouldBe null
            }

            it("[403] cannot change the plan of a US account and creates nothing") {
                forbidden(
                    HttpRequest.POST(
                        "/v1/billing/plan/adjustments",
                        PlanAdjustmentRequest(usAccountUid, "enterprise", false, "key-${UUID.randomUUID()}"),
                    )
                )
                billingAccountRepository.findByAccountUid(usAccountUid) shouldBe null
            }

            it("[403] cannot refresh snapshots when a US account is among them") {
                saveBillingAccount(usAccountUid)
                saveBillingAccount(otherAccountUid)
                forbidden(
                    HttpRequest.POST(
                        "/v1/billing/profile/refresh",
                        RefreshSnapshotRequest(listOf(otherAccountUid, usAccountUid)),
                    )
                )
            }

            it("[403] is denied when UMS cannot list restricted accounts") {
                saveBillingAccount(otherAccountUid)
                coEvery { usersApiClient.getRegionRestrictedAccounts() } throws RuntimeException("UMS down")
                forbidden(HttpRequest.GET<Any>("/v1/billing/profile/$otherAccountUid"))
            }

            it("[403] is denied when UMS returns no account list") {
                saveBillingAccount(otherAccountUid)
                coEvery { usersApiClient.getRegionRestrictedAccounts() } returns RegionRestrictedAccountsResponse(null)
                forbidden(HttpRequest.GET<Any>("/v1/billing/profile/$otherAccountUid"))
            }
        }

        describe("unrestricted root admin") {
            it("[200] reads the billing profile of a US account") {
                every { userSecurityContext.isRegionRestricted() } returns false
                saveBillingAccount(usAccountUid)
                val resp = client.toBlocking().exchange(
                    HttpRequest.GET<Any>("/v1/billing/profile/$usAccountUid"),
                    BillingProfileResponse::class.java,
                )
                resp.status shouldBe HttpStatus.OK
            }
        }
    }
}
