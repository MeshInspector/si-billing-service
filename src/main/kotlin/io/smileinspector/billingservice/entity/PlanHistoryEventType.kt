package io.smileinspector.billingservice.entity

enum class PlanHistoryEventType {
    ACTIVATED,
    RENEWED,
    CHANGED,
    CANCELLED,
    PAYMENT_FAILED,
    MANUAL_OVERRIDE
}
