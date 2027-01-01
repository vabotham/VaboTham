package com.vabotham.server

import com.vabotham.server.auth.ApiRateLimiter
import com.vabotham.server.auth.ClerkAccountDeleter
import com.vabotham.server.auth.ClerkAuth
import com.vabotham.server.auth.HttpClerkAccountDeleter
import com.vabotham.server.auth.MetricsVerifiedAttributeKey
import com.vabotham.server.auth.RateLimiter
import com.vabotham.server.auth.email
import com.vabotham.server.auth.installClerkAuth
import com.vabotham.server.auth.userId
import com.vabotham.server.config.ConfigException
import com.vabotham.server.config.ServerConfig
import com.vabotham.server.db.AccountDeletionService
import com.vabotham.server.db.Database
import com.vabotham.server.db.Migrations
import com.vabotham.server.db.SoftDeletePurgeService
import com.vabotham.server.events.EventHub
import com.vabotham.server.events.EventPublisher
import com.vabotham.server.events.NoOpEventPublisher
import com.vabotham.server.events.UserStreamCloser
import com.vabotham.server.http.JSON_CONTENT_TYPE
import com.vabotham.server.http.installEdgeProtection
import com.vabotham.server.http.respondApiError
import com.vabotham.server.observability.AlertDedupeStore
import com.vabotham.server.observability.AlertDispatcher
import com.vabotham.server.observability.ServerMetrics
import com.vabotham.server.valkey.JedisValkeyStore
import com.vabotham.server.valkey.ValkeyAlertDedupeStore
import com.vabotham.server.valkey.ValkeyEventBus
import com.vabotham.server.valkey.ValkeyRateLimiter
import com.vabotham.server.routes.Db
import com.vabotham.server.routes.accountRoutes
import com.vabotham.server.routes.telemetryRoutes
import com.vabotham.server.routes.eventRoutes
import com.vabotham.server.routes.exportRoutes
import com.vabotham.server.routes.restRoutes
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStopping
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.head
import io.ktor.server.routing.routing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.concurrent.CountDownLatch
import javax.sql.DataSource
import kotlin.system.exitProcess

private fun quiet(action: () -> Unit) {
    try {
        action()
    } catch (_: Throwable) {
        // Best-effort cleanup/logging; never mask the primary failure.
    }
}

internal fun logAuthClaimMode(config: ServerConfig, log: Logger) {
    val audienceMissing = config.clerkAudience.isBlank()
    val azpMissing = config.clerkAzp.isBlank()
    when {
        audienceMissing && azpMissing -> log.info(
            "CLERK_AUDIENCE and CLERK_AZP are unset — JWT aud/azp claim checks disabled " +
                "(expected single-app Clerk setup; Desktop PKCE tokens have aud=null/azp=null)",
        )
        audienceMissing -> log.warn(
            "CLERK_AUDIENCE is unset — JWT aud claim check disabled while CLERK_AZP is enforced",
        )
        azpMissing -> log.warn(
            "CLERK_AZP is unset — JWT azp claim check disabled while CLERK_AUDIENCE is enforced",
        )
    }
}

internal enum class ServerCliMode {
    SERVE,
    MIGRATE_ONLY,
    PURGE_DELETED,
}

internal fun parseCliMode(args: Array<String>): ServerCliMode {
    var mode: ServerCliMode? = null
    for (arg in args) {
        val parsed = when (arg) {
            "--migrate-only" -> ServerCliMode.MIGRATE_ONLY
            "--purge-deleted" -> ServerCliMode.PURGE_DELETED
            else -> throw ConfigException("Unknown CLI argument: $arg")
        }
        if (mode != null && mode != parsed) {
            throw ConfigException("Cannot combine CLI mode flags")
        }
        mode = parsed
    }
    return mode ?: ServerCliMode.SERVE
}

