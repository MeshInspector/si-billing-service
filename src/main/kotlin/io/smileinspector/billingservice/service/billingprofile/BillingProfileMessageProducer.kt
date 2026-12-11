package io.smileinspector.billingservice.service.billingprofile

import java.util.UUID

interface BillingProfileMessageProducer {
    suspend fun publishBillingProfileSnapshot(accountUid: UUID)
}
