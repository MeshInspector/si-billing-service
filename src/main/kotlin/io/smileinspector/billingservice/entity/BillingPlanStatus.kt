package io.smileinspector.billingservice.entity

enum class BillingPlanStatus {
    ACTIVE,
    PAST_DUE,
    INACTIVE,
    CANCELLED,
    EXPIRED;

    companion object {
        private val CHARGEBEE_STATUS_MAP: Map<String, BillingPlanStatus> = mapOf(
            "active" to ACTIVE,
            "in_trial" to ACTIVE,
            "non_renewing" to CANCELLED,
            "cancelled" to CANCELLED,
            "paused" to INACTIVE,
            "future" to INACTIVE,
            "transferred" to INACTIVE,
        )

        fun fromChargebeeStatus(value: String): BillingPlanStatus =
            CHARGEBEE_STATUS_MAP[value] ?: INACTIVE
    }
}
