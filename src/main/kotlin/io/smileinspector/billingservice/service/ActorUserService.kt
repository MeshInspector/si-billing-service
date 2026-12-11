package io.smileinspector.billingservice.service

import io.smileinspector.billingservice.client.UsersApiClient
import io.smileinspector.billingservice.client.dto.UserUidsRequest
import io.smileinspector.billingservice.client.dto.UserUidsResponse
import io.smileinspector.billingservice.entity.BillingBalanceHistory
import jakarta.inject.Singleton
import java.util.UUID

@Singleton
open class ActorUserService(
    private val usersApiClient: UsersApiClient,
) {

    open suspend fun findActorUsers(rows: List<BillingBalanceHistory>): Map<UUID, UserUidsResponse.User> {
        val userUids = rows
            .mapNotNull { it.actorUserUid }
            .toSet()
        if (userUids.isEmpty()) return emptyMap()
        return usersApiClient.getUsersByUids(UserUidsRequest(userUids.toList()))
            .items
            .associateBy { it.uid }
    }
}
