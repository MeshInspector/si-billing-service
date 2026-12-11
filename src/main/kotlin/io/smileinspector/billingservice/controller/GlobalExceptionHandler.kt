package io.smileinspector.billingservice.controller

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micronaut.core.convert.exceptions.ConversionErrorException
import io.micronaut.data.exceptions.DataAccessException
import io.micronaut.http.HttpRequest
import io.micronaut.http.HttpResponse
import io.micronaut.http.HttpStatus
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Error
import io.micronaut.http.exceptions.HttpStatusException
import io.micronaut.http.server.exceptions.NotFoundException
import io.micronaut.security.authentication.AuthorizationException
import io.micronaut.web.router.exceptions.UnsatisfiedRouteException
import io.smileinspector.billingservice.dto.ErrorResponse
import io.smileinspector.billingservice.exceptions.ChargebeeApiException
import io.smileinspector.billingservice.exceptions.InsufficientBalanceException
import io.smileinspector.billingservice.exceptions.ObjectNotFoundException
import io.smileinspector.billingservice.exceptions.BillingPortalUnavailableException
import io.smileinspector.billingservice.exceptions.ReverseNotAllowedException
import io.smileinspector.billingservice.exceptions.UpstreamServiceException
import jakarta.validation.ConstraintViolationException

private val logger = KotlinLogging.logger {}

@Controller
open class GlobalExceptionHandler {

    @Error(exception = IllegalAccessException::class, global = true)
    fun handleIllegalAccess(
        request: HttpRequest<*>,
        exception: IllegalAccessException
    ): HttpResponse<ErrorResponse> {
        logger.error(exception) { "Illegal access: ${exception.message}" }
        return HttpResponse.status<ErrorResponse>(HttpStatus.FORBIDDEN).body(
            ErrorResponse(
                status = HttpStatus.FORBIDDEN.code,
                error = HttpStatus.FORBIDDEN.reason,
                message = exception.message ?: "You do not have permission to perform this action",
                path = request.path,
            )
        )
    }

    @Error(exception = IllegalArgumentException::class, global = true)
    fun handleIllegalArgumentException(
        request: HttpRequest<*>,
        exception: IllegalArgumentException
    ): HttpResponse<ErrorResponse> {
        logger.error(exception) { "Illegal argument: ${exception.message}" }
        return HttpResponse.badRequest(
            ErrorResponse(
                status = HttpStatus.BAD_REQUEST.code,
                error = HttpStatus.BAD_REQUEST.reason,
                message = exception.message ?: "Invalid request parameters",
                path = request.path,
            )
        )
    }

    @Error(exception = InsufficientBalanceException::class, global = true)
    fun handleInsufficientBalance(
        request: HttpRequest<*>,
        exception: InsufficientBalanceException
    ): HttpResponse<ErrorResponse> {
        logger.warn(exception) { "Insufficient balance: ${exception.message}" }
        return HttpResponse.status<ErrorResponse>(HttpStatus.PAYMENT_REQUIRED).body(
            ErrorResponse(
                status = HttpStatus.PAYMENT_REQUIRED.code,
                error = HttpStatus.PAYMENT_REQUIRED.reason,
                message = exception.message ?: "Insufficient balance",
                path = request.path,
            )
        )
    }

    @Error(exception = ReverseNotAllowedException::class, global = true)
    fun handleReverseNotAllowed(
        request: HttpRequest<*>,
        exception: ReverseNotAllowedException
    ): HttpResponse<ErrorResponse> {
        logger.warn(exception) { "Reversal not allowed: ${exception.message}" }
        return HttpResponse.badRequest(
            ErrorResponse(
                status = HttpStatus.BAD_REQUEST.code,
                error = HttpStatus.BAD_REQUEST.reason,
                message = exception.message ?: "Reversal not allowed",
                path = request.path,
            )
        )
    }

    @Error(exception = BillingPortalUnavailableException::class, global = true)
    fun handlePortalUnavailable(
        request: HttpRequest<*>,
        exception: BillingPortalUnavailableException
    ): HttpResponse<ErrorResponse> {
        logger.warn(exception) { "Portal unavailable: ${exception.message}" }
        return HttpResponse.status<ErrorResponse>(HttpStatus.CONFLICT).body(
            ErrorResponse(
                status = HttpStatus.CONFLICT.code,
                error = HttpStatus.CONFLICT.reason,
                message = exception.message ?: "Customer portal is not available for this account",
                path = request.path,
            )
        )
    }

    @Error(exception = ChargebeeApiException::class, global = true)
    fun handleChargebeeApiException(
        request: HttpRequest<*>,
        exception: ChargebeeApiException
    ): HttpResponse<ErrorResponse> {
        logger.error(exception) {
            "Chargebee API error: upstream status ${exception.upstreamStatus}, body=${exception.responseBody}"
        }
        return HttpResponse.status<ErrorResponse>(HttpStatus.BAD_GATEWAY).body(
            ErrorResponse(
                status = HttpStatus.BAD_GATEWAY.code,
                error = HttpStatus.BAD_GATEWAY.reason,
                message = "Payment provider error (upstream status ${exception.upstreamStatus})",
                path = request.path,
            )
        )
    }

    @Error(exception = UpstreamServiceException::class, global = true)
    fun handleUpstreamServiceException(
        request: HttpRequest<*>,
        exception: UpstreamServiceException
    ): HttpResponse<ErrorResponse> {
        logger.error(exception) { "Upstream service error: ${exception.message}" }
        return HttpResponse.status<ErrorResponse>(HttpStatus.BAD_GATEWAY).body(
            ErrorResponse(
                status = HttpStatus.BAD_GATEWAY.code,
                error = HttpStatus.BAD_GATEWAY.reason,
                message = exception.message ?: "Upstream service error",
                path = request.path,
            )
        )
    }

