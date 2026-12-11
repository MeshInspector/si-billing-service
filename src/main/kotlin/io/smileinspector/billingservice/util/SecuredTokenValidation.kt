package io.smileinspector.billingservice.util

import io.micronaut.http.HttpStatus
import io.micronaut.http.exceptions.HttpStatusException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

fun validateSecuredToken(authorizationHeader: String?, expectedToken: String) {
    if (authorizationHeader.isNullOrBlank()) {
        throw HttpStatusException(HttpStatus.UNAUTHORIZED, "Missing token")
    }
    val tokenEqualityCheckPassed = MessageDigest.isEqual(
        authorizationHeader.toByteArray(StandardCharsets.UTF_8),
        expectedToken.toByteArray(StandardCharsets.UTF_8),
    )
    if (!tokenEqualityCheckPassed) {
        throw HttpStatusException(HttpStatus.UNAUTHORIZED, "Invalid token")
    }
}
