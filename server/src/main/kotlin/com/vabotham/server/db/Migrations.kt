package com.vabotham.server.db

import org.flywaydb.core.Flyway
import javax.sql.DataSource

object Migrations {
    const val BASELINE_VERSION = "5"
    const val LOCATION = "classpath:db/migration"

    fun migrate(dataSource: DataSource) {
        Flyway.configure()
            .dataSource(dataSource)
            .locations(LOCATION)
            .baselineOnMigrate(true)
            .baselineVersion(BASELINE_VERSION)
            .load()
            .migrate()
    }
}
