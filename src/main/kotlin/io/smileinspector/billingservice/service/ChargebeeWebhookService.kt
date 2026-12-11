package io.smileinspector.billingservice.service

import io.smileinspector.billingservice.dto.chargebee.ChargebeeEventDto
import io.smileinspector.billingservice.service.chargebee.ChargebeeEventHandler
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory

@Singleton
class ChargebeeWebhookService(handlers: List<ChargebeeEventHandler>) {
    private val log = LoggerFactory.getLogger(this::class.java)
    private val handlersByType: Map<String, ChargebeeEventHandler> = handlers.associateBy { it.eventType }

    suspend fun handle(event: ChargebeeEventDto) {
        log.info("Got Chargebee event: eventType={}", event.event_type)
        val handler = handlersByType[event.event_type]
        if (handler == null) {
            log.info("Ignoring Chargebee event (no handler registered): id={}, type={}", event.id, event.event_type)
            return
        }
        log.info("Handling Chargebee event: event={}", event)
        handler.handleEvent(event)
    }
}
