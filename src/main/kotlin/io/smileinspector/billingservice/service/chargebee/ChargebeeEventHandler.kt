package io.smileinspector.billingservice.service.chargebee

import io.smileinspector.billingservice.dto.chargebee.ChargebeeEventDto

abstract class ChargebeeEventHandler {
    abstract val eventType: String
    abstract suspend fun handleEvent(event: ChargebeeEventDto)
}
