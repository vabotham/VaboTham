import java.security.MessageDigest
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

fun optionalConfig(key: String): String? =
    (project.findProperty(key) as String?)?.takeIf { it.isNotBlank() }
        ?: System.getenv(key)?.takeIf { it.isNotBlank() }

fun ktString(value: String): String =
    "\"" + value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\$", "\\\$")
        .replace("\r", "\\r")
        .replace("\n", "\\n") + "\""

val webConfigDir = layout.buildDirectory.dir("generated/webConfig/kotlin")

val generateWebBuildConfig = tasks.register("generateWebBuildConfig") {
    group = "build"
    description = "Generates WebBuildConfig.kt from required VABOTHAM_* build config (DEV-C1)."
    val outputDir = webConfigDir
    val clerkPk = optionalConfig("VABOTHAM_CLERK_PUBLISHABLE_KEY")
    val apiBaseUrl = optionalConfig("VABOTHAM_API_BASE_URL")?.trimEnd('/')
    val accountPortalUrl = optionalConfig("VABOTHAM_ACCOUNT_PORTAL_URL")?.trimEnd('/')
    val requireProd = optionalConfig("VABOTHAM_REQUIRE_PROD")?.trim()?.equals("true", ignoreCase = true) == true
    val appVersionName = rootProject.extra["vabothamVersionName"] as String
    val composeResourcesDir = rootProject.file("shared/src/commonMain/composeResources")
    inputs.property("clerkPk", clerkPk ?: "")
    inputs.property("apiBaseUrl", apiBaseUrl ?: "")
    inputs.property("accountPortalUrl", accountPortalUrl ?: "")
    inputs.property("requireProd", requireProd.toString())
    inputs.property("appVersion", appVersionName)
    inputs.dir(composeResourcesDir)
    outputs.dir(outputDir)
    doLast {
        val missing = buildList {
            if (clerkPk == null) add("VABOTHAM_CLERK_PUBLISHABLE_KEY")
            if (apiBaseUrl == null) add("VABOTHAM_API_BASE_URL")
            if (accountPortalUrl == null) add("VABOTHAM_ACCOUNT_PORTAL_URL")
        }
        if (missing.isNotEmpty()) {
            error(
                "Missing required web config: ${missing.joinToString(", ")} " +
                    "(set via Gradle property -P<KEY>=... or environment variable).",
            )
        }
        if (requireProd) {
            require(apiBaseUrl!!.startsWith("https://")) {
                "Production API base URL must use https:// when VABOTHAM_REQUIRE_PROD=true"
            }
            require(accountPortalUrl!!.startsWith("https://")) {
                "Production account portal URL must use https:// when VABOTHAM_REQUIRE_PROD=true"
            }
            require(clerkPk!!.startsWith("pk_live_")) {
                "Production CLERK_PUBLISHABLE_KEY must start with pk_live_ when VABOTHAM_REQUIRE_PROD=true"
            }
        }
        val digest = MessageDigest.getInstance("SHA-256")
        if (composeResourcesDir.isDirectory) {
            composeResourcesDir.walkTopDown()
                .filter { it.isFile }
                .sortedBy { it.relativeTo(composeResourcesDir).invariantSeparatorsPath }
                .forEach { file ->
                    val rel = file.relativeTo(composeResourcesDir).invariantSeparatorsPath
                    digest.update(rel.toByteArray(Charsets.UTF_8))
                    digest.update(0)
                    digest.update(file.readBytes())
                    digest.update(0)
                }
        }
        val resourcesVersion = digest.digest().joinToString("") { b -> "%02x".format(b) }.take(12)
        val target = outputDir.get().asFile.resolve("com/vabotham/web/WebBuildConfig.kt")
        target.parentFile.mkdirs()
        target.writeText(
            """
            |package com.vabotham.web
            |
            |internal object WebBuildConfig {
            |    const val CLERK_PUBLISHABLE_KEY: String = ${ktString(clerkPk!!)}
            |    const val API_BASE_URL: String = ${ktString(apiBaseUrl!!)}
            |    const val ACCOUNT_PORTAL_URL: String = ${ktString(accountPortalUrl!!)}
            |    const val APP_VERSION: String = ${ktString(appVersionName)}
            |    const val RESOURCES_VERSION: String = ${ktString(resourcesVersion)}
            |    const val REQUIRE_PROD: Boolean = $requireProd
            |}
            |""".trimMargin(),
        )
    }
}

kotlin {
    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        outputModuleName = "vabothamWeb"
        browser {
            commonWebpackConfig {
                outputFileName = "vabothamWeb.js"
            }
        }
        binaries.executable()
    }

    sourceSets {
        wasmJsMain {
            kotlin.srcDir(webConfigDir)
            dependencies {
                implementation(project(":shared"))
                implementation(project(":core"))
                implementation(libs.ktor.client.core)
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.material3)
                implementation(libs.compose.ui)
                implementation(libs.compose.components.resources)
                implementation(libs.kotlinx.coroutines.core)
            }
        }
    }
}

tasks.matching { it.name.startsWith("compile") }.configureEach {
    dependsOn(generateWebBuildConfig)
}
