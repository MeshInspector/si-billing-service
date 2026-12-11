package io.smileinspector.billingservice.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.smileinspector.billingservice.client.ChargebeeApiClient
import io.smileinspector.billingservice.client.dto.ChargebeeErrorResponse
import io.smileinspector.billingservice.client.dto.ChargebeeHostedPageResponse
import io.smileinspector.billingservice.client.dto.ChargebeePortalSessionResponse
import io.smileinspector.billingservice.client.dto.HostedPageDto
import io.smileinspector.billingservice.client.dto.PortalSessionDto
import io.smileinspector.billingservice.exceptions.ChargebeeApiException
import java.util.Optional

class ChargebeeApiAdapterTest : StringSpec({

    fun httpEx(status: HttpStatus, errorCode: String? = null, rawBody: String? = null): HttpClientResponseException {
        val response = mockk<HttpResponse<Any>>(relaxed = true)
        coEvery { response.getBody(String::class.java) } returns Optional.ofNullable(rawBody)
        coEvery { response.getBody(ChargebeeErrorResponse::class.java) } returns
            Optional.ofNullable(errorCode?.let { ChargebeeErrorResponse(api_error_code = it) })
        coEvery { response.status } returns status
        coEvery { response.code() } returns status.code
        return HttpClientResponseException("boom", response)
    }

    "cancelSubscriptionIdempotent: success path passes through" {
        val chargebeeApiClient = mockk<ChargebeeApiClient>()
        coEvery {
            chargebeeApiClient.cancelSubscriptionForItems("sub_1", mapOf("end_of_term" to "false"))
        } returns HttpResponse.ok("")

        ChargebeeApiAdapter(chargebeeApiClient).cancelSubscriptionIdempotent("sub_1")

        coVerify(exactly = 1) {
            chargebeeApiClient.cancelSubscriptionForItems("sub_1", mapOf("end_of_term" to "false"))
        }
    }

    "cancelSubscriptionIdempotent: 400 with api_error_code=invalid_state_for_operation is swallowed" {
        val chargebeeApiClient = mockk<ChargebeeApiClient>()
        coEvery { chargebeeApiClient.cancelSubscriptionForItems(any(), any()) } throws
            httpEx(HttpStatus.BAD_REQUEST, errorCode = "invalid_state_for_operation")

        ChargebeeApiAdapter(chargebeeApiClient).cancelSubscriptionIdempotent("sub_1")
    }

    "cancelSubscriptionIdempotent: 400 with api_error_code=subscription_not_in_active_state is swallowed" {
        val chargebeeApiClient = mockk<ChargebeeApiClient>()
        coEvery { chargebeeApiClient.cancelSubscriptionForItems(any(), any()) } throws
            httpEx(HttpStatus.BAD_REQUEST, errorCode = "subscription_not_in_active_state")

        ChargebeeApiAdapter(chargebeeApiClient).cancelSubscriptionIdempotent("sub_1")
    }

    "cancelSubscriptionIdempotent: 404 is swallowed regardless of body" {
        val chargebeeApiClient = mockk<ChargebeeApiClient>()
        coEvery { chargebeeApiClient.cancelSubscriptionForItems(any(), any()) } throws
            httpEx(HttpStatus.NOT_FOUND, errorCode = "resource_not_found")

        ChargebeeApiAdapter(chargebeeApiClient).cancelSubscriptionIdempotent("sub_1")
    }

    "cancelSubscriptionIdempotent: 500 is wrapped and rethrown as ChargebeeApiException" {
        val chargebeeApiClient = mockk<ChargebeeApiClient>()
        coEvery { chargebeeApiClient.cancelSubscriptionForItems(any(), any()) } throws
            httpEx(HttpStatus.INTERNAL_SERVER_ERROR, errorCode = "internal_error", rawBody = """{"api_error_code":"internal_error"}""")

        shouldThrow<ChargebeeApiException> {
            ChargebeeApiAdapter(chargebeeApiClient).cancelSubscriptionIdempotent("sub_1")
        }
    }

    "cancelSubscriptionIdempotent: 400 with unrelated api_error_code is rethrown as ChargebeeApiException" {
        val chargebeeApiClient = mockk<ChargebeeApiClient>()
        coEvery { chargebeeApiClient.cancelSubscriptionForItems(any(), any()) } throws
            httpEx(HttpStatus.BAD_REQUEST, errorCode = "param_wrong_value", rawBody = """{"api_error_code":"param_wrong_value"}""")

        shouldThrow<ChargebeeApiException> {
            ChargebeeApiAdapter(chargebeeApiClient).cancelSubscriptionIdempotent("sub_1")
        }
    }

    "voidInvoiceIdempotent: success path passes through" {
        val chargebeeApiClient = mockk<ChargebeeApiClient>()
        coEvery { chargebeeApiClient.voidInvoice("inv_1", emptyMap()) } returns HttpResponse.ok("")

        ChargebeeApiAdapter(chargebeeApiClient).voidInvoiceIdempotent("inv_1")

        coVerify(exactly = 1) { chargebeeApiClient.voidInvoice("inv_1", emptyMap()) }
    }

    "voidInvoiceIdempotent: 400 with api_error_code=invalid_state_for_operation is swallowed" {
        val chargebeeApiClient = mockk<ChargebeeApiClient>()
        coEvery { chargebeeApiClient.voidInvoice(any(), any()) } throws
            httpEx(HttpStatus.BAD_REQUEST, errorCode = "invalid_state_for_operation")

        ChargebeeApiAdapter(chargebeeApiClient).voidInvoiceIdempotent("inv_1")
    }

    "voidInvoiceIdempotent: 404 is swallowed regardless of body" {
        val chargebeeApiClient = mockk<ChargebeeApiClient>()
        coEvery { chargebeeApiClient.voidInvoice(any(), any()) } throws
            httpEx(HttpStatus.NOT_FOUND, errorCode = "resource_not_found")

        ChargebeeApiAdapter(chargebeeApiClient).voidInvoiceIdempotent("inv_1")
    }

    "voidInvoiceIdempotent: 500 is wrapped and rethrown as ChargebeeApiException" {
        val chargebeeApiClient = mockk<ChargebeeApiClient>()
        coEvery { chargebeeApiClient.voidInvoice(any(), any()) } throws
            httpEx(HttpStatus.INTERNAL_SERVER_ERROR, errorCode = "internal_error", rawBody = """{"api_error_code":"internal_error"}""")

        shouldThrow<ChargebeeApiException> {
            ChargebeeApiAdapter(chargebeeApiClient).voidInvoiceIdempotent("inv_1")
        }
    }

    "voidInvoiceIdempotent: 400 with unrelated api_error_code is rethrown as ChargebeeApiException" {
        val chargebeeApiClient = mockk<ChargebeeApiClient>()
        coEvery { chargebeeApiClient.voidInvoice(any(), any()) } throws
            httpEx(HttpStatus.BAD_REQUEST, errorCode = "param_wrong_value", rawBody = """{"api_error_code":"param_wrong_value"}""")

        shouldThrow<ChargebeeApiException> {
            ChargebeeApiAdapter(chargebeeApiClient).voidInvoiceIdempotent("inv_1")
        }
    }

    "createSubscriptionCheckoutUrl: returns hosted_page.url on success" {
        val chargebeeApiClient = mockk<ChargebeeApiClient>()
        val params = mapOf("subscription_items[item_price_id][0]" to "price_pro")
        coEvery { chargebeeApiClient.checkoutNewForItems(params) } returns HttpResponse.ok(
            ChargebeeHostedPageResponse(hosted_page = HostedPageDto(id = "hp_1", url = "https://cb.example/hp/1"))
        )

        val url = ChargebeeApiAdapter(chargebeeApiClient).createSubscriptionCheckoutUrl(params, "itemPriceId=price_pro")

        url shouldBe "https://cb.example/hp/1"
    }

    "createSubscriptionCheckoutUrl: null hosted_page throws IllegalStateException" {
        val chargebeeApiClient = mockk<ChargebeeApiClient>()
        coEvery { chargebeeApiClient.checkoutNewForItems(any()) } returns HttpResponse.ok(
            ChargebeeHostedPageResponse(hosted_page = null)
        )

        shouldThrow<IllegalStateException> {
            ChargebeeApiAdapter(chargebeeApiClient).createSubscriptionCheckoutUrl(emptyMap(), "itemPriceId=x")
        }
    }

    "createSubscriptionCheckoutUrl: 500 is wrapped as ChargebeeApiException" {
        val chargebeeApiClient = mockk<ChargebeeApiClient>()
        coEvery { chargebeeApiClient.checkoutNewForItems(any()) } throws
            httpEx(HttpStatus.INTERNAL_SERVER_ERROR, errorCode = "internal_error", rawBody = """{"api_error_code":"internal_error"}""")

        shouldThrow<ChargebeeApiException> {
            ChargebeeApiAdapter(chargebeeApiClient).createSubscriptionCheckoutUrl(emptyMap(), "itemPriceId=x")
        }
    }

    "createOneTimeCheckoutUrl: returns hosted_page.url on success" {
        val chargebeeApiClient = mockk<ChargebeeApiClient>()
        coEvery { chargebeeApiClient.checkoutOneTimeForItems(any()) } returns HttpResponse.ok(
            ChargebeeHostedPageResponse(hosted_page = HostedPageDto(id = "hp_2", url = "https://cb.example/hp/2"))
        )

        val url = ChargebeeApiAdapter(chargebeeApiClient).createOneTimeCheckoutUrl(emptyMap(), "itemPriceId=topup")

        url shouldBe "https://cb.example/hp/2"
    }

    "createOneTimeCheckoutUrl: null hosted_page throws IllegalStateException" {
        val chargebeeApiClient = mockk<ChargebeeApiClient>()
        coEvery { chargebeeApiClient.checkoutOneTimeForItems(any()) } returns HttpResponse.ok(
            ChargebeeHostedPageResponse(hosted_page = null)
        )

        shouldThrow<IllegalStateException> {
            ChargebeeApiAdapter(chargebeeApiClient).createOneTimeCheckoutUrl(emptyMap(), "itemPriceId=topup")
        }
    }

    "createPortalSessionUrl: returns portal_session.access_url on success" {
        val chargebeeApiClient = mockk<ChargebeeApiClient>()
        coEvery { chargebeeApiClient.createPortalSession(any()) } returns HttpResponse.ok(
            ChargebeePortalSessionResponse(portal_session = PortalSessionDto(id = "ps_1", access_url = "https://cb.example/p/1"))
        )

        val url = ChargebeeApiAdapter(chargebeeApiClient).createPortalSessionUrl(emptyMap(), "chargebeeCustomerId=cus_x")

        url shouldBe "https://cb.example/p/1"
    }

    "createPortalSessionUrl: null portal_session throws IllegalStateException" {
        val chargebeeApiClient = mockk<ChargebeeApiClient>()
        coEvery { chargebeeApiClient.createPortalSession(any()) } returns HttpResponse.ok(
            ChargebeePortalSessionResponse(portal_session = null)
        )

        shouldThrow<IllegalStateException> {
            ChargebeeApiAdapter(chargebeeApiClient).createPortalSessionUrl(emptyMap(), "chargebeeCustomerId=cus_x")
        }
    }
})
