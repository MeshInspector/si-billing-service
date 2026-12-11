package io.smileinspector.billingservice.client

import io.micronaut.context.annotation.Value
import io.micronaut.http.MutableHttpRequest
import io.micronaut.http.annotation.ClientFilter
import io.micronaut.http.annotation.RequestFilter
import java.nio.charset.StandardCharsets
import java.util.Base64

@ClientFilter(serviceId = ["chargebee-api"])
class ChargebeeAuthFilter(
    @Value("\${chargebee.api-key}") private val apiKey: String
) {
    private val basicAuth: String by lazy {
        val encoded = Base64.getEncoder()
            .encodeToString("$apiKey:".toByteArray(StandardCharsets.UTF_8))
        "Basic $encoded"
    }

    @RequestFilter
    fun addAuth(request: MutableHttpRequest<*>) {
        request.header("Authorization", basicAuth)
    }
}
