package io.smileinspector.billingservice.service

import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.billingservice.dto.BillingProfileResponse
import io.smileinspector.billingservice.dto.PaymentStatus
import io.smileinspector.billingservice.dto.RefreshSnapshotResponse
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.canPerformBillableOperations
import io.smileinspector.billingservice.exceptions.ObjectNotFoundException
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.service.billingprofile.BillingProfileMessageProducer
import io.smileinspector.billingservice.service.chargebee.BillingAccountResolver
import jakarta.inject.Singleton
import java.util.UUID

@Singleton
open class BillingProfileService(
    private val billingAccountRepository: BillingAccountRepository,
    private val billingAccountResolver: BillingAccountResolver,
    private val billingProfileMessageProducer: BillingProfileMessageProducer,
) {

    @Transactional(readOnly = true)
    open suspend fun getProfile(accountUid: UUID): BillingProfileResponse {
        val billingAccount = billingAccountRepository.findByAccountUid(accountUid)
            ?: throw ObjectNotFoundException("Billing account not found: accountUid=$accountUid")
        return billingAccount.toProfileResponse()
    }

    @Transactional
    open suspend fun createProfile(accountUid: UUID, initialGrant: Boolean = true): BillingProfileResponse {
        val (billingAccount, _) = billingAccountResolver.findOrCreateWithDefaultPlan(accountUid, initialGrant)
        billingProfileMessageProducer.publishBillingProfileSnapshot(accountUid)
        return billingAccount.toProfileResponse()
    }

    open suspend fun refreshSnapshots(accountUids: List<UUID>): RefreshSnapshotResponse {
        val distinctAccountUids = accountUids.distinct()
        val notFound = mutableListOf<UUID>()
        var published = 0
        for (accountUid in distinctAccountUids) {
            if (billingAccountRepository.findByAccountUid(accountUid) == null) {
                notFound += accountUid
            } else {
                billingProfileMessageProducer.publishBillingProfileSnapshot(accountUid)
                published++
            }
        }
        return RefreshSnapshotResponse(
            requested = distinctAccountUids.size,
            published = published,
            notFound = notFound,
        )
    }

    private fun BillingAccount.toProfileResponse(): BillingProfileResponse =
        BillingProfileResponse(
            accountUid = accountUid,
            chargebeeCustomerId = chargebeeCustomerId,
            currentPlanCode = currentPlanCode,
            currentPlanStatus = currentPlanStatus,
            accessStatus = accessStatus,
            lastPaymentStatus = lastPaymentStatus?.let { PaymentStatus.from(it) },
            currentBalance = currentBalance,
            canPerformBillableOperations = canPerformBillableOperations,
        )
}
