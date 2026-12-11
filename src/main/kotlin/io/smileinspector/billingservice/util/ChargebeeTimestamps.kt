package io.smileinspector.billingservice.util

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

object ChargebeeTimestamps {
    fun toOffsetDateTime(epochSeconds: Long?): OffsetDateTime? =
        epochSeconds?.let { Instant.ofEpochSecond(it).atOffset(ZoneOffset.UTC) }
}
