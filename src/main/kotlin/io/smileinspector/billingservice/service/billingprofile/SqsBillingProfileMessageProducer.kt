package io.smileinspector.billingservice.service.billingprofile

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micronaut.context.annotation.Requires
import io.micronaut.context.annotation.Value
import io.micronaut.serde.ObjectMapper
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingProductCatalogRepository
import io.smileinspector.billingservice.repository.BillingSubscriptionRepository
import jakarta.inject.Singleton
import kotlinx.coroutines.future.await
import software.amazon.awssdk.services.sqs.SqsAsyncClient
import software.amazon.awssdk.services.sqs.model.SendMessageRequest
import java.time.OffsetDateTime
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

private val logger = KotlinLogging.logger {}

@Singleton
@Requires(property = "aws.sqs.billing-profile-updates-queue-url", notEquals = "")
class SqsBillingProfileMessageProducer(
    private val sqsAsyncClient: SqsAsyncClient,
    private val billingAccountRepository: BillingAccountRepository,
    private val billingSubscriptionRepository: BillingSubscriptionRepository,
    private val billingProductCatalogRepository: BillingProductCatalogRepository,
    private val accountBillingSnapshotMapper: AccountBillingSnapshotMapper,
    private val objectMapper: ObjectMapper,
    @Value("\${aws.sqs.billing-profile-updates-queue-url}") private val queueUrl: String,
) : BillingProfileMessageProducer {

    override suspend fun publishBillingProfileSnapshot(accountUid: UUID) {
        try {
            val billingAccount = billingAccountRepository.findByAccountUid(accountUid)
            if (billingAccount == null) {
                logger.warn { "Billing profile publish skipped, billing account not found for accountUid=$accountUid" }
                return
            }
            val billingAccountId = billingAccount.id ?: throw IllegalStateException("BillingAccount.id is null for accountUid=$accountUid")

            // Theoretically, there can be multiple subscriptions; we take the last one as the most important one
            val billingSubscription = billingSubscriptionRepository
                .findFirstByBillingAccountIdAndCancelledAtIsNullOrderByCurrentTermEndDesc(billingAccountId)

            val billingProductCatalog = billingAccount.currentPlanCode?.let { billingProductCatalogRepository.findByCode(it) }

            val message = accountBillingSnapshotMapper.toMessage(
                billingAccount = billingAccount,
                billingSubscription = billingSubscription,
                billingProductCatalog = billingProductCatalog,
                now = OffsetDateTime.now(),
            )
            val body = objectMapper.writeValueAsString(message)

            val request = SendMessageRequest.builder()
                .queueUrl(queueUrl)
                .messageBody(body)
                .build()

            sqsAsyncClient.sendMessage(request).await()
            logger.info { "Billing profile snapshot published $request" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error(e) { "Billing profile snapshot publish failed for accountUid=$accountUid" }
        }
    }
}
