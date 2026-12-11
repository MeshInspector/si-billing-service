package io.smileinspector.billingservice.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import io.smileinspector.billingservice.entity.GrantTrigger
import io.smileinspector.billingservice.entity.ProductType
import jakarta.validation.Valid
import jakarta.validation.constraints.DecimalMin
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Size
import java.math.BigDecimal

@Serdeable
@Introspected
data class CreateBillingProductRequest(
    @field:NotBlank @field:Size(max = 100) val code: String,
    @field:NotBlank @field:Size(max = 255) val name: String,
    @field:NotNull @field:DecimalMin("0") val creditsAmount: BigDecimal,
    @field:NotNull val productType: ProductType,
    @field:NotEmpty @field:Valid val mappings: List<CreateBillingProductMapping>,
)

@Serdeable
@Introspected
data class CreateBillingProductMapping(
    @field:NotBlank @field:Size(max = 255) val chargebeeItemPriceId: String,
    @field:NotBlank @field:Size(min = 3, max = 3) val currencyCode: String,
    @field:NotNull val grantTrigger: GrantTrigger,
)
