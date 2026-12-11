package io.smileinspector.billingservice.service.billingprofile

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.micronaut.serde.ObjectMapper
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.BillingProductCatalog
import io.smileinspector.billingservice.entity.BillingSubscription
import io.smileinspector.billingservice.entity.ProductType
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingProductCatalogRepository
import io.smileinspector.billingservice.repository.BillingSubscriptionRepository
import software.amazon.awssdk.services.sqs.SqsAsyncClient
import software.amazon.awssdk.services.sqs.model.SendMessageRequest
import software.amazon.awssdk.services.sqs.model.SendMessageResponse
import software.amazon.awssdk.services.sqs.model.SqsException
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.CompletableFuture

class SqsBillingProfileMessageProducerTest : StringSpec({

    val queueUrl = "https://sqs.us-east-1.amazonaws.com/123/test-queue"
    val accountUid = UUID.fromString("00000000-0000-0000-0000-000000000001")

    val billingAccount = BillingAccount(
        id = 42L,
        accountUid = accountUid,
        currentBalance = BigDecimal("100.00"),
        currentPlanCode = "pro_monthly",
        currentPlanStatus = BillingPlanStatus.ACTIVE,
        accessStatus = AccessStatus.ACTIVE,
    )

    val billingSubscription = BillingSubscription(
        id = 7L,
        billingAccountId = 42L,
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

    fun buildSqsBillingProfileMessageProducer(
        sqsAsyncClient: SqsAsyncClient,
        billingAccountRepository: BillingAccountRepository,
        billingSubscriptionRepository: BillingSubscriptionRepository,
        billingProductCatalogRepository: BillingProductCatalogRepository,
    ): SqsBillingProfileMessageProducer = SqsBillingProfileMessageProducer(
        sqsAsyncClient = sqsAsyncClient,
        billingAccountRepository = billingAccountRepository,
        billingSubscriptionRepository = billingSubscriptionRepository,
        billingProductCatalogRepository = billingProductCatalogRepository,
        accountBillingSnapshotMapper = AccountBillingSnapshotMapper(),
        objectMapper = ObjectMapper.getDefault(),
        queueUrl = queueUrl,
    )

    "sends serialized snapshot to configured queue" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val sqsAsyncClient = mockk<SqsAsyncClient>()
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns billingAccount
        coEvery {
            billingSubscriptionRepository
                .findFirstByBillingAccountIdAndCancelledAtIsNullOrderByCurrentTermEndDesc(42L)
        } returns billingSubscription
        coEvery { billingProductCatalogRepository.findByCode("pro_monthly") } returns billingProductCatalog
        val requestSlot = slot<SendMessageRequest>()
        every { sqsAsyncClient.sendMessage(capture(requestSlot)) } returns
            CompletableFuture.completedFuture(SendMessageResponse.builder().messageId("msg-1").build())

        buildSqsBillingProfileMessageProducer(
            sqsAsyncClient,
            billingAccountRepository,
            billingSubscriptionRepository,
            billingProductCatalogRepository,
        ).publishBillingProfileSnapshot(accountUid)

        coVerify(exactly = 1) { sqsAsyncClient.sendMessage(any<SendMessageRequest>()) }
        requestSlot.captured.queueUrl() shouldBe queueUrl
        val body = requestSlot.captured.messageBody()
        body shouldContain "\"accountUid\":\"$accountUid\""
        body shouldContain "\"planCode\":\"pro_monthly\""
        body shouldContain "\"planName\":\"Pro Monthly\""
        body shouldContain "\"billingPlanStatus\":\"ACTIVE\""
        body shouldContain "\"accessStatus\":\"ACTIVE\""
        body shouldContain "\"balanceSnapshot\":100.00"
        body shouldContain "\"canPerformBillableOperations\":true"
    }

    "missing billing account — does not call SQS, does not throw" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val sqsAsyncClient = mockk<SqsAsyncClient>()
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns null

        buildSqsBillingProfileMessageProducer(
            sqsAsyncClient,
            billingAccountRepository,
            billingSubscriptionRepository,
            billingProductCatalogRepository,
        ).publishBillingProfileSnapshot(accountUid)

        coVerify(exactly = 0) { sqsAsyncClient.sendMessage(any<SendMessageRequest>()) }
    }

    "no active subscription — sends snapshot with null planExpiryDate" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val sqsAsyncClient = mockk<SqsAsyncClient>()
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns billingAccount
        coEvery {
            billingSubscriptionRepository
                .findFirstByBillingAccountIdAndCancelledAtIsNullOrderByCurrentTermEndDesc(42L)
        } returns null
        coEvery { billingProductCatalogRepository.findByCode("pro_monthly") } returns billingProductCatalog
        val requestSlot = slot<SendMessageRequest>()
        every { sqsAsyncClient.sendMessage(capture(requestSlot)) } returns
            CompletableFuture.completedFuture(SendMessageResponse.builder().messageId("msg-1").build())

        buildSqsBillingProfileMessageProducer(
            sqsAsyncClient,
            billingAccountRepository,
            billingSubscriptionRepository,
            billingProductCatalogRepository,
        ).publishBillingProfileSnapshot(accountUid)

        requestSlot.captured.messageBody() shouldContain "\"planExpiryDate\":null"
    }

    "plan code not in catalog — sends snapshot with null planName" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val sqsAsyncClient = mockk<SqsAsyncClient>()
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns billingAccount
        coEvery {
            billingSubscriptionRepository
                .findFirstByBillingAccountIdAndCancelledAtIsNullOrderByCurrentTermEndDesc(42L)
        } returns billingSubscription
        coEvery { billingProductCatalogRepository.findByCode("pro_monthly") } returns null
        val requestSlot = slot<SendMessageRequest>()
        every { sqsAsyncClient.sendMessage(capture(requestSlot)) } returns
            CompletableFuture.completedFuture(SendMessageResponse.builder().messageId("msg-1").build())

        buildSqsBillingProfileMessageProducer(
            sqsAsyncClient,
            billingAccountRepository,
            billingSubscriptionRepository,
            billingProductCatalogRepository,
        ).publishBillingProfileSnapshot(accountUid)

        requestSlot.captured.messageBody() shouldContain "\"planName\":null"
    }

    "SQS error is swallowed — does not propagate to caller" {
        val billingAccountRepository = mockk<BillingAccountRepository>()
        val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
        val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
        val sqsAsyncClient = mockk<SqsAsyncClient>()
        coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns billingAccount
        coEvery {
            billingSubscriptionRepository
                .findFirstByBillingAccountIdAndCancelledAtIsNullOrderByCurrentTermEndDesc(42L)
        } returns billingSubscription
        coEvery { billingProductCatalogRepository.findByCode("pro_monthly") } returns billingProductCatalog
        every { sqsAsyncClient.sendMessage(any<SendMessageRequest>()) } returns
            CompletableFuture<SendMessageResponse>().apply {
                completeExceptionally(SqsException.builder().message("boom").build())
            }

        // Should not throw.
        buildSqsBillingProfileMessageProducer(
            sqsAsyncClient,
            billingAccountRepository,
            billingSubscriptionRepository,
            billingProductCatalogRepository,
        ).publishBillingProfileSnapshot(accountUid)
    }
})