fun main(args: Array<String>) {
    val log = LoggerFactory.getLogger("com.vabotham.server.Main")
    val mode = try {
        parseCliMode(args)
    } catch (e: ConfigException) {
        log.error("CLI argument error: ${e.message}")
        exitProcess(2)
    }
    val config = try {
        ServerConfig.fromProcessEnv()
    } catch (e: ConfigException) {
        log.error("Config error: ${e.message}")
        exitProcess(1)
    }

    val valkeyStore = if (mode != ServerCliMode.MIGRATE_ONLY && config.redisUrl.isNotBlank()) {
        try {
            JedisValkeyStore.fromConfig(config)
        } catch (e: Exception) {
            log.error("Valkey startup error", e)
            AlertDispatcher(config.alertWebhookUrl, instanceId = config.instanceId).alertBlocking(
                fingerprint = "valkey_startup",
                message = "Valkey startup error: ${e.javaClass.simpleName}: ${e.message.orEmpty()}",
                severity = "fatal",
            )
            exitProcess(1)
        }
    } else {
        null
    }
    val dedupeStore = valkeyStore?.let { ValkeyAlertDedupeStore(it) }
    val alerts = AlertDispatcher(config.alertWebhookUrl, instanceId = config.instanceId, dedupeStore = dedupeStore)
    val dataSource = try {
        Database.createDataSource(config)
    } catch (e: Exception) {
        log.error("Database startup error", e)
        alerts.alertBlocking(
            fingerprint = "db_startup",
            message = "Database startup error: ${e.javaClass.simpleName}: ${e.message.orEmpty()}",
            severity = "fatal",
        )
        quiet { valkeyStore?.close() }
        exitProcess(1)
    }

    if (mode == ServerCliMode.MIGRATE_ONLY) {
        try {
            Migrations.migrate(dataSource)
            log.info("Database migrations completed cleanly (--migrate-only, instance={})", config.instanceId)
        } catch (e: Exception) {
            log.error("Migration failed (--migrate-only)", e)
            alerts.alertBlocking(
                fingerprint = "db_migration",
                message = "Migration failed: ${e.javaClass.simpleName}: ${e.message.orEmpty()}",
                severity = "fatal",
            )
            quiet { dataSource.close() }
            exitProcess(1)
        }
        quiet { dataSource.close() }
        return
    }

    if (mode == ServerCliMode.PURGE_DELETED) {
        val purgeHub = EventHub()
        val purgeValkeyBus = valkeyStore?.let {
            ValkeyEventBus(
                store = it,
                localHub = purgeHub,
                hmacSecret = config.redisIpHmacSecret,
                alerts = alerts,
                autoStart = false,
            )
        }
        try {
            val purgeClerkDeleter = config.clerkSecretKey.takeIf { it.isNotBlank() }?.let { HttpClerkAccountDeleter(it) }
            val deletionService = AccountDeletionService(
                dataSource = dataSource,
                clerkDeleter = purgeClerkDeleter,
                alerts = alerts,
                streamCloser = purgeValkeyBus ?: purgeHub,
            )
            SoftDeletePurgeService(
                dataSource = dataSource,
                accountDeletionService = deletionService,
            ).purgeExpired(config.purgeRetentionDays)
        } catch (e: Exception) {
            log.error("Soft-delete purge failed (--purge-deleted)", e)
            alerts.alertBlocking(
                fingerprint = "db_purge",
                message = "Soft-delete purge failed: ${e.javaClass.simpleName}: ${e.message.orEmpty()}",
                severity = "fatal",
            )
            quiet { purgeValkeyBus?.close() }
            quiet { purgeHub.closeAll() }
            quiet { valkeyStore?.close() }
            quiet { dataSource.close() }
            exitProcess(1)
        }
        quiet { purgeValkeyBus?.close() }
        quiet { purgeHub.closeAll() }
        quiet { valkeyStore?.close() }
        quiet { dataSource.close() }
        return
    }

    val clerkSecret = config.clerkSecretKey
    if (clerkSecret.isNotBlank() && !clerkSecret.startsWith("sk_")) {
        log.warn("CLERK_SECRET_KEY does not start with 'sk_' — verify it is the Instance Secret Key (not an OAuth client secret)")
    }
    if (config.metricsToken.isNotBlank() && config.metricsToken.length < 16) {
        log.warn("METRICS_TOKEN is shorter than 16 characters — consider using a stronger random secret")
    }
    logAuthClaimMode(config, log)
    val limiter: RateLimiter = if (valkeyStore != null) {
        log.info(
            "Valkey multi-node backplane enabled (cluster={}, failOpen={}, instance={})",
            config.redisCluster,
            config.redisFailOpen,
            config.instanceId,
        )
        ValkeyRateLimiter(
            store = valkeyStore,
            hmacSecret = config.redisIpHmacSecret,
            trustProxyHops = config.trustProxyHops,
            failOpen = config.redisFailOpen,
            alerts = alerts,
        )
    } else {
        ApiRateLimiter(config.trustProxyHops)
    }
    val auth = ClerkAuth.fromConfig(config, alerts = alerts, limiter = limiter)
    val eventHub = EventHub()
    val valkeyBus = valkeyStore?.let {
        ValkeyEventBus(it, eventHub, hmacSecret = config.redisIpHmacSecret, alerts = alerts)
    }
    val eventPublisher: EventPublisher = valkeyBus ?: eventHub
    val streamCloser: UserStreamCloser = valkeyBus ?: eventHub

    try {
        if (config.migrateOnStartup) {
            Migrations.migrate(dataSource)
        } else {
            log.info("Skipping startup migrations because MIGRATE_ON_STARTUP=false (instance={})", config.instanceId)
        }

        val server = embeddedServer(
            factory = Netty,
            port = config.bindPort,
            host = config.bindHost,
        ) {
            module(
                config = config,
                dataSource = dataSource,
                auth = auth,
                events = eventPublisher,
                eventHub = eventHub,
                streamCloser = streamCloser,
                dedupeStore = dedupeStore,
            )
        }

        fun shutdownAll(stopServer: Boolean) {
            quiet { auth.beginShutdown() }
            quiet { eventHub.closeAll() }
            if (stopServer) {
                quiet { server.stop(gracePeriodMillis = 2_000, timeoutMillis = 10_000) }
            }
            quiet { valkeyBus?.close() }
            quiet { valkeyStore?.close() }
            quiet { dataSource.close() }
        }

        val stopLatch = CountDownLatch(1)
        val shutdownHook = Thread({
            shutdownAll(stopServer = true)
            stopLatch.countDown()
        }, "vabotham-shutdown")
        Runtime.getRuntime().addShutdownHook(shutdownHook)

        try {
            server.start(wait = false)
            log.info("Ktor server started on ${config.bindHost}:${config.bindPort}")
            stopLatch.await()
        } finally {
            quiet { Runtime.getRuntime().removeShutdownHook(shutdownHook) }
            shutdownAll(stopServer = true)
        }
    } catch (e: Exception) {
        log.error("Server startup failed", e)
        alerts.alertBlocking(
            fingerprint = "server_startup",
            message = "Server startup failed: ${e.javaClass.simpleName}: ${e.message.orEmpty()}",
            severity = "fatal",
        )
        quiet { auth.beginShutdown() }
        quiet { eventHub.closeAll() }
        quiet { valkeyBus?.close() }
        quiet { valkeyStore?.close() }
        quiet { dataSource.close() }
        exitProcess(1)
    }
}

