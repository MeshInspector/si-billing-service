package io.smileinspector.billingservice.client

import io.micronaut.http.HttpResponse
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Body
import io.micronaut.http.annotation.PathVariable
import io.micronaut.http.annotation.Post
import io.micronaut.http.annotation.Produces
import io.micronaut.http.client.annotation.Client
import io.smileinspector.billingservice.client.dto.ChargebeeHostedPageResponse
import io.smileinspector.billingservice.client.dto.ChargebeePortalSessionResponse

@Client(id = "chargebee-api", path = "/api/v2")
interface ChargebeeApiClient {

    @Post("/hosted_pages/checkout_new_for_items")
    @Produces(MediaType.APPLICATION_FORM_URLENCODED)
    suspend fun checkoutNewForItems(@Body params: Map<String, String>): HttpResponse<ChargebeeHostedPageResponse>

    @Post("/hosted_pages/checkout_one_time_for_items")
    @Produces(MediaType.APPLICATION_FORM_URLENCODED)
    suspend fun checkoutOneTimeForItems(@Body params: Map<String, String>): HttpResponse<ChargebeeHostedPageResponse>

    @Post("/portal_sessions")
    @Produces(MediaType.APPLICATION_FORM_URLENCODED)
    suspend fun createPortalSession(@Body params: Map<String, String>): HttpResponse<ChargebeePortalSessionResponse>

    @Post("/subscriptions/{subscriptionId}/cancel_for_items")
    @Produces(MediaType.APPLICATION_FORM_URLENCODED)
    suspend fun cancelSubscriptionForItems(
        @PathVariable subscriptionId: String,
        @Body params: Map<String, String>,
    ): HttpResponse<String>

    @Post("/invoices/{invoiceId}/void")
    @Produces(MediaType.APPLICATION_FORM_URLENCODED)
    suspend fun voidInvoice(
        @PathVariable invoiceId: String,
        @Body params: Map<String, String>,
    ): HttpResponse<String>
}
