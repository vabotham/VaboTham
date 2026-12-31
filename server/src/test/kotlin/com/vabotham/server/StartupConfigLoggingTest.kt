package com.vabotham.server

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.LoggerContext
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.vabotham.server.config.ServerConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StartupConfigLoggingTest {
    private val baseConfig = ServerConfig(
        databaseUrl = "postgresql://postgres@localhost:5432/vabotham",
        clerkIssuer = "https://issuer.example",
        clerkJwksUrl = "https://issuer.example/.well-known/jwks.json",
    )

    private fun logMessages(config: ServerConfig): List<ILoggingEvent> {
        val context = LoggerContext()
        val logger = context.getLogger("startup-config-test")
        val appender = ListAppender<ILoggingEvent>().apply {
            this.context = context
            start()
        }
        logger.addAppender(appender)
        logAuthClaimMode(config, logger)
        return appender.list.toList()
    }

    @Test
    fun bothUnsetLogsSingleInfoWhenClaimChecksAreDisabled() {
        for (config in listOf(
            baseConfig,
            baseConfig.copy(clerkAudience = "  ", clerkAzp = "\t"),
        )) {
            val events = logMessages(config)
            assertEquals(1, events.size)
            assertEquals(Level.INFO, events.single().level)
            assertTrue(events.single().formattedMessage.contains("CLERK_AUDIENCE and CLERK_AZP are unset"))
            assertTrue(events.single().formattedMessage.contains("expected single-app Clerk setup"))
        }
    }

    @Test
    fun partialConfigurationWarnsAboutTheMissingClaimCheck() {
        val audienceOnly = logMessages(baseConfig.copy(clerkAudience = "aud-1"))
        assertEquals(1, audienceOnly.size)
        assertEquals(Level.WARN, audienceOnly.single().level)
        assertTrue(audienceOnly.single().formattedMessage.contains("CLERK_AZP is unset"))
        assertTrue(!audienceOnly.single().formattedMessage.contains("aud-1"))

        val azpOnly = logMessages(baseConfig.copy(clerkAzp = "azp-1"))
        assertEquals(1, azpOnly.size)
        assertEquals(Level.WARN, azpOnly.single().level)
        assertTrue(azpOnly.single().formattedMessage.contains("CLERK_AUDIENCE is unset"))
        assertTrue(!azpOnly.single().formattedMessage.contains("azp-1"))

        val whitespaceAzp = logMessages(baseConfig.copy(clerkAudience = "aud-1", clerkAzp = "  "))
        assertEquals(1, whitespaceAzp.size)
        assertEquals(Level.WARN, whitespaceAzp.single().level)
        assertTrue(whitespaceAzp.single().formattedMessage.contains("CLERK_AZP is unset"))
    }

    @Test
    fun bothConfiguredDoesNotLogClaimModeWarning() {
        val events = logMessages(baseConfig.copy(clerkAudience = "aud-1", clerkAzp = "azp-1"))
        assertTrue(events.isEmpty())
    }
}
