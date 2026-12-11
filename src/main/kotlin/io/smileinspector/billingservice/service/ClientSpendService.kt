package io.smileinspector.billingservice.service

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micronaut.data.model.Pageable
import io.micronaut.data.model.Sort
import io.smileinspector.billingservice.client.dto.UserUidsResponse
import io.smileinspector.billingservice.dto.ClientSpendItem
import io.smileinspector.billingservice.dto.ClientSpendSummary
import io.smileinspector.billingservice.dto.ClientSpendSummaryResponse
import io.smileinspector.billingservice.dto.ClientTransactionItem
import io.smileinspector.billingservice.dto.ClientTransactionListResponse
import io.smileinspector.billingservice.dto.ClientTransactionType
import io.smileinspector.billingservice.entity.BalanceSourceType
import io.smileinspector.billingservice.entity.BillingBalanceHistory
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingBalanceHistoryRepository
import jakarta.inject.Singleton
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

private val logger = KotlinLogging.logger {}

private val DEFAULT_TRANSACTION_SORT = Sort.of(Sort.Order.desc("createdAt"), Sort.Order.desc("id"))

@Singleton
open class ClientSpendService(
    private val subAccountService: SubAccountService,
    private val clientSpendAggregator: ClientSpendAggregator,
    private val billingAccountRepository: BillingAccountRepository,
    private val billingBalanceHistoryRepository: BillingBalanceHistoryRepository,
    private val actorUserService: ActorUserService,
) {

    open suspend fun getSummary(): ClientSpendSummaryResponse {
        val subAccounts = subAccountService.findCurrentSubAccounts()
        val now = OffsetDateTime.now()
        val last30DaysFrom = now.minusDays(30)
        val clientSpendSummary = if (subAccounts.isEmpty()) {
            ClientSpendSummary(emptyMap(), emptyMap(), emptyMap())
        } else {
            clientSpendAggregator.aggregate(subAccounts.map { it.uid }.toSet(), now.minusDays(7), last30DaysFrom)
        }

        val clients = subAccounts
            .map { subAccount ->
                val accountUid = subAccount.uid
                val allTimeAggregate = clientSpendSummary.allTime[accountUid]
                ClientSpendItem(
                    accountUid = accountUid,
                    accountName = subAccount.accountName,
                    currentBalance = allTimeAggregate?.currentBalance ?: BigDecimal.ZERO,
                    totalSpent = allTimeAggregate?.spent ?: BigDecimal.ZERO,
                    totalToppedUp = allTimeAggregate?.toppedUp ?: BigDecimal.ZERO,
                    spentLast7Days = clientSpendSummary.last7Days[accountUid]?.spent ?: BigDecimal.ZERO,
                    spentLast30Days = clientSpendSummary.last30Days[accountUid]?.spent ?: BigDecimal.ZERO,
                    lastActivityAt = allTimeAggregate?.lastActivityAt,
                )
            }
            .sortedBy { it.accountName.lowercase() }

        return ClientSpendSummaryResponse(
            clientsCount = clients.size,
            activeClientsCount = clients.count { it.lastActivityAt?.isAfter(last30DaysFrom) == true },
            totalSpent = clients.sumOf { it.totalSpent },
            totalToppedUp = clients.sumOf { it.totalToppedUp },
            totalBalance = clients.sumOf { it.currentBalance },
            spentLast7Days = clients.sumOf { it.spentLast7Days },
            spentLast30Days = clients.sumOf { it.spentLast30Days },
            clients = clients,
        )
    }

    open suspend fun listTransactions(
        accountUid: UUID?,
        transactionType: ClientTransactionType?,
        pageable: Pageable,
    ): ClientTransactionListResponse {
        val accountNamesByUid = subAccountService.findCurrentSubAccounts().associate { it.uid to it.accountName }
        if (accountUid != null && accountUid !in accountNamesByUid) {
            logger.warn { "User attempted to read client transactions of foreign account $accountUid" }
            throw IllegalAccessException("Account $accountUid is not a client of the current account")
        }

        val targetAccountUids = accountUid?.let { setOf(it) } ?: accountNamesByUid.keys
        if (targetAccountUids.isEmpty()) return ClientTransactionListResponse.empty(pageable)

        val accountUidsByBillingAccountId = billingAccountRepository.findByAccountUidIn(targetAccountUids)
            .associate { it.id!! to it.accountUid }
        if (accountUidsByBillingAccountId.isEmpty()) return ClientTransactionListResponse.empty(pageable)

        val sourceTypes: Set<BalanceSourceType> = transactionType?.sourceTypes ?: BalanceSourceType.entries.toSet()
        val rows = billingBalanceHistoryRepository.findByBillingAccountIdInAndSourceTypeIn(
            billingAccountIds = accountUidsByBillingAccountId.keys,
            sourceTypes = sourceTypes,
            pageable = pageable.withDefaultSort(),
        )
        val usersByUid = actorUserService.findActorUsers(rows.content)

        return ClientTransactionListResponse.from(
            rows.map { billingBalanceHistory ->
                val accountUid = accountUidsByBillingAccountId.getValue(billingBalanceHistory.billingAccountId)
                billingBalanceHistory.toClientTransactionItem(accountUid, accountNamesByUid.getValue(accountUid), usersByUid)
            }
        )
    }

    private fun Pageable.withDefaultSort(): Pageable =
        when {
            !isSorted -> Pageable.from(number, size, DEFAULT_TRANSACTION_SORT)
            sort.orderBy.any { it.property == "id" } -> this
            else -> Pageable.from(number, size, sort.order(Sort.Order.desc("id")))
        }

    private fun BillingBalanceHistory.toClientTransactionItem(
        accountUid: UUID,
        accountName: String,
        usersByUid: Map<UUID, UserUidsResponse.User>,
    ): ClientTransactionItem =
        ClientTransactionItem(
            id = id!!,
            accountUid = accountUid,
            accountName = accountName,
            operationType = operationType,
            sourceType = sourceType,
            amountDelta = amountDelta,
            balanceBefore = balanceBefore,
            balanceAfter = balanceAfter,
            sourceRef = sourceRef,
            actorUserUid = actorUserUid,
            actorUserName = actorUserUid?.let { usersByUid[it]?.displayName() },
            reason = reason,
            createdAt = createdAt!!,
        )
}
