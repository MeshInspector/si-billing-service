package io.smileinspector.billingservice.dto.chargebee

import io.micronaut.serde.annotation.Serdeable

@Serdeable
data class ChargebeeEventDto(
    val id: String,
    val event_type: String,
    val api_version: String? = null,
    val content: ChargebeeContentDto? = null
)

@Serdeable
data class ChargebeeContentDto(
    val subscription: ChargebeeSubscriptionDto? = null,
    val customer: ChargebeeCustomerDto? = null,
    val invoice: ChargebeeInvoiceDto? = null
)

@Serdeable
data class ChargebeeCustomerDto(
    val id: String? = null,
    val email: String? = null,
    val pass_thru_content: String? = null
)

@Serdeable
data class ChargebeeInvoiceDto(
    val id: String? = null,
    val subscription_id: String? = null,
    val customer_id: String? = null,
    val amount_paid: Long? = null,
    val currency_code: String? = null,
    val pass_thru_content: String? = null,
    val line_items: List<ChargebeeLineItemDto>? = null
)

@Serdeable
data class ChargebeeLineItemDto(
    val id: String? = null,
    val entity_id: String? = null,
    val entity_type: String? = null,
    val item_level_discount_amount: Long? = null,
    val amount: Long? = null
)

@Serdeable
data class ChargebeeSubscriptionDto(
    val id: String? = null,
    val status: String? = null,
    val current_term_start: Long? = null,
    val current_term_end: Long? = null,
    val cancelled_at: Long? = null,
    val resource_version: Long? = null,
    val pass_thru_content: String? = null,
    val subscription_items: List<ChargebeeSubscriptionItemDto>? = null
)

@Serdeable
data class ChargebeeSubscriptionItemDto(
    val item_price_id: String? = null,
    val item_type: String? = null
)
