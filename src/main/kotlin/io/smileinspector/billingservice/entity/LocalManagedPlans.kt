package io.smileinspector.billingservice.entity

object LocalManagedPlans {
    const val PAY_AS_YOU_GO = "pay_as_you_go"
    const val TRIAL = "trial"
    const val BETA = "beta"
    const val ENTERPRISE = "enterprise"

    // Usage not metered against the balance — only ENTERPRISE is truly unlimited.
    val UNLIMITED_PLAN_CODES: Set<String> = setOf(ENTERPRISE)

    // Internally-managed plans not backed by Chargebee — live only in our system.
    val LOCAL_PLAN_CODES: Set<String> = setOf(PAY_AS_YOU_GO, TRIAL, BETA, ENTERPRISE)
}
