package io.smileinspector.billingservice.service.billingprofile

import io.smileinspector.billingservice.dto.AccountBillingSnapshotMessage
import io.smileinspector.billingservice.dto.PaymentStatus
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingProductCatalog
import io.smileinspector.billingservice.entity.BillingSubscription
import io.smileinspector.billingservice.entity.canPerformBillableOperations
import jakarta.inject.Singleton
import java.time.OffsetDateTime

@Singleton
class AccountBillingSnapshotMapper {

    fun toMessage(
        billingAccount: BillingAccount,
        billingSubscription: BillingSubscription?,
        billingProductCatalog: BillingProductCatalog?,
        now: OffsetDateTime,
    ): AccountBillingSnapshotMessage = AccountBillingSnapshotMessage(
        accountUid = billingAccount.accountUid,
        planCode = billingAccount.currentPlanCode,
        planName = billingProductCatalog?.name,
        planExpiryDate = billingSubscription?.currentTermEnd,
        billingPlanStatus = billingAccount.currentPlanStatus,
        accessStatus = billingAccount.accessStatus,
        lastPaymentStatus = billingAccount.lastPaymentStatus?.let { PaymentStatus.from(it) },
        balanceSnapshot = billingAccount.currentBalance,
        canPerformBillableOperations = billingAccount.canPerformBillableOperations,
        updatedAt = now,
    )
}
