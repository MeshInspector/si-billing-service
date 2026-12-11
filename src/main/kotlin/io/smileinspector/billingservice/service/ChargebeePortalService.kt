package io.smileinspector.billingservice.service

import io.micronaut.context.annotation.Value
import io.smileinspector.billingservice.exceptions.ObjectNotFoundException
import io.smileinspector.billingservice.exceptions.BillingPortalUnavailableException
import io.smileinspector.billingservice.repository.BillingAccountRepository
import jakarta.inject.Singleton
import java.util.UUID

@Singleton
open class ChargebeePortalService(
    private val billingAccountRepository: BillingAccountRepository,
    private val chargebeeApiAdapter: ChargebeeApiAdapter,
    @Value("\${chargebee.portal.redirect-url}") private val redirectUrl: String,
) {

    open suspend fun createPortalSession(accountUid: UUID): String {
        val billingAccount = billingAccountRepository.findByAccountUid(accountUid)
            ?: throw ObjectNotFoundException("Billing account not found: accountUid=$accountUid")

        val chargebeeCustomerId = billingAccount.chargebeeCustomerId
            ?: throw BillingPortalUnavailableException(
                "Customer portal is not available for accountUid=$accountUid (no Chargebee customer linked)"
            )

        val params = mapOf(
            "customer[id]" to chargebeeCustomerId,
            "redirect_url" to redirectUrl,
        )
        return chargebeeApiAdapter.createPortalSessionUrl(params, "chargebeeCustomerId=$chargebeeCustomerId")
    }
}
