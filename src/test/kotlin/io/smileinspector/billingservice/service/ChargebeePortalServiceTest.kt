package io.smileinspector.billingservice.service

import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.slot
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.exceptions.ObjectNotFoundException
import io.smileinspector.billingservice.exceptions.BillingPortalUnavailableException
import io.smileinspector.billingservice.repository.BillingAccountRepository
import java.math.BigDecimal
import java.util.UUID

class ChargebeePortalServiceTest : StringSpec({

    val redirectUrl = "https://example.test/billing"
    val accountUid = UUID.fromString("11111111-1111-1111-1111-111111111111")

    fun account(chargebeeCustomerId: String?) = BillingAccount(
        id = 1L,
        accountUid = accountUid,
        chargebeeCustomerId = chargebeeCustomerId,
        currentBalance = BigDecimal("100"),
        currentPlanCode = "pro_monthly",
        currentPlanStatus = BillingPlanStatus.ACTIVE,
        accessStatus = AccessStatus.ACTIVE,
    )

    "creates portal session and returns access_url when account has chargebee_customer_id" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>()
        val service = ChargebeePortalService(billingAccountRepository, chargebeeApiAdapter, redirectUrl)

        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns account("cus_abc")
        val paramsSlot = slot<Map<String, String>>()
        coEvery {
            chargebeeApiAdapter.createPortalSessionUrl(capture(paramsSlot), "chargebeeCustomerId=cus_abc")
        } returns "https://cb.example/portal/u/1"

        val url = service.createPortalSession(accountUid)

        url shouldBe "https://cb.example/portal/u/1"
        paramsSlot.captured["customer[id]"] shouldBe "cus_abc"
        paramsSlot.captured["redirect_url"] shouldBe redirectUrl
    }

    "throws ObjectNotFoundException when account does not exist" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>()
        val service = ChargebeePortalService(billingAccountRepository, chargebeeApiAdapter, redirectUrl)

        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns null

        shouldThrow<ObjectNotFoundException> {
            service.createPortalSession(accountUid)
        }
        coVerify(exactly = 0) { chargebeeApiAdapter.createPortalSessionUrl(any(), any()) }
    }

    "throws PortalUnavailableException when account has no chargebee_customer_id" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val chargebeeApiAdapter = mockk<ChargebeeApiAdapter>()
        val service = ChargebeePortalService(billingAccountRepository, chargebeeApiAdapter, redirectUrl)

        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns account(null)

        shouldThrow<BillingPortalUnavailableException> {
            service.createPortalSession(accountUid)
        }
        coVerify(exactly = 0) { chargebeeApiAdapter.createPortalSessionUrl(any(), any()) }
    }
})
