package io.smileinspector.billingservice.controller.internal

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Produces
import io.micronaut.security.annotation.Secured
import io.micronaut.security.rules.SecurityRule
import io.smileinspector.billingservice.dto.HealthCheckResponse
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.swagger.v3.oas.annotations.Hidden
import kotlinx.coroutines.CancellationException

const val HEALTH_CHECK_PATH = "/v1/billing/health"

private val logger = KotlinLogging.logger {}

@Controller
@Secured(SecurityRule.IS_ANONYMOUS)
@Hidden
open class HealthCheckController(private val billingAccountRepository: BillingAccountRepository) {

    @Get("/status")
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun status(): HttpResponse<HealthCheckResponse> = HttpResponse.ok(HealthCheckResponse())

    @Get(HEALTH_CHECK_PATH)
    @Produces(MediaType.APPLICATION_JSON)
    open suspend fun health(): HttpResponse<HealthCheckResponse> =
        try {
            billingAccountRepository.ping()
            HttpResponse.ok(HealthCheckResponse())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.error(e) { "Database health check failed" }
            HttpResponse.status<HealthCheckResponse>(HttpStatus.SERVICE_UNAVAILABLE)
                .body(HealthCheckResponse(status = "DOWN", message = "Database is unavailable"))
        }
}
