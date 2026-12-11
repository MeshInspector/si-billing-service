package io.smileinspector.billingservice.service

import io.github.oshai.kotlinlogging.KotlinLogging
import io.micronaut.http.client.exceptions.HttpClientResponseException
import io.smileinspector.billingservice.auth.Permission
import io.smileinspector.billingservice.client.UsersApiClient
import io.smileinspector.billingservice.region.RegionRestrictedAccountsProvider
import jakarta.inject.Singleton
import kotlinx.coroutines.CancellationException
import java.util.UUID

private val logger = KotlinLogging.logger {}

@Singleton
open class AccessControlService(
    private val userSecurityContext: UserSecurityContext,
    private val usersApiClient: UsersApiClient,
    private val regionRestrictedAccountsProvider: RegionRestrictedAccountsProvider,
) {

    open fun hasRootPermission(): Boolean = userSecurityContext.hasRootPermission()

    open suspend fun canAccessAccountRegion(accountUid: UUID): Boolean {
        if (!userSecurityContext.isRegionRestricted()) return true
        if (accountUid == userSecurityContext.getAccountUid()) return true
        val restrictedAccountUids = try {
            regionRestrictedAccountsProvider.get()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e) { "Region restricted accounts are unavailable, denying access" }
            throw IllegalAccessException("Account regions cannot be verified")
        }
        return accountUid !in restrictedAccountUids
    }

    open suspend fun ensureAccountRegionAccessible(accountUid: UUID) {
        if (!canAccessAccountRegion(accountUid)) {
            logger.warn { "Region restricted user ${userSecurityContext.getCurrentUserUid()} attempted to access account $accountUid" }
            throw IllegalAccessException("Access to account $accountUid is restricted by region")
        }
    }

    open suspend fun checkCanReadAccountBilling(accountUid: UUID) {
        if (userSecurityContext.hasRootPermission() && canAccessAccountRegion(accountUid)) return
        if (canManageSubAccount(accountUid)) return

        logger.warn { "User attempted to read billing of account $accountUid" }
        throw IllegalAccessException("Insufficient permissions to read billing of account $accountUid")
    }

    open suspend fun checkCanAdjustSubAccountBalance(accountUid: UUID) {
        if (canManageSubAccount(accountUid)) return

        logger.warn { "User attempted to adjust balance of account $accountUid" }
        throw IllegalAccessException("Insufficient permissions to adjust balance of account $accountUid")
    }

    private suspend fun canManageSubAccount(accountUid: UUID): Boolean =
        userSecurityContext.hasPermission(Permission.MANAGE_SUB_ACCOUNTS) && isSubAccountOfCurrentAccount(accountUid)

    private suspend fun isSubAccountOfCurrentAccount(accountUid: UUID): Boolean {
        val currentAccountUid = userSecurityContext.getAccountUid()
        val account = try {
            usersApiClient.getAccount(accountUid)
        } catch (e: HttpClientResponseException) {
            logger.info { "UMS refused account $accountUid to the caller: ${e.status}" }
            return false
        }
        return account.parentAccountUid == currentAccountUid
    }
}
