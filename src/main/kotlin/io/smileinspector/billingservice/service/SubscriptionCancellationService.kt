package io.smileinspector.billingservice.service

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micronaut.transaction.annotation.Transactional
import io.smileinspector.billingservice.dto.BillingProfileResponse
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.LocalManagedPlans
import io.smileinspector.billingservice.exceptions.ObjectNotFoundException
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingSubscriptionRepository
import io.smileinspector.billingservice.service.billingprofile.BillingProfileMessageProducer
import jakarta.inject.Singleton
import java.time.OffsetDateTime
import java.util.UUID

private val logger = KotlinLogging.logger {}

@Singleton
open class SubscriptionCancellationService(
    private val billingAccountRepository: BillingAccountRepository,
    private val billingSubscriptionRepository: BillingSubscriptionRepository,
    private val chargebeeApiAdapter: ChargebeeApiAdapter,
    private val billingProfileService: BillingProfileService,
    private val billingProfileMessageProducer: BillingProfileMessageProducer,
) {

    @Transactional
    open suspend fun cancelSubscription(accountUid: UUID): BillingProfileResponse {
        val billingAccount = billingAccountRepository.findByAccountUid(accountUid)
            ?: throw ObjectNotFoundException("Billing account not found: accountUid=$accountUid")

        val activeSubscriptions = billingSubscriptionRepository.findAllByBillingAccountIdAndCancelledAtIsNull(billingAccount.id!!)
        activeSubscriptions.forEach { subscription ->
            chargebeeApiAdapter.cancelSubscriptionIdempotent(subscription.chargebeeSubscriptionId)
        }

        val cancelledAt = OffsetDateTime.now()
        activeSubscriptions.forEach { subscription ->
            billingSubscriptionRepository.update(
                subscription.copy(status = BillingPlanStatus.CANCELLED, cancelledAt = cancelledAt)
            )
        }

        val locked = billingAccountRepository.findByIdForUpdate(billingAccount.id!!)
            ?: throw ObjectNotFoundException("Billing account disappeared during lock: accountUid=$accountUid")
        billingAccountRepository.update(
            locked.copy(
                currentPlanCode = LocalManagedPlans.PAY_AS_YOU_GO,
                currentPlanStatus = BillingPlanStatus.ACTIVE,
                accessStatus = AccessStatus.ACTIVE,
            )
        )

        logger.info {
            "Subscription cancelled by account admin: accountUid=$accountUid, cancelledSubscriptions=${activeSubscriptions.size}"
        }

        billingProfileMessageProducer.publishBillingProfileSnapshot(accountUid)
        return billingProfileService.getProfile(accountUid)
    }
}
