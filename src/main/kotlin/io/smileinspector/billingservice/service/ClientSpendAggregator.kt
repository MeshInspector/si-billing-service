package io.smileinspector.billingservice.service

import io.micronaut.transaction.TransactionDefinition
import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.billingservice.dto.ClientSpendAggregate
import io.smileinspector.billingservice.dto.ClientSpendSummary
import io.smileinspector.billingservice.dto.ClientTransactionType
import io.smileinspector.billingservice.repository.BillingAccountRepository
import jakarta.inject.Singleton
import java.time.OffsetDateTime
import java.util.UUID

@Singleton
open class ClientSpendAggregator(
    private val billingAccountRepository: BillingAccountRepository,
) {

    @Transactional(readOnly = true, isolation = TransactionDefinition.Isolation.REPEATABLE_READ)
    open suspend fun aggregate(
        accountUids: Set<UUID>,
        last7DaysFrom: OffsetDateTime,
        last30DaysFrom: OffsetDateTime,
    ): ClientSpendSummary =
        ClientSpendSummary(
            allTime = aggregateFrom(accountUids, from = null),
            last7Days = aggregateFrom(accountUids, from = last7DaysFrom),
            last30Days = aggregateFrom(accountUids, from = last30DaysFrom),
        )

    private suspend fun aggregateFrom(
        accountUids: Set<UUID>,
        from: OffsetDateTime?,
    ): Map<UUID, ClientSpendAggregate> =
        billingAccountRepository.aggregateClientSpend(
            accountUids = accountUids,
            spendingSourceTypes = ClientTransactionType.SPENDING.sourceTypes.map { it.name },
            from = from,
        ).associateBy { it.accountUid }
}
