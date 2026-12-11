package io.smileinspector.billingservice.controller.external

import io.micronaut.http.HttpStatus
import io.micronaut.http.MediaType
import io.micronaut.http.annotation.Consumes
import io.micronaut.http.annotation.Controller
import io.micronaut.http.annotation.Delete
import io.micronaut.http.annotation.Get
import io.micronaut.http.annotation.Produces
import io.micronaut.http.annotation.QueryValue
import io.micronaut.http.annotation.Status
import io.micronaut.openapi.annotation.OpenAPIGroup
import io.smileinspector.billingservice.annotation.BearerAuthOperation
import io.smileinspector.billingservice.annotation.PermissionsAllowed
import io.smileinspector.billingservice.auth.Permission
import io.smileinspector.billingservice.dto.BillingProfileResponse
import io.smileinspector.billingservice.dto.CheckoutResponse
import io.smileinspector.billingservice.service.ChargebeeCheckoutService
import io.smileinspector.billingservice.service.PricingPlanResolver
import io.smileinspector.billingservice.service.SubscriptionCancellationService
import io.smileinspector.billingservice.service.UserSecurityContext
import io.swagger.v3.oas.annotations.tags.Tag
import org.slf4j.LoggerFactory

@Controller("/v1/billing/checkout")
@Tag(name = "Billing")
@OpenAPIGroup("public")
open class BillingCheckoutController(
    private val chargebeeCheckoutService: ChargebeeCheckoutService,
    private val pricingPlanResolver: PricingPlanResolver,
    private val subscriptionCancellationService: SubscriptionCancellationService,
    private val userSecurityContext: UserSecurityContext
) {
    private val log = LoggerFactory.getLogger(this::class.java)

    @PermissionsAllowed(Permission.ACCOUNT_OWNER)
    @Get("/plan")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    @BearerAuthOperation
    open suspend fun checkoutPlan(
        @QueryValue planCode: String
    ): CheckoutResponse {

        val resolved = pricingPlanResolver.resolve(planCode)
        log.info("Checkout plan for $planCode, accountUid: ${userSecurityContext.getAccountUid()}, email: ${userSecurityContext.getCurrentUserEmail()}")
        val url = chargebeeCheckoutService.createSubscriptionCheckout(
            accountUid = userSecurityContext.getAccountUid().toString(),
            email = userSecurityContext.getCurrentUserEmail(),
            itemPriceId = resolved.itemPriceId
        )
        return CheckoutResponse(checkoutUrl = url)
    }

    @PermissionsAllowed(Permission.ACCOUNT_OWNER)
    @Delete("/plan")
    @Consumes(MediaType.ALL)
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    @BearerAuthOperation
    open suspend fun cancelPlan(): BillingProfileResponse {
        val accountUid = userSecurityContext.getAccountUid()
        log.info("Cancel plan for accountUid: $accountUid")
        return subscriptionCancellationService.cancelSubscription(accountUid)
    }

    @PermissionsAllowed(Permission.ACCOUNT_OWNER)
    @Get("/topup")
    @Produces(MediaType.APPLICATION_JSON)
    @Status(HttpStatus.OK)
    @BearerAuthOperation
    open suspend fun checkoutTopUp(
        @QueryValue chargeCode: String
    ): CheckoutResponse {
        val resolved = pricingPlanResolver.resolve(chargeCode)
        log.info("Checkout top up for $chargeCode, accountUid: ${userSecurityContext.getAccountUid()}, email: ${userSecurityContext.getCurrentUserEmail()}")
        val url = chargebeeCheckoutService.createTopUpCheckout(
            accountUid = userSecurityContext.getAccountUid().toString(),
            email = userSecurityContext.getCurrentUserEmail(),
            itemPriceId = resolved.itemPriceId,
            currencyCode = resolved.currencyCode
        )
        return CheckoutResponse(checkoutUrl = url)
    }
}
