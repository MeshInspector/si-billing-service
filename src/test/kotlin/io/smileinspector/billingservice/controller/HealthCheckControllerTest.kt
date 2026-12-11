package io.smileinspector.billingservice.controller

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.micronaut.context.env.Environment
import io.micronaut.http.HttpStatus
import io.micronaut.http.client.HttpClient
import io.micronaut.http.client.annotation.Client
import io.micronaut.test.extensions.kotest5.annotation.MicronautTest
import io.smileinspector.billingservice.dto.HealthCheckResponse

@MicronautTest(transactional = false, environments = [Environment.TEST])
class HealthCheckControllerTest(@param:Client("/") val client: HttpClient) : StringSpec() {

    init {
        "returns OK to /status" {
            val response = client.toBlocking().exchange("/status", HealthCheckResponse::class.java)
            val body = response.body()

            response.status() shouldBe HttpStatus.OK
            body.status shouldBe "UP"
            body.message shouldBe "OK"
            body.application shouldBe "billing-service"
        }

        "returns UP to /v1/billing/health when the database answers" {
            val response = client.toBlocking().exchange("/v1/billing/health", HealthCheckResponse::class.java)

            response.status() shouldBe HttpStatus.OK
            response.body().status shouldBe "UP"
        }
    }
}
