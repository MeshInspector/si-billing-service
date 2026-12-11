package io.smileinspector.billingservice.dto

import io.smileinspector.billingservice.entity.PaymentStatus as EntityPaymentStatus

enum class PaymentStatus {
    SUCCEEDED,
    FAILED,
    ;

    companion object {
        fun from(paymentStatus: EntityPaymentStatus): PaymentStatus =
            when (paymentStatus) {
                EntityPaymentStatus.SUCCEEDED -> SUCCEEDED
                EntityPaymentStatus.FAILED -> FAILED
            }
    }
}
