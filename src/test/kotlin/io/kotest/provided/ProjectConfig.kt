package io.kotest.provided

import io.kotest.core.config.AbstractProjectConfig
import io.kotest.core.extensions.Extension
import io.kotest.core.spec.IsolationMode
import io.micronaut.test.extensions.kotest5.MicronautKotest5Extension
import org.testcontainers.containers.PostgreSQLContainer

object ProjectConfig : AbstractProjectConfig() {
    override fun extensions() = listOf<Extension>(MicronautKotest5Extension)
    override val isolationMode = IsolationMode.SingleInstance

    private val postgres: PostgreSQLContainer<*> = PostgreSQLContainer("postgres:16-alpine")
        .withDatabaseName("billing")
        .withUsername("billing_user")
        .withPassword("billing_pass")

    override suspend fun beforeProject() {
        postgres.start()
        System.setProperty("datasources.default.url", postgres.jdbcUrl)
        System.setProperty("datasources.default.username", postgres.username)
        System.setProperty("datasources.default.password", postgres.password)
    }

    override suspend fun afterProject() {
        postgres.stop()
    }
}