    @Error(exception = DataAccessException::class, global = true)
    fun handleDataAccessException(
        request: HttpRequest<*>,
        exception: DataAccessException
    ): HttpResponse<ErrorResponse> {
        val invalidQuery = exception.cause as? IllegalArgumentException
            ?: return handleException(request, exception)
        logger.warn(exception) { "Invalid query parameters: ${invalidQuery.message}" }
        return HttpResponse.badRequest(
            ErrorResponse(
                status = HttpStatus.BAD_REQUEST.code,
                error = HttpStatus.BAD_REQUEST.reason,
                message = invalidQuery.message ?: "Invalid query parameters",
                path = request.path,
            )
        )
    }

    @Error(exception = HttpStatusException::class, global = true)
    fun handleHttpStatusException(
        request: HttpRequest<*>,
        exception: HttpStatusException
    ): HttpResponse<ErrorResponse> {
        logger.warn(exception) { "HTTP ${exception.status.code} at ${request.path}: ${exception.message}" }
        return HttpResponse.status<ErrorResponse>(exception.status).body(
            ErrorResponse(
                status = exception.status.code,
                error = exception.status.reason,
                message = exception.message ?: exception.status.reason,
                path = request.path,
            )
        )
    }

    @Error(exception = RuntimeException::class, global = true)
    fun handleException(
        request: HttpRequest<*>,
        exception: Exception
    ): HttpResponse<ErrorResponse> {
        logger.error(exception) { "Unexpected error while handling request ${request.path}" }
        return HttpResponse.serverError(
            ErrorResponse(
                status = HttpStatus.INTERNAL_SERVER_ERROR.code,
                error = HttpStatus.INTERNAL_SERVER_ERROR.reason,
                message = "An unexpected error occurred",
                path = request.path
            )
        )
    }

    @Error(exception = AuthorizationException::class, global = true)
    fun handleAuthorizationException(request: HttpRequest<*>, exception: AuthorizationException): HttpResponse<ErrorResponse> {
        logger.error(exception) { "Authorization error: ${exception.message}" }
        return HttpResponse.status<ErrorResponse>(HttpStatus.UNAUTHORIZED).body(
            ErrorResponse(
                status = HttpStatus.UNAUTHORIZED.code,
                error = HttpStatus.UNAUTHORIZED.reason,
                message = exception.message ?: "Authorization error",
                path = request.path
            )
        )
    }

    @Error(exception = ObjectNotFoundException::class, global = true)
    fun handleObjectNotFound(
        request: HttpRequest<*>,
        exception: ObjectNotFoundException
    ): HttpResponse<ErrorResponse> {
        logger.warn(exception) { "Object not found: ${exception.message}" }
        return HttpResponse.status<ErrorResponse>(HttpStatus.NOT_FOUND).body(
            ErrorResponse(
                status = HttpStatus.NOT_FOUND.code,
                error = HttpStatus.NOT_FOUND.reason,
                message = exception.message ?: "Object not found",
                path = request.path
            )
        )
    }

    @Error(exception = NotFoundException::class, global = true)
    fun handleNotFound(
        request: HttpRequest<*>,
        exception: NotFoundException
    ): HttpResponse<ErrorResponse> {
        logger.warn(exception) { "Page not found: ${request.path}" }
        return HttpResponse.status<ErrorResponse>(HttpStatus.NOT_FOUND).body(
            ErrorResponse(
                status = HttpStatus.NOT_FOUND.code,
                error = HttpStatus.NOT_FOUND.reason,
                message = "Page not found: ${request.path}",
                path = request.path
            )
        )
    }

    @Error(exception = ConversionErrorException::class, global = true)
    fun handleConstraintViolation(
        request: HttpRequest<*>,
        exception: ConversionErrorException
    ): HttpResponse<ErrorResponse> {
        logger.warn(exception) { "Error parsing the request: ${exception.message}" }
        return HttpResponse.badRequest(
            ErrorResponse(
                status = HttpStatus.BAD_REQUEST.code,
                error = HttpStatus.BAD_REQUEST.reason,
                message = "Error parsing the request",
                path = request.path,
            )
        )
    }

    @Error(exception = UnsatisfiedRouteException::class, global = true)
    fun handleUnsatisfiedRoute(
        request: HttpRequest<*>,
        exception: UnsatisfiedRouteException
    ): HttpResponse<ErrorResponse> {
        logger.warn(exception) { "Unsatisfied route: ${exception.message}" }
        return HttpResponse.badRequest(
            ErrorResponse(
                status = HttpStatus.BAD_REQUEST.code,
                error = HttpStatus.BAD_REQUEST.reason,
                message = exception.message ?: "Missing required request parameter",
                path = request.path,
            )
        )
    }

    @Error(exception = ConstraintViolationException::class, global = true)
    fun handleConstraintViolationException(
        request: HttpRequest<*>,
        exception: ConstraintViolationException
    ): HttpResponse<ErrorResponse> {
        logger.warn(exception) { "Validation failed: ${exception.message}" }
        val violations = exception.constraintViolations.joinToString(", ") { "${it.propertyPath}: ${it.message}" }.ifBlank { exception.message ?: "Validation failed" }
        return HttpResponse.badRequest(
            ErrorResponse(
                status = HttpStatus.BAD_REQUEST.code,
                error = HttpStatus.BAD_REQUEST.reason,
                message = violations,
                path = request.path,
            )
        )
    }
}
