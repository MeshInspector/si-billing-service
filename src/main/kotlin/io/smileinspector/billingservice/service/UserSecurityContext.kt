package io.smileinspector.billingservice.service

import io.micronaut.security.utils.SecurityService
import io.smileinspector.billingservice.auth.Permission
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.util.UUID

const val USER_UID_ATTR = "userUid"
const val USER_EMAIL_ATTR = "userEmail"
const val USER_DISABLED_ATTR = "disabled"
const val ACCOUNT_UID_ATTR = "accountUid"
const val ACCOUNT_NAME_ATTR = "accountName"
const val REGION_RESTRICTED_ACCESS_ATTR = "regionRestrictedAccess"

@Singleton
open class UserSecurityContext(private val securityService: SecurityService) {
    private val log = LoggerFactory.getLogger(this::class.java)

    open fun getCurrentUserUid(): UUID = requireAttribute(USER_UID_ATTR)

    open fun getCurrentUserEmail(): String = requireAttribute(USER_EMAIL_ATTR)

    open fun getAccountUid(): UUID = requireAttribute(ACCOUNT_UID_ATTR)

    open fun getAccountName(): String = requireAttribute(ACCOUNT_NAME_ATTR)

    private inline fun <reified T : Any> requireAttribute(key: String): T {
        val authentication = securityService.authentication.orElseThrow {
            IllegalStateException("User is not authenticated")
        }
        val value = authentication.attributes[key]
            ?: throw IllegalStateException("Missing authentication attribute: $key")
        return value as? T
            ?: throw IllegalStateException("Authentication attribute $key has unexpected type: ${value::class.simpleName}")
    }

    open fun hasPermission(permission: String): Boolean {
        val authentication = securityService.authentication.orElseThrow {
            IllegalStateException("User is not authenticated")
        }
        return authentication.roles.contains(permission)
    }

    open fun isRegionRestricted(): Boolean {
        val authentication = securityService.authentication.orElseThrow {
            IllegalStateException("User is not authenticated")
        }
        return authentication.attributes[REGION_RESTRICTED_ACCESS_ATTR] == true &&
            authentication.roles.contains(Permission.ROOT_ADMIN)
    }

    open fun hasRootPermission(): Boolean {
        val authentication = securityService.authentication.orElseThrow {
            IllegalStateException("User is not authenticated")
        }
        return authentication.roles.contains(Permission.ROOT_ADMIN)
    }

    open fun hasAccountAdminPermission(): Boolean {
        val authentication = securityService.authentication.orElseThrow {
            IllegalStateException("User is not authenticated")
        }
        return authentication.roles.contains(Permission.ACCOUNT_ADMIN)
    }
}