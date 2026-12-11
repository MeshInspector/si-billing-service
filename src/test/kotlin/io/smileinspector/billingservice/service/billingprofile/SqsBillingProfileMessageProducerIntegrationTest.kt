package io.smileinspector.billingservice.service.billingprofile

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.micronaut.serde.ObjectMapper
import io.mockk.coEvery
import io.mockk.mockk
import io.smileinspector.billingservice.dto.AccountBillingSnapshotMessage
import io.smileinspector.billingservice.entity.AccessStatus
import io.smileinspector.billingservice.entity.BillingAccount
import io.smileinspector.billingservice.entity.BillingPlanStatus
import io.smileinspector.billingservice.entity.BillingProductCatalog
import io.smileinspector.billingservice.entity.BillingSubscription
import io.smileinspector.billingservice.entity.ProductType
import io.smileinspector.billingservice.repository.BillingAccountRepository
import io.smileinspector.billingservice.repository.BillingProductCatalogRepository
import io.smileinspector.billingservice.repository.BillingSubscriptionRepository
import org.testcontainers.containers.localstack.LocalStackContainer
import org.testcontainers.utility.DockerImageName
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.sqs.SqsAsyncClient
import software.amazon.awssdk.services.sqs.model.CreateQueueRequest
import software.amazon.awssdk.services.sqs.model.DeleteMessageRequest
import software.amazon.awssdk.services.sqs.model.ReceiveMessageRequest
import java.math.BigDecimal
import java.time.OffsetDateTime
import java.util.UUID

class SqsBillingProfileMessageProducerIntegrationTest : DescribeSpec({

    val localStackContainer = LocalStackContainer(DockerImageName.parse("localstack/localstack:3.7.0"))
        .withServices(LocalStackContainer.Service.SQS)

    var sqsAsyncClient: SqsAsyncClient? = null
    var queueUrl: String = ""

    beforeSpec {
        localStackContainer.start()
        sqsAsyncClient = SqsAsyncClient.builder()
            .endpointOverride(localStackContainer.getEndpointOverride(LocalStackContainer.Service.SQS))
            .credentialsProvider(
                StaticCredentialsProvider.create(
                    AwsBasicCredentials.create(localStackContainer.accessKey, localStackContainer.secretKey)
                )
            )
            .region(Region.of(localStackContainer.region))
            .build()
        queueUrl = sqsAsyncClient!!.createQueue(
            CreateQueueRequest.builder().queueName("billing-profile-updates-test").build()
        ).get().queueUrl()
    }

    afterSpec {
        sqsAsyncClient?.close()
        localStackContainer.stop()
    }

    describe("SqsBillingProfileMessageProducer (LocalStack)") {
        it("publishes serialized snapshot that round-trips through SQS") {
            val accountUid = UUID.randomUUID()
            val billingAccount = BillingAccount(
                id = 1L,
                accountUid = accountUid,
                chargebeeCustomerId = "cus_int_1",
                currentBalance = BigDecimal("250.50"),
                currentPlanCode = "pro_monthly",
                currentPlanStatus = BillingPlanStatus.ACTIVE,
                accessStatus = AccessStatus.ACTIVE,
            )
            val billingSubscription = BillingSubscription(
                id = 1L,
                billingAccountId = 1L,
                chargebeeSubscriptionId = "sub_int_1",
                planCode = "pro_monthly",
                status = BillingPlanStatus.ACTIVE,
                currentTermEnd = OffsetDateTime.parse("2026-12-01T00:00:00Z"),
            )

            val billingAccountRepository = mockk<BillingAccountRepository>()
            val billingSubscriptionRepository = mockk<BillingSubscriptionRepository>()
            val billingProductCatalogRepository = mockk<BillingProductCatalogRepository>()
            coEvery { billingAccountRepository.findByAccountUid(accountUid) } returns billingAccount
            coEvery {
                billingSubscriptionRepository
                    .findFirstByBillingAccountIdAndCancelledAtIsNullOrderByCurrentTermEndDesc(1L)
            } returns billingSubscription
            coEvery { billingProductCatalogRepository.findByCode("pro_monthly") } returns BillingProductCatalog(
                code = "pro_monthly",
                name = "Pro Monthly",
                creditsAmount = BigDecimal("100"),
                productType = ProductType.SUBSCRIPTION,
            )

            val objectMapper = ObjectMapper.getDefault()
            val sqsBillingProfileMessageProducer = SqsBillingProfileMessageProducer(
                sqsAsyncClient = sqsAsyncClient!!,
                billingAccountRepository = billingAccountRepository,
                billingSubscriptionRepository = billingSubscriptionRepository,
                billingProductCatalogRepository = billingProductCatalogRepository,
                accountBillingSnapshotMapper = AccountBillingSnapshotMapper(),
                objectMapper = objectMapper,
                queueUrl = queueUrl,
            )

            sqsBillingProfileMessageProducer.publishBillingProfileSnapshot(accountUid)

            val received = sqsAsyncClient!!.receiveMessage(
                ReceiveMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .maxNumberOfMessages(1)
                    .waitTimeSeconds(5)
                    .build()
            ).get()
            received.messages().size shouldBe 1
            val rawBody = received.messages().first().body()

            sqsAsyncClient!!.deleteMessage(
                DeleteMessageRequest.builder()
                    .queueUrl(queueUrl)
                    .receiptHandle(received.messages().first().receiptHandle())
                    .build()
            ).get()

            val parsed = objectMapper.readValue(rawBody, AccountBillingSnapshotMessage::class.java)
            parsed.accountUid shouldBe accountUid
            parsed.planCode shouldBe "pro_monthly"
            parsed.planName shouldBe "Pro Monthly"
            parsed.planExpiryDate shouldBe OffsetDateTime.parse("2026-12-01T00:00:00Z")
            parsed.billingPlanStatus shouldBe BillingPlanStatus.ACTIVE
            parsed.accessStatus shouldBe AccessStatus.ACTIVE
            parsed.balanceSnapshot shouldBe BigDecimal("250.50")
            parsed.canPerformBillableOperations shouldBe true
            parsed.updatedAt shouldNotBe null
        }
    }
})
