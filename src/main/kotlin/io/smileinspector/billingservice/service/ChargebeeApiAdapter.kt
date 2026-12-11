package io.smileinspector.billingservice.service

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.smileinspector.billingservice.client.ChargebeeApiClient
import io.smileinspector.billingservice.client.dto.ChargebeeErrorResponse
import io.smileinspector.billingservice.exceptions.ChargebeeApiException
import jakarta.inject.Singleton

private val logger = KotlinLogging.logger {}

@Singleton
open class ChargebeeApiAdapter(
    private val chargebeeApiClient: ChargebeeApiClient,
) {

    open suspend fun cancelSubscriptionIdempotent(subscriptionId: String) {
        callChargebeeSafe("cancel subscription", "subscriptionId=$subscriptionId") {
            try {
                chargebeeApiClient.cancelSubscriptionForItems(subscriptionId, mapOf("end_of_term" to "false"))
            } catch (ex: HttpClientResponseException) {
                val errorCode = ex.response.getBody(ChargebeeErrorResponse::class.java).orElse(null)?.api_error_code
                if (ex.status.code == 404 || errorCode in ALREADY_CANCELLED_ERROR_CODES) {
                    logger.warn {
                        "Chargebee cancel treated as success (already cancelled or missing): " +
                            "subscriptionId=$subscriptionId, status=${ex.status.code}, errorCode=$errorCode"
                    }
                    return@callChargebeeSafe
                }
                throw ex
            }
        }
    }

    open suspend fun voidInvoiceIdempotent(invoiceId: String) {
        callChargebeeSafe("void invoice", "invoiceId=$invoiceId") {
            try {
                chargebeeApiClient.voidInvoice(invoiceId, emptyMap())
            } catch (ex: HttpClientResponseException) {
                val errorCode = ex.response.getBody(ChargebeeErrorResponse::class.java).orElse(null)?.api_error_code
                if (ex.status.code == 404 || errorCode in ALREADY_VOIDED_ERROR_CODES) {
                    logger.warn {
                        "Chargebee void treated as success (already voided or missing): " +
                            "invoiceId=$invoiceId, status=${ex.status.code}, errorCode=$errorCode"
                    }
                    return@callChargebeeSafe
                }
                throw ex
            }
        }
    }

    open suspend fun createSubscriptionCheckoutUrl(params: Map<String, String>, context: String): String {
        val response = callChargebeeSafe("subscription checkout", context) {
            chargebeeApiClient.checkoutNewForItems(params)
        }
        return response.body()?.hosted_page?.url
            ?: throw IllegalStateException(
                "Chargebee did not return hosted page for subscription checkout ($context, status=${response.status})"
            )
    }

    open suspend fun createOneTimeCheckoutUrl(params: Map<String, String>, context: String): String {
        val response = callChargebeeSafe("topup checkout", context) {
            chargebeeApiClient.checkoutOneTimeForItems(params)
        }
        return response.body()?.hosted_page?.url
            ?: throw IllegalStateException(
                "Chargebee did not return hosted page for topup checkout ($context, status=${response.status})"
            )
    }

    open suspend fun createPortalSessionUrl(params: Map<String, String>, context: String): String {
        val response = callChargebeeSafe("portal_sessions", context) {
            chargebeeApiClient.createPortalSession(params)
        }
        return response.body()?.portal_session?.access_url
            ?: throw IllegalStateException(
                "Chargebee did not return portal_session ($context, status=${response.status})"
            )
    }

    private suspend fun <T> callChargebeeSafe(
        operation: String,
        context: String,
        block: suspend () -> T,
    ): T = try {
        block()
    } catch (ex: HttpClientResponseException) {
        val body = ex.response.getBody(String::class.java).orElse(null)
        logger.error(ex) {
            "Chargebee $operation failed: status=${ex.status}, $context, body=$body"
        }
        throw ChargebeeApiException(
            message = body ?: ex.message ?: "Chargebee $operation failed",
            upstreamStatus = ex.status.code,
            responseBody = body,
            cause = ex,
        )
    }

    companion object {
        private val ALREADY_CANCELLED_ERROR_CODES = setOf(
            "invalid_state_for_operation",
            "subscription_not_in_active_state",
        )
        private val ALREADY_VOIDED_ERROR_CODES = setOf(
            "invalid_state_for_operation",
        )
    }
}
