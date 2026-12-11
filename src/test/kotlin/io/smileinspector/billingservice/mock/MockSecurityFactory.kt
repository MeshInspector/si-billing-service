package io.smileinspector.billingservice.mock

import io.micronaut.context.annotation.Factory
import io.micronaut.context.annotation.Replaces
import io.micronaut.security.authentication.Authentication
import io.micronaut.security.utils.SecurityService
import io.mockk.every
import io.mockk.mockk
import io.smileinspector.billingservice.auth.Permission
import jakarta.inject.Singleton
import java.util.Optional
import java.util.UUID

@Factory
class MockSecurityFactory {

    @Singleton
    @Replaces(SecurityService::class)
    fun mockSecurityService(): SecurityService {
        val auth = mockk<Authentication>(relaxed = true) {
            every { name } returns "test-user"
            every { attributes } returns mapOf(
                "userUid" to UUID.fromString("00000000-0000-0000-0000-000000000001"),
                "accountUid" to UUID.fromString("00000000-0000-0000-0000-000000000002"),
                "accountName" to "Test Account",
            )
            every { roles } returns setOf(Permission.ACCOUNT_OWNER, Permission.CASES_WRITE, Permission.CASES_READ)
        }

        return mockk<SecurityService> {
            every { authentication } returns Optional.of(auth)
        }
    }
}