package io.smileinspector.billingservice.service.chargebee

import io.kotest.core.spec.style.StringSpec
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.smileinspector.billingservice.dto.chargebee.ChargebeeEventDto
import io.smileinspector.billingservice.service.ChargebeeWebhookService

class ChargebeeWebhookServiceTest : StringSpec({

    "dispatches event to matching handler" {
        val matching = mockk<ChargebeeEventHandler> {
            every { eventType } returns "subscription_created"
            coEvery { handleEvent(any()) } just Runs
        }
        val other = mockk<ChargebeeEventHandler> {
            every { eventType } returns "payment_failed"
            coEvery { handleEvent(any()) } just Runs
        }
        val service = ChargebeeWebhookService(listOf(matching, other))

        val event = ChargebeeEventDto(id = "evt_1", event_type = "subscription_created")
        service.handle(event)

        coVerify(exactly = 1) { matching.handleEvent(event) }
        coVerify(exactly = 0) { other.handleEvent(any()) }
    }

    "ignores unknown event type" {
        val handler = mockk<ChargebeeEventHandler> {
            every { eventType } returns "subscription_created"
            coEvery { handleEvent(any()) } just Runs
        }
        val service = ChargebeeWebhookService(listOf(handler))

        val event = ChargebeeEventDto(id = "evt_2", event_type = "something_unknown")
        service.handle(event)

        coVerify(exactly = 0) { handler.handleEvent(any()) }
    }
})
