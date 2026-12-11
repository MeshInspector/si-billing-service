package io.smileinspector.billingservice.client.dto

import io.micronaut.core.annotation.Introspected
import io.micronaut.serde.annotation.Serdeable
import java.util.UUID

@Serdeable
@Introspected
data class UserUidsResponse(
    val items: List<User> = emptyList(),
) {
    @Serdeable
    @Introspected
    data class User(
        val uid: UUID,
        val firstName: String? = null,
        val lastName: String? = null,
        val email: String,
    ) {
        fun displayName(): String =
            if (firstName.isNullOrBlank() || lastName.isNullOrBlank()) email
            else "$firstName $lastName"
    }
}
