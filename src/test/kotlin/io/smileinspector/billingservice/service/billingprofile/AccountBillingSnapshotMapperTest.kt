package io.smileinspector.billingservice.service.billingprofile

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.smileinspector.billingservice.dto.PaymentStatus as PaymentStatusDto
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.BillingProductCatalog
import io.smileinspector.billingservice.entity.BillingSubscription
import io.smileinspector.billingservice.entity.PaymentStatus
import io.smileinspector.billingservice.entity.ProductType
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

class AccountBillingSnapshotMapperTest : StringSpec({

    val accountBillingSnapshotMapper = AccountBillingSnapshotMapper()

    val accountUid = UUID.fromString("00000000-0000-0000-0000-000000000001")
    val now = OffsetDateTime.parse("2026-04-28T10:00:00Z")

    "maps active account with subscription" {
        val billingAccount = BillingAccount(
            id = 1L,
            accountUid = accountUid,
            chargebeeCustomerId = "cus_x",
            currentBalance = BigDecimal("123.45"),
            currentPlanCode = "pro_monthly",
            currentPlanStatus = BillingPlanStatus.ACTIVE,
            accessStatus = AccessStatus.ACTIVE,
        )
        val billingSubscription = BillingSubscription(
            id = 7L,
            billingAccountId = 1L,
            chargebeeSubscriptionId = "sub_x",
            planCode = "pro_monthly",
            status = BillingPlanStatus.ACTIVE,
            currentTermEnd = OffsetDateTime.parse("2026-05-28T00:00:00Z"),
        )

        val billingProductCatalog = BillingProductCatalog(
            code = "pro_monthly",
            name = "Pro Monthly",
            creditsAmount = BigDecimal("100"),
            productType = ProductType.SUBSCRIPTION,
        )

        val message = accountBillingSnapshotMapper.toMessage(billingAccount, billingSubscription, billingProductCatalog, now)

        message.accountUid shouldBe accountUid
        message.planCode shouldBe "pro_monthly"
        message.planName shouldBe "Pro Monthly"
        message.planExpiryDate shouldBe OffsetDateTime.parse("2026-05-28T00:00:00Z")
        message.billingPlanStatus shouldBe BillingPlanStatus.ACTIVE
        message.accessStatus shouldBe AccessStatus.ACTIVE
        message.balanceSnapshot shouldBe BigDecimal("123.45")
        message.canPerformBillableOperations shouldBe true
        message.updatedAt shouldBe now
    }

    "maps account without subscription — planExpiryDate is null" {
        val billingAccount = BillingAccount(
            id = 1L,
            accountUid = accountUid,
            currentBalance = BigDecimal.ZERO,
            currentPlanCode = "pay_as_you_go",
            currentPlanStatus = BillingPlanStatus.INACTIVE,
            accessStatus = AccessStatus.INACTIVE,
        )

        val message = accountBillingSnapshotMapper.toMessage(billingAccount, null, null, now)

        message.planCode shouldBe "pay_as_you_go"
        message.planName shouldBe null
        message.planExpiryDate shouldBe null
        message.billingPlanStatus shouldBe BillingPlanStatus.INACTIVE
        message.accessStatus shouldBe AccessStatus.INACTIVE
        message.balanceSnapshot shouldBe BigDecimal.ZERO
        message.canPerformBillableOperations shouldBe false
    }

    "subscription with null currentTermEnd produces null planExpiryDate" {
        val billingAccount = BillingAccount(
            id = 1L,
            accountUid = accountUid,
        )
        val billingSubscription = BillingSubscription(
            id = 7L,
            billingAccountId = 1L,
            chargebeeSubscriptionId = "sub_x",
            planCode = "free_trial",
            status = BillingPlanStatus.ACTIVE,
            currentTermEnd = null,
        )

        val billingProductCatalog = BillingProductCatalog(
            code = "free_trial",
            name = "Free Trial",
            creditsAmount = BigDecimal.ZERO,
            productType = ProductType.SUBSCRIPTION,
        )

        accountBillingSnapshotMapper.toMessage(billingAccount, billingSubscription, billingProductCatalog, now)
            .planExpiryDate shouldBe null
    }

    "canPerformBillableOperations true for paid plan with positive balance" {
        val billingAccount = BillingAccount(
            id = 1L,
            accountUid = accountUid,
            currentBalance = BigDecimal("5.00"),
            currentPlanCode = "pro_monthly",
            currentPlanStatus = BillingPlanStatus.ACTIVE,
            accessStatus = AccessStatus.ACTIVE,
        )

        accountBillingSnapshotMapper.toMessage(billingAccount, null, null, now)
            .canPerformBillableOperations shouldBe true
    }

    "canPerformBillableOperations true for paid plan with zero balance" {
        val billingAccount = BillingAccount(
            id = 1L,
            accountUid = accountUid,
            currentBalance = BigDecimal.ZERO,
            currentPlanCode = "pro_monthly",
            currentPlanStatus = BillingPlanStatus.ACTIVE,
            accessStatus = AccessStatus.ACTIVE,
        )

        accountBillingSnapshotMapper.toMessage(billingAccount, null, null, now)
            .canPerformBillableOperations shouldBe true
    }

    "canPerformBillableOperations false for paid plan with strictly-negative balance" {
        val billingAccount = BillingAccount(
            id = 1L,
            accountUid = accountUid,
            currentBalance = BigDecimal("-0.01"),
            currentPlanCode = "pro_monthly",
            currentPlanStatus = BillingPlanStatus.ACTIVE,
            accessStatus = AccessStatus.ACTIVE,
        )

        accountBillingSnapshotMapper.toMessage(billingAccount, null, null, now)
            .canPerformBillableOperations shouldBe false
    }

    "canPerformBillableOperations true for unlimited plan with zero balance" {
        listOf("enterprise").forEach { planCode ->
            val billingAccount = BillingAccount(
                id = 1L,
                accountUid = accountUid,
                currentBalance = BigDecimal.ZERO,
                currentPlanCode = planCode,
                currentPlanStatus = BillingPlanStatus.ACTIVE,
                accessStatus = AccessStatus.ACTIVE,
            )

            accountBillingSnapshotMapper.toMessage(billingAccount, null, null, now)
                .canPerformBillableOperations shouldBe true
        }
    }

    "carries lastPaymentStatus through to the snapshot" {
        val billingAccount = BillingAccount(
            id = 1L,
            accountUid = accountUid,
            lastPaymentStatus = PaymentStatus.FAILED,
        )

        accountBillingSnapshotMapper.toMessage(billingAccount, null, null, now)
            .lastPaymentStatus shouldBe PaymentStatusDto.FAILED
    }

    "lastPaymentStatus is null when the account has no payment history" {
        val billingAccount = BillingAccount(
            id = 1L,
            accountUid = accountUid,
        )

        accountBillingSnapshotMapper.toMessage(billingAccount, null, null, now)
            .lastPaymentStatus shouldBe null
    }

    "canPerformBillableOperations false when accessStatus is INACTIVE regardless of balance or plan" {
        val billingAccount = BillingAccount(
            id = 1L,
            accountUid = accountUid,
            currentBalance = BigDecimal("100.00"),
            currentPlanCode = "enterprise",
            currentPlanStatus = BillingPlanStatus.ACTIVE,
            accessStatus = AccessStatus.INACTIVE,
        )

        accountBillingSnapshotMapper.toMessage(billingAccount, null, null, now)
            .canPerformBillableOperations shouldBe false
    }
})
