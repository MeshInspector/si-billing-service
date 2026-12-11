package io.smileinspector.billingservice.config

import io.micronaut.openapi.annotation.OpenAPIGroupInfo
import io.swagger.v3.oas.annotations.OpenAPIDefinition
import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType
import io.swagger.v3.oas.annotations.info.Info
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import io.swagger.v3.oas.annotations.security.SecurityScheme
import io.swagger.v3.oas.annotations.tags.Tag

@OpenAPIDefinition(
    info = Info(title = "Billing Service", version = "1.0.0"),
    security = [SecurityRequirement(name = "BearerAuth")],
)
@SecurityScheme(
    name = "BearerAuth",
    type = SecuritySchemeType.HTTP,
    scheme = "bearer",
    bearerFormat = "JWT",
    `in` = SecuritySchemeIn.HEADER,
)
@OpenAPIGroupInfo(
    names = ["public"],
    info = OpenAPIDefinition(
        info = Info(
            title = "Billing Service API",
            version = "1.0.0",
            description = "Public API endpoints for billing service",
        ),
        security = [SecurityRequirement(name = "BearerAuth")],
        tags = [Tag(
            name = "Billing",
            description = "Operations for billing access",
        )],
    ),
)
@OpenAPIGroupInfo(
    names = ["private"],
    info = OpenAPIDefinition(
        info = Info(
            title = "Billing Service API (Private API)",
            version = "1.0.0",
            description = "Private API endpoints for billing service",
        ),
        security = [SecurityRequirement(name = "BearerAuth")],
        tags = [Tag(
            name = "Billing",
            description = "Operations for billing access",
        )],
    ),
)
class OpenApiDefinition
