import org.gradle.api.tasks.Sync
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    jvmToolchain(25)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":core"))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.ktor.client.core)

    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    testLogging {
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

fun optionalConfig(key: String): String? =
    (project.findProperty(key) as String?)?.trim()?.takeIf { it.isNotEmpty() }
        ?: System.getenv(key)?.trim()?.takeIf { it.isNotEmpty() }

fun ktString(value: String): String =
    "\"" + value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\$", "\\\$")
        .replace("\r", "\\r")
        .replace("\n", "\\n") + "\""

val appVersionName = rootProject.extra["vabothamVersionName"] as String
val serverUrl = optionalConfig("VABOTHAM_SERVER_URL")?.trimEnd('/')
val clerkIssuer = optionalConfig("CLERK_ISSUER")?.trimEnd('/')
val clerkClientId = optionalConfig("CLERK_CLIENT_ID")
val clerkRedirectUri = optionalConfig("CLERK_REDIRECT_URI") ?: "vabotham://auth/callback"
val clerkAccountPortalUrl = optionalConfig("CLERK_ACCOUNT_PORTAL_URL")?.trimEnd('/') ?: ""
val requireProdFlag = optionalConfig("VABOTHAM_REQUIRE_PROD")
    ?.equals("true", ignoreCase = true) == true

gradle.taskGraph.whenReady {
    val desktopTasks = allTasks.filter { task ->
        task.project.path == project.path && task.name != "help"
    }
    if (desktopTasks.isNotEmpty()) {
        val missing = buildList {
            if (serverUrl == null) add("VABOTHAM_SERVER_URL")
            if (clerkIssuer == null) add("CLERK_ISSUER")
            if (clerkClientId == null) add("CLERK_CLIENT_ID")
        }
        if (missing.isNotEmpty()) {
            error(
                "Missing required desktop build config: ${missing.joinToString(", ")} " +
                    "(set via Gradle property -P<KEY>=... or environment variable).",
            )
        }
        if (requireProdFlag) {
            require(serverUrl!!.startsWith("https://")) {
                "Production VABOTHAM_SERVER_URL must use https:// when VABOTHAM_REQUIRE_PROD=true"
            }
            require(clerkIssuer!!.startsWith("https://")) {
                "Production CLERK_ISSUER must use https:// when VABOTHAM_REQUIRE_PROD=true"
            }
            if (clerkAccountPortalUrl.isNotEmpty()) {
                require(clerkAccountPortalUrl.startsWith("https://")) {
                    "Production CLERK_ACCOUNT_PORTAL_URL must use https:// when VABOTHAM_REQUIRE_PROD=true"
                }
            }
        }
    }
}

val desktopConfigDir = layout.buildDirectory.dir("generated/desktopConfig/kotlin")

val generateDesktopBuildConfig = tasks.register("generateDesktopBuildConfig") {
    group = "build"
    description = "Generates DesktopBuildConfig.kt from version.properties and required VABOTHAM_*/CLERK_* build config (DEV-C1)."
    val outputDir = desktopConfigDir
    inputs.property("appVersion", appVersionName)
    inputs.property("serverUrl", serverUrl ?: "")
    inputs.property("clerkIssuer", clerkIssuer ?: "")
    inputs.property("clerkClientId", clerkClientId ?: "")
    inputs.property("clerkRedirectUri", clerkRedirectUri)
    inputs.property("clerkAccountPortalUrl", clerkAccountPortalUrl)
    outputs.dir(outputDir)
    doLast {
        val target = outputDir.get().asFile.resolve("com/vabotham/desktop/DesktopBuildConfig.kt")
        target.parentFile.mkdirs()
        target.writeText(
            """
            |package com.vabotham.desktop
            |
            |import com.vabotham.shared.platform.DesktopBuildDefaults
            |
            |internal object DesktopBuildConfig {
            |    const val APP_VERSION: String = ${ktString(appVersionName)}
            |    const val SERVER_URL: String = ${ktString(serverUrl.orEmpty())}
            |    const val CLERK_ISSUER: String = ${ktString(clerkIssuer.orEmpty())}
            |    const val CLERK_CLIENT_ID: String = ${ktString(clerkClientId.orEmpty())}
            |    const val CLERK_REDIRECT_URI: String = ${ktString(clerkRedirectUri)}
            |    const val CLERK_ACCOUNT_PORTAL_URL: String = ${ktString(clerkAccountPortalUrl)}
            |
            |    fun toDesktopDefaults(): DesktopBuildDefaults = DesktopBuildDefaults(
            |        serverUrl = SERVER_URL,
            |        clerkIssuer = CLERK_ISSUER,
            |        clerkClientId = CLERK_CLIENT_ID,
            |        redirectUri = CLERK_REDIRECT_URI,
            |        accountPortalUrl = CLERK_ACCOUNT_PORTAL_URL,
            |    )
            |}
            |""".trimMargin(),
        )
    }
}

sourceSets {
    main {
        kotlin.srcDir(generateDesktopBuildConfig)
    }
}

val appResourcesRoot = layout.buildDirectory.dir("generated/appResources")
val syncAppResources = tasks.register<Sync>("syncAppResources") {
    description = "Stages license and notice files into packaged desktop app resources."
    into(appResourcesRoot)
    from(rootProject.file("LICENSE")) { into("common") }
    from(rootProject.file("NOTICE")) { into("common") }
    from(rootProject.file("tools/licenses/ofl-1.1.txt")) {
        into("common")
        rename { "OFL-1.1.txt" }
    }
    from(rootProject.file("tools/licenses/unicode-3.0.txt")) {
        into("common")
        rename { "UNICODE-3.0.txt" }
    }
}

compose.desktop {
    application {
        mainClass = "com.vabotham.desktop.MainKt"
        jvmArgs += listOf("--enable-native-access=ALL-UNNAMED")
        nativeDistributions {
            targetFormats(TargetFormat.Deb, TargetFormat.Rpm, TargetFormat.Msi, TargetFormat.Exe)
            packageName = "VaboTham"
            packageVersion = appVersionName
            description = "VaboTham Kanban & Focus desktop app"
            vendor = "VaboTham"
            appResourcesRootDir.set(appResourcesRoot)
            licenseFile.set(rootProject.file("packaging/windows/LICENSE.txt"))
            modules("java.net.http", "java.desktop", "java.logging", "java.naming", "java.xml", "jdk.unsupported", "jdk.crypto.ec")
            linux {
                menuGroup = "Office"
                shortcut = true
            }
            windows {
                iconFile.set(project.file("src/main/resources/vabotham.ico"))
                menuGroup = "VaboTham"
                perUserInstall = true
                // Default per-user install dir is %LOCALAPPDATA%\VaboTham; app data lives in %LOCALAPPDATA%\VaboThamData.
                // Do not set installationPath; nested per-user install dirs fail WiX ICE64 in JDK 25 jpackage.
                dirChooser = false
                shortcut = true
                // Stable across releases for MSI upgrades; never change this value.
                upgradeUuid = "201bd254-d8d6-4ce9-be72-0fdd973b8c2a"
            }
        }
    }
}

tasks.matching { it.name == "prepareAppResources" }.configureEach {
    dependsOn(syncAppResources)
}
