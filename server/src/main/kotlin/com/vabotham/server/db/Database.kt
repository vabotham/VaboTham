package com.vabotham.server.db

import com.vabotham.server.config.DatabaseUrl
import com.vabotham.server.config.ServerConfig
import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource

object Database {
    fun createDataSource(config: ServerConfig): HikariDataSource {
        val parsed = DatabaseUrl.parse(config.databaseUrl)
        val hikariConfig = HikariConfig().apply {
            jdbcUrl = parsed.jdbcUrl
            if (parsed.username != null) username = parsed.username
            if (parsed.password != null) password = parsed.password
            maximumPoolSize = config.dbPoolSize
            minimumIdle = minOf(1, config.dbPoolSize)
            connectionTimeout = 10_000
            initializationFailTimeout = 10_000
            poolName = "vabotham-pool"
        }
        return HikariDataSource(hikariConfig)
    }
}