fun Application.module(
    config: ServerConfig,
    dataSource: DataSource? = null,
    auth: ClerkAuth = ClerkAuth.fromConfig(config),
    events: EventPublisher = NoOpEventPublisher,
    eventHub: EventHub? = events as? EventHub,
    streamCloser: UserStreamCloser? = (events as? UserStreamCloser) ?: eventHub,
    clerkDeleter: ClerkAccountDeleter? = config.clerkSecretKey.takeIf { it.isNotBlank() }?.let { HttpClerkAccountDeleter(it) },
    exportAfterPreflight: (suspend () -> Unit)? = null,
    dedupeStore: AlertDedupeStore? = null,
    runDeletionOutboxWorker: Boolean = true,
    accountDeleteBeforeMarkClerk: (suspend () -> Unit)? = null,
    accountDeleteBeforeDbWipe: (suspend () -> Unit)? = null,
) {
    val metrics = ServerMetrics()
    val alerts = AlertDispatcher(config.alertWebhookUrl, instanceId = config.instanceId, dedupeStore = dedupeStore)
    val clientAlerts = AlertDispatcher(
        webhookUrl = config.alertWebhookUrl,
        maxAlertsPerMinute = 5,
        maxInFlight = 2,
        instanceId = config.instanceId,
        dedupeStore = dedupeStore,
    )
    val deletionService = dataSource?.let {
        AccountDeletionService(
            dataSource = it,
            clerkDeleter = clerkDeleter,
            alerts = alerts,
            streamCloser = streamCloser,
            beforeMarkClerkDeleted = accountDeleteBeforeMarkClerk,
            beforeDbWipe = accountDeleteBeforeDbWipe,
        )
    }
    installEdgeProtection(config, metrics, alerts)
    installClerkAuth(auth) { uid ->
        deletionService?.isUserDeletionBlocked(uid) ?: false
    }
    eventHub?.let { hub ->
        monitor.subscribe(ApplicationStopping) { hub.closeAll() }
    }
    launch {
        while (isActive) {
            delay(60_000)
            auth.evictIdle()
        }
    }
    launch {
        val metricsLog = LoggerFactory.getLogger("com.vabotham.server.Metrics")
        while (isActive) {
            delay(300_000L)
            try {
                metricsLog.info(
                    "metrics_snapshot {}",
                    metrics.snapshotJson(dataSource, eventHub?.activeStreams() ?: 0, config.instanceId).toString(),
                )
            } catch (_: Throwable) {
            }
        }
    }
    launch {
        val pool = dataSource as? com.zaxxer.hikari.HikariDataSource ?: return@launch
        while (isActive) {
            delay(60_000L)
            try {
                val bean = pool.hikariPoolMXBean
                if (bean != null && (bean.threadsAwaitingConnection > 0 || bean.activeConnections >= pool.maximumPoolSize)) {
                    alerts.alert(
                        fingerprint = "db_pool_pressure",
                        message = "Database pool pressure: active=${bean.activeConnections} " +
                            "idle=${bean.idleConnections} waiting=${bean.threadsAwaitingConnection} " +
                            "total=${bean.totalConnections}",
                        severity = "error",
                    )
                }
            } catch (_: Throwable) {
            }
        }
    }

    routing {
        get("/health") {
            call.respondText(
                text = """{"status":"ok"}""",
                contentType = JSON_CONTENT_TYPE,
            )
        }

        head("/health") {
            call.response.header(HttpHeaders.ContentType, JSON_CONTENT_TYPE.toString())
            call.respond(HttpStatusCode.OK)
        }

        if (auth.config.metricsToken.isNotBlank()) {
            get("/metrics") {
                if (call.attributes.getOrNull(MetricsVerifiedAttributeKey) != true) {
                    val rejected = auth.authenticateMetrics(
                        authorization = call.request.headers[HttpHeaders.Authorization],
                        xForwardedFor = call.request.headers["X-Forwarded-For"],
                        peerIp = call.request.local.remoteAddress,
                    )
                    if (rejected != null) {
                        call.respondApiError(
                            status = HttpStatusCode.fromValue(rejected.status),
                            code = rejected.code,
                            message = rejected.message,
                            retryAfterSeconds = rejected.retryAfterSecs,
                        )
                        return@get
                    }
                }
                call.respondText(
                    text = metrics.snapshotJson(dataSource, eventHub?.activeStreams() ?: 0, config.instanceId).toString(),
                    contentType = JSON_CONTENT_TYPE,
                )
            }
        }

        get("/me") {
            val body = buildJsonObject {
                put("user_id", call.userId)
                put("email", call.email?.let { JsonPrimitive(it) } ?: JsonNull)
            }
            call.respondText(body.toString(), JSON_CONTENT_TYPE)
        }

        if (dataSource != null && deletionService != null) {
            val db = Db(dataSource)
            restRoutes(db, events)
            accountRoutes(deletionService)
            exportRoutes(db, exportAfterPreflight)
        }
        if (eventHub != null) {
            eventRoutes(eventHub)
        }
        telemetryRoutes(clientAlerts)
    }

    if (deletionService != null && runDeletionOutboxWorker) {
        launch {
            val sweepLog = LoggerFactory.getLogger("com.vabotham.server.AccountDeletionSweep")
            while (isActive) {
                try {
                    deletionService.sweepPendingDeletions()
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    sweepLog.warn("Account deletion outbox sweep error: {}", t.javaClass.simpleName)
                }
                delay(AccountDeletionService.SWEEP_INTERVAL_MILLIS)
            }
        }
    }
}
