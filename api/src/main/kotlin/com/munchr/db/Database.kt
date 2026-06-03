package com.munchr.db

import com.munchr.config.AppConfig
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.flywaydb.core.Flyway
import java.sql.Connection
import java.util.UUID
import javax.sql.DataSource

class Database(private val dataSource: HikariDataSource) {
    fun <T> withConnection(block: (Connection) -> T): T =
        dataSource.connection.use(block)

    companion object {
        fun create(config: AppConfig): Database {
            val hc = HikariConfig().apply {
                jdbcUrl = config.jdbcUrl
                maximumPoolSize = 10
                poolName = "munchr-pool"
            }
            val ds = HikariDataSource(hc)
            Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration")
                .load()
                .migrate()
            return Database(ds)
        }
    }
}

fun uuidFromString(s: String): UUID =
    try {
        UUID.fromString(s)
    } catch (_: IllegalArgumentException) {
        throw IllegalArgumentException("Invalid UUID: $s")
    }
