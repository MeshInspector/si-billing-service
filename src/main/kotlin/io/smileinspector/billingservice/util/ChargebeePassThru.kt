package io.smileinspector.billingservice.util

import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.util.UUID

@Singleton
class ChargebeePassThru(private val mapper: ObjectMapper) {
    private val log = LoggerFactory.getLogger(ChargebeePassThru::class.java)

    fun parseAccountUid(raw: String?): UUID? {
        if (raw.isNullOrBlank()) return null
        return try {
            val uidStr = mapper.readTree(raw).get("accountUid")?.asText() ?: return null
            UUID.fromString(uidStr)
        } catch (e: Exception) {
            log.warn("Failed to parse pass_thru_content={}: {}", raw, e.message)
            null
        }
    }
}
