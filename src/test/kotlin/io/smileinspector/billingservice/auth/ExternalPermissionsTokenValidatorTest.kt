package io.smileinspector.billingservice.auth

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.micronaut.http.HttpRequest
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.smileinspector.billingservice.client.dto.PermissionsResponse
import io.smileinspector.billingservice.controller.internal.HEALTH_CHECK_PATH
import io.smileinspector.billingservice.service.REGION_RESTRICTED_ACCESS_ATTR
import io.smileinspector.billingservice.service.UsersService
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.reactive.asFlow
import java.util.UUID

class ExternalPermissionsTokenValidatorTest : StringSpec({

    val usersService = mockk<UsersService>()
    val validator = ExternalPermissionsTokenValidator(usersService)

    fun response(regionRestrictedAccess: Boolean) = PermissionsResponse(
        userUid = UUID.randomUUID(),
        userEmail = "root@example.com",
        disabled = false,
        username = "root",
        accountUid = UUID.randomUUID(),
        accountName = "Staff",
        permissions = listOf(PermissionsResponse.Permission(UUID.randomUUID(), Permission.ROOT_ADMIN)),
        regionRestrictedAccess = regionRestrictedAccess,
    )

    beforeTest {
        coEvery { usersService.getUserInfo(any()) } throws RuntimeException("users-api is down")
    }

    "does not resolve permissions for the health check" {
        val authentications = validator.validateToken("pt-probe", HttpRequest.GET<Any>(HEALTH_CHECK_PATH)).asFlow().toList()

        authentications.shouldBeEmpty()
        coVerify(exactly = 0) { usersService.getUserInfo(any()) }
    }

    "resolves permissions for any other path" {
        validator.validateToken("pt-probe", HttpRequest.GET<Any>("$HEALTH_CHECK_PATH/other")).asFlow().toList()

        coVerify(exactly = 1) { usersService.getUserInfo("Bearer pt-probe") }
    }

    "carries the region restriction flag into the authentication" {
        coEvery { usersService.getUserInfo("Bearer token") } returns response(true)

        val authentication = validator.validateToken("token", HttpRequest.GET<Any>("/v1/billing")).asFlow().toList().single()

        authentication.attributes[REGION_RESTRICTED_ACCESS_ATTR] shouldBe true
    }

    "marks an unrestricted user as not region restricted" {
        coEvery { usersService.getUserInfo("Bearer token") } returns response(false)

        val authentication = validator.validateToken("token", HttpRequest.GET<Any>("/v1/billing")).asFlow().toList().single()

        authentication.attributes[REGION_RESTRICTED_ACCESS_ATTR] shouldBe false
    }
})
