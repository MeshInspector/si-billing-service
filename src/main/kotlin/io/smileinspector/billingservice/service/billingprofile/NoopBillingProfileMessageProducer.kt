package io.smileinspector.billingservice.service.billingprofile

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micronaut.context.annotation.Requires
import jakarta.inject.Singleton
import java.util.UUID

private val logger = KotlinLogging.logger {}

@Singleton
@Requires(property = "aws.sqs.billing-profile-updates-queue-url", value = "")
class NoopBillingProfileMessageProducer : BillingProfileMessageProducer {

    override suspend fun publishBillingProfileSnapshot(accountUid: UUID) {
        logger.info { "Billing profile producer disabled, snapshot publish skipped for accountUid=$accountUid" }
    }
}
