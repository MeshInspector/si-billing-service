package io.smileinspector.billingservice.auth

import io.micronaut.core.annotation.NonNull
import io.micronaut.core.annotation.Nullable
import io.micronaut.core.order.Ordered
import io.micronaut.http.HttpRequest
import io.micronaut.security.authentication.Authentication
import io.micronaut.security.token.validator.TokenValidator
import io.smileinspector.billingservice.client.dto.UserInfo
import io.smileinspector.billingservice.controller.internal.HEALTH_CHECK_PATH
import io.smileinspector.billingservice.service.ACCOUNT_NAME_ATTR
import io.smileinspector.billingservice.service.ACCOUNT_UID_ATTR
import io.smileinspector.billingservice.service.REGION_RESTRICTED_ACCESS_ATTR
import io.smileinspector.billingservice.service.USER_DISABLED_ATTR
import io.smileinspector.billingservice.service.USER_EMAIL_ATTR
import io.smileinspector.billingservice.service.USER_UID_ATTR
import io.smileinspector.billingservice.service.UsersService
import jakarta.inject.Singleton
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.reactive.asPublisher
import org.reactivestreams.Publisher
import org.slf4j.LoggerFactory

@Singleton
class ExternalPermissionsTokenValidator(private val usersService: UsersService) : TokenValidator<HttpRequest<*>>, Ordered {

    private val log = LoggerFactory.getLogger(this::class.java)

    override fun getOrder(): Int = Ordered.HIGHEST_PRECEDENCE

    override fun validateToken(
        token: @NonNull String,
        request: @Nullable HttpRequest<*>,
    ): @NonNull Publisher<Authentication> =
        flow {
            if (request?.path == HEALTH_CHECK_PATH) return@flow // Do not load UMS on status page
            runCatching { usersService.getUserInfo("Bearer $token") }
                .onSuccess { emit(buildAuth(it)) }
                .onFailure {
                    log.warn("ExternalPermissionsTokenValidator => External auth failed: ${it.message}", it)
                }
        }
            .asPublisher()

    private fun buildAuth(response: UserInfo): Authentication =
        Authentication.build(
            response.username,
            response.permissions.map { it.permissionCode },
            mapOf(
                USER_UID_ATTR to response.userUid,
                USER_EMAIL_ATTR to response.userEmail,
                USER_DISABLED_ATTR to response.disabled,
                ACCOUNT_UID_ATTR to response.accountUid,
                ACCOUNT_NAME_ATTR to response.accountName,
                REGION_RESTRICTED_ACCESS_ATTR to response.regionRestrictedAccess,
            ),
        )
}