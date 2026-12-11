package io.smileinspector.billingservice.annotation

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.enums.ParameterIn
import io.swagger.v3.oas.annotations.media.Schema

@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
@Operation(parameters = [Parameter(
    name = "Authorization",
    `in` = ParameterIn.HEADER,
    required = true,
    description = "Bearer token (public token or internal JWT)",
    schema = Schema(type = "string", example = "Bearer pt-xxxx"),
)])
annotation class BearerAuthOperation
