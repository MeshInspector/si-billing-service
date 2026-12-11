package io.smileinspector.billingservice.service

import io.micronaut.context.annotation.Value
import jakarta.inject.Singleton

@Singleton
open class ChargebeeCheckoutService(
    private val chargebeeApiAdapter: ChargebeeApiAdapter,
    @Value("\${chargebee.checkout.redirect-url}") private val redirectUrl: String,
    @Value("\${chargebee.checkout.cancel-url}") private val cancelUrl: String
) {

    open suspend fun createSubscriptionCheckout(
        accountUid: String,
        email: String,
        itemPriceId: String
    ): String {
        val params = mapOf(
            "subscription_items[item_price_id][0]" to itemPriceId,
            "subscription_items[quantity][0]" to "1",
            "customer[id]" to accountUid,
            "customer[email]" to email,
            "redirect_url" to redirectUrl,
            "cancel_url" to cancelUrl,
            "pass_thru_content" to """{"accountUid":"$accountUid"}"""
        )
        return chargebeeApiAdapter.createSubscriptionCheckoutUrl(params, "itemPriceId=$itemPriceId")
    }

    open suspend fun createTopUpCheckout(
        accountUid: String,
        email: String,
        itemPriceId: String,
        currencyCode: String
    ): String {
        val params = mapOf(
            "item_prices[item_price_id][0]" to itemPriceId,
            "item_prices[quantity][0]" to "1",
            "currency_code" to currencyCode,
            "customer[id]" to accountUid,
            "customer[email]" to email,
            "redirect_url" to redirectUrl,
            "cancel_url" to cancelUrl,
            "pass_thru_content" to """{"accountUid":"$accountUid","flow":"topup"}"""
        )
        return chargebeeApiAdapter.createOneTimeCheckoutUrl(params, "itemPriceId=$itemPriceId")
    }
}
