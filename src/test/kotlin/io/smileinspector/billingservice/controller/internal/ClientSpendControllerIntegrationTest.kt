package io.smileinspector.billingservice.controller.internal

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldContainExactlyInAnyOrder
import io.kotest.matchers.comparables.shouldBeEqualComparingTo
import io.kotest.matchers.shouldBe
import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Property
import io.micronaut.context.annotation.Replaces
import io.micronaut.context.annotation.Requires
import io.micronaut.context.env.Environment
import io.micronaut.data.connection.ConnectionOperations
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.http.client.exceptions.HttpClientException
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.smileinspector.billingservice.client.UsersApiClient
import io.smileinspector.billingservice.client.dto.AccountListResponse
import io.smileinspector.billingservice.client.dto.AccountResponse
import io.smileinspector.billingservice.client.dto.UserUidsResponse
import io.smileinspector.billingservice.dto.ClientSpendSummaryResponse
import io.smileinspector.billingservice.dto.ClientTransactionListResponse
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BalanceSourceType
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingBalanceHistory
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import jakarta.inject.Singleton
import java.math.BigDecimal
import java.sql.Connection
import java.time.OffsetDateTime
import java.util.UUID

@MicronautTest(transactional = false, environments = [Environment.TEST])
@Property(name = "test.client-spend.ums-mock", value = "true")
class ClientSpendControllerIntegrationTest(
    @param:Client("/") private val client: HttpClient,
    private val billingAccountRepository: BillingAccountRepository,
    private val billingBalanceHistoryRepository: BillingBalanceHistoryRepository,
    private val connectionOperations: ConnectionOperations<Connection>,
) : DescribeSpec() {

    companion object {
        val usersApiClientMock: UsersApiClient = mockk()
        private val umsSubAccounts = mutableListOf<AccountResponse>()
        private val actorUserUid: UUID = UUID.fromString("88888888-8888-8888-8888-888888888888")
    }

    @Factory
    @Requires(property = "test.client-spend.ums-mock", value = "true")
    class TestUsersApiClientFactory {
        @Singleton
        @Replaces(UsersApiClient::class)
        fun usersApiClient(): UsersApiClient = usersApiClientMock
    }

    private fun stubUms() {
        coEvery { usersApiClientMock.listCurrentSubAccounts() } answers {
            AccountListResponse(items = umsSubAccounts.toList())
        }
        coEvery { usersApiClientMock.getUsersByUids(any()) } returns UserUidsResponse(
            listOf(UserUidsResponse.User(uid = actorUserUid, firstName = "Ann", lastName = "Admin", email = "ann@example.com"))
        )
    }

    private fun registerClient(accountName: String): UUID {
        val accountUid = UUID.randomUUID()
        umsSubAccounts += AccountResponse(uid = accountUid, accountName = accountName)
        return accountUid
    }

    private suspend fun saveBillingAccount(accountUid: UUID, currentBalance: String): BillingAccount =
        billingAccountRepository.save(
            BillingAccount(
                accountUid = accountUid,
                currentBalance = BigDecimal(currentBalance),
                currentPlanStatus = BillingPlanStatus.ACTIVE,
                accessStatus = AccessStatus.ACTIVE,
            )
        )

    private suspend fun saveHistory(
        billingAccount: BillingAccount,
        sourceType: BalanceSourceType,
        amountDelta: String,
        daysAgo: Long = 0,
        sourceRef: String? = null,
        actorUserUid: UUID? = null,
    ): BillingBalanceHistory {
        val billingBalanceHistory = billingBalanceHistoryRepository.save(
            BillingBalanceHistory(
                billingAccountId = billingAccount.id!!,
                operationType = if (sourceType == BalanceSourceType.USAGE) "CASEEXPORT:ALIGNER" else "MANUAL_ADJUSTMENT",
                amountDelta = BigDecimal(amountDelta),
                balanceBefore = BigDecimal.ZERO,
                balanceAfter = BigDecimal.ZERO,
                sourceType = sourceType,
                sourceRef = sourceRef,
                actorUserUid = actorUserUid,
                idempotencyKey = UUID.randomUUID().toString(),
            )
        )
        if (daysAgo > 0) {
            connectionOperations.executeWrite { status ->
                status.connection.prepareStatement(
                    "UPDATE billing_balance_history SET created_at = ? WHERE id = ?"
                ).use { stmt ->
                    stmt.setObject(1, OffsetDateTime.now().minusDays(daysAgo))
                    stmt.setLong(2, billingBalanceHistory.id!!)
                    stmt.executeUpdate()
                }
            }
        }
        return billingBalanceHistory
    }

    private fun getSummary(): ClientSpendSummaryResponse =
        client.toBlocking().retrieve(
            HttpRequest.GET<Any>("/v1/billing/clients/summary"),
            ClientSpendSummaryResponse::class.java,
        )

    private fun getTransactions(query: String = ""): ClientTransactionListResponse =
        client.toBlocking().retrieve(
            HttpRequest.GET<Any>("/v1/billing/clients/transactions$query"),
            ClientTransactionListResponse::class.java,
        )

    init {
        beforeTest {
            clearMocks(usersApiClientMock)
            umsSubAccounts.clear()
            stubUms()
            billingBalanceHistoryRepository.deleteAll()
            billingAccountRepository.deleteAll()
        }

        describe("GET /v1/billing/clients/summary") {
            it("[200] aggregates spending and top-ups over the caller's clients only") {
                val alphaUid = registerClient("Alpha")
                val betaUid = registerClient("Beta")
                val gammaUid = registerClient("Gamma")
                val deltaUid = registerClient("Delta")

                val alpha = saveBillingAccount(alphaUid, "88")
                saveHistory(alpha, BalanceSourceType.CHARGEBEE, "100")
                saveHistory(alpha, BalanceSourceType.USAGE, "-10")
                saveHistory(alpha, BalanceSourceType.USAGE_REFUND, "3")
                saveHistory(alpha, BalanceSourceType.MANUAL, "-5")

                val beta = saveBillingAccount(betaUid, "48")
                saveHistory(beta, BalanceSourceType.PAY_AS_YOU_GO, "50", daysAgo = 40)
                saveHistory(beta, BalanceSourceType.USAGE, "-2", daysAgo = 10)

                val delta = saveBillingAccount(deltaUid, "50")
                saveHistory(delta, BalanceSourceType.PAY_AS_YOU_GO, "50", daysAgo = 40)

                val parent = saveBillingAccount(UUID.randomUUID(), "1000")
                saveHistory(parent, BalanceSourceType.USAGE, "-500")
                val stranger = saveBillingAccount(UUID.randomUUID(), "1000")
                saveHistory(stranger, BalanceSourceType.USAGE, "-99")

                val summary = getSummary()

                summary.clientsCount shouldBe 4
                summary.activeClientsCount shouldBe 2
                summary.totalSpent shouldBeEqualComparingTo BigDecimal("9")
                summary.totalToppedUp shouldBeEqualComparingTo BigDecimal("195")
                summary.totalBalance shouldBeEqualComparingTo BigDecimal("186")
                summary.spentLast7Days shouldBeEqualComparingTo BigDecimal("7")
                summary.spentLast30Days shouldBeEqualComparingTo BigDecimal("9")
                summary.clients.map { it.accountName } shouldContainExactly listOf("Alpha", "Beta", "Delta", "Gamma")

                val alphaItem = summary.clients.single { it.accountUid == alphaUid }
                alphaItem.totalSpent shouldBeEqualComparingTo BigDecimal("7")
                alphaItem.totalToppedUp shouldBeEqualComparingTo BigDecimal("95")
                alphaItem.currentBalance shouldBeEqualComparingTo BigDecimal("88")

                val gammaItem = summary.clients.single { it.accountUid == gammaUid }
                gammaItem.currentBalance shouldBeEqualComparingTo BigDecimal.ZERO
                gammaItem.totalSpent shouldBeEqualComparingTo BigDecimal.ZERO
                gammaItem.lastActivityAt shouldBe null
            }

            it("[200] returns zeros when the caller has no clients") {
                val summary = getSummary()

                summary.clientsCount shouldBe 0
                summary.activeClientsCount shouldBe 0
                summary.totalSpent shouldBeEqualComparingTo BigDecimal.ZERO
                summary.totalBalance shouldBeEqualComparingTo BigDecimal.ZERO
                summary.clients.shouldBeEmpty()
            }

            it("[502] when UMS is unreachable") {
                coEvery { usersApiClientMock.listCurrentSubAccounts() } throws HttpClientException("Connect Error: Connection refused")

                val ex = shouldThrow<HttpClientResponseException> { getSummary() }

                ex.status shouldBe HttpStatus.BAD_GATEWAY
            }

            it("[502] when UMS refuses to list clients") {
                coEvery { usersApiClientMock.listCurrentSubAccounts() } throws
                    HttpClientResponseException("Unavailable", HttpResponse.status<Any>(HttpStatus.SERVICE_UNAVAILABLE))

                val ex = shouldThrow<HttpClientResponseException> { getSummary() }

                ex.status shouldBe HttpStatus.BAD_GATEWAY
            }
        }

        describe("GET /v1/billing/clients/transactions") {
            it("[200] lists transactions of all clients newest first with client names attached") {
                val alphaUid = registerClient("Alpha")
                val betaUid = registerClient("Beta")
                val alpha = saveBillingAccount(alphaUid, "0")
                val beta = saveBillingAccount(betaUid, "0")
                val oldest = saveHistory(alpha, BalanceSourceType.PAY_AS_YOU_GO, "50", daysAgo = 3)
                val middle = saveHistory(beta, BalanceSourceType.USAGE, "-2", daysAgo = 2, sourceRef = "1234567890", actorUserUid = actorUserUid)
                val newest = saveHistory(alpha, BalanceSourceType.USAGE, "-1", daysAgo = 1)
                saveHistory(saveBillingAccount(UUID.randomUUID(), "0"), BalanceSourceType.USAGE, "-9")

                val response = getTransactions()

                response.totalCount shouldBe 3L
                response.items.map { it.id } shouldContainExactly listOf(newest.id, middle.id, oldest.id)
                val middleItem = response.items[1]
                middleItem.accountUid shouldBe betaUid
                middleItem.accountName shouldBe "Beta"
                middleItem.sourceRef shouldBe "1234567890"
                middleItem.actorUserName shouldBe "Ann Admin"
                coVerify(exactly = 1) { usersApiClientMock.getUsersByUids(any()) }
            }

            it("[200] filters by transaction type") {
                val alpha = saveBillingAccount(registerClient("Alpha"), "0")
                val usage = saveHistory(alpha, BalanceSourceType.USAGE, "-2")
                val refund = saveHistory(alpha, BalanceSourceType.USAGE_REFUND, "2")
                val chargebee = saveHistory(alpha, BalanceSourceType.CHARGEBEE, "100")
                val manual = saveHistory(alpha, BalanceSourceType.MANUAL, "-5")

                getTransactions("?transactionType=SPENDING").items.map { it.id } shouldContainExactlyInAnyOrder listOf(usage.id, refund.id)
                getTransactions("?transactionType=TOP_UP").items.map { it.id } shouldContainExactlyInAnyOrder listOf(chargebee.id, manual.id)
            }

            it("[200] filters by client account") {
                val alphaUid = registerClient("Alpha")
                val alpha = saveBillingAccount(alphaUid, "0")
                val beta = saveBillingAccount(registerClient("Beta"), "0")
                val alphaRow = saveHistory(alpha, BalanceSourceType.USAGE, "-1")
                saveHistory(beta, BalanceSourceType.USAGE, "-1")

                getTransactions("?accountUid=$alphaUid").items.map { it.id } shouldContainExactly listOf(alphaRow.id)
            }

            it("[200] paginates") {
                val alpha = saveBillingAccount(registerClient("Alpha"), "0")
                repeat(5) { saveHistory(alpha, BalanceSourceType.USAGE, "-1") }

                val response = getTransactions("?page=1&size=2")

                response.totalCount shouldBe 5L
                response.items.size shouldBe 2
                response.page shouldBe 1
                response.pageSize shouldBe 2
            }

            it("[200] breaks createdAt ties by id so explicitly sorted pages don't overlap") {
                val alpha = saveBillingAccount(registerClient("Alpha"), "0")
                val first = saveHistory(alpha, BalanceSourceType.USAGE, "-1")
                val second = saveHistory(alpha, BalanceSourceType.USAGE, "-1")
                connectionOperations.executeWrite { status ->
                    status.connection.prepareStatement(
                        "UPDATE billing_balance_history SET created_at = ? WHERE id IN (?, ?)"
                    ).use { stmt ->
                        stmt.setObject(1, OffsetDateTime.now().minusHours(1))
                        stmt.setLong(2, first.id!!)
                        stmt.setLong(3, second.id!!)
                        stmt.executeUpdate()
                    }
                }

                val pageZero = getTransactions("?page=0&size=1&sort=createdAt,desc")
                val pageOne = getTransactions("?page=1&size=1&sort=createdAt,desc")

                (pageZero.items + pageOne.items).map { it.id } shouldContainExactly listOf(second.id, first.id)
            }

            it("[200] returns an empty page when clients have no billing accounts") {
                registerClient("Alpha")

                val response = getTransactions()

                response.totalCount shouldBe 0L
                response.items.shouldBeEmpty()
            }

            it("[400] rejects sorting by an unknown property") {
                saveHistory(saveBillingAccount(registerClient("Alpha"), "0"), BalanceSourceType.USAGE, "-1")

                val ex = shouldThrow<HttpClientResponseException> { getTransactions("?sort=foo,desc") }

                ex.status shouldBe HttpStatus.BAD_REQUEST
            }

            it("[403] rejects an account that is not a client of the caller") {
                registerClient("Alpha")
                val foreignAccountUid = UUID.randomUUID()
                saveHistory(saveBillingAccount(foreignAccountUid, "0"), BalanceSourceType.USAGE, "-1")

                val ex = shouldThrow<HttpClientResponseException> { getTransactions("?accountUid=$foreignAccountUid") }

                ex.status shouldBe HttpStatus.FORBIDDEN
            }
        }
    }
}
