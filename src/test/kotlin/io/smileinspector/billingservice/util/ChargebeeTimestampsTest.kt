package io.smileinspector.billingservice.util

import io.kotest.core.spec.style.StringSpec
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import java.time.OffsetDateTime
import java.time.ZoneOffset

class ChargebeeTimestampsTest : StringSpec({
    "null epoch seconds returns null" {
        ChargebeeTimestamps.toOffsetDateTime(null).shouldBeNull()
    }
    "zero epoch seconds is 1970-01-01T00:00:00Z" {
        ChargebeeTimestamps.toOffsetDateTime(0L) shouldBe
            OffsetDateTime.of(1970, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC)
    }
    "positive epoch seconds convert to UTC OffsetDateTime" {
        ChargebeeTimestamps.toOffsetDateTime(1_700_000_000L) shouldBe
            OffsetDateTime.of(2023, 11, 14, 22, 13, 20, 0, ZoneOffset.UTC)
    }
})
