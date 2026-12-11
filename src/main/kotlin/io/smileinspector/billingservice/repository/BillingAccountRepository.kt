package io.smileinspector.billingservice.repository

import io.micronaut.data.annotation.Query
import io.micronaut.data.jdbc.annotation.JdbcRepository
import io.micronaut.data.model.query.builder.sql.Dialect
import io.micronaut.data.repository.kotlin.CoroutinePageableCrudRepository
import io.smileinspector.billingservice.dto.ClientSpendAggregate
import io.smileinspector.billingservice.entity.BillingAccount
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

@JdbcRepository(dialect = Dialect.POSTGRES)
interface BillingAccountRepository : CoroutinePageableCrudRepository<BillingAccount, Long> {
    @Query("SELECT 1")
    suspend fun ping(): Int

    suspend fun findByChargebeeCustomerId(chargebeeCustomerId: String): BillingAccount?
    suspend fun findByAccountUid(accountUid: UUID): BillingAccount?
    suspend fun findByAccountUidIn(accountUids: Collection<UUID>): List<BillingAccount>

    @Query(
        """
        SELECT ba.account_uid AS account_uid,
               ba.current_balance AS current_balance,
               COALESCE(-SUM(h.amount_delta) FILTER (WHERE h.source_type IN (:spendingSourceTypes)), 0) AS spent,
               COALESCE(SUM(h.amount_delta) FILTER (WHERE h.source_type NOT IN (:spendingSourceTypes)), 0) AS topped_up,
               MAX(h.created_at) AS last_activity_at
        FROM billing_account ba
        LEFT JOIN billing_balance_history h
               ON h.billing_account_id = ba.id
              AND (CAST(:from AS timestamptz) IS NULL OR h.created_at >= CAST(:from AS timestamptz))
        WHERE ba.account_uid IN (:accountUids)
        GROUP BY ba.id, ba.account_uid, ba.current_balance
        """
    )
    suspend fun aggregateClientSpend(
        accountUids: Collection<UUID>,
        spendingSourceTypes: Collection<String>,
        from: OffsetDateTime?,
    ): List<ClientSpendAggregate>

    @Query("SELECT * FROM billing_account WHERE id = :id FOR UPDATE")
    suspend fun findByIdForUpdate(id: Long): BillingAccount?

    @Query(
        """
        INSERT INTO billing_account (
            account_uid, current_balance, access_status, current_plan_code, current_plan_status
        )
        VALUES (:accountUid, :initialBalance, :accessStatus, :planCode, :planStatus)
        ON CONFLICT (account_uid) DO NOTHING
        """
    )
    suspend fun insertIfAbsent(
        accountUid: UUID,
        initialBalance: BigDecimal,
        accessStatus: String,
        planCode: String,
        planStatus: String,
    ): Int
}
