import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

fun optionalConfig(key: String): String? =
    (project.findProperty(key) as String?)?.trim()?.takeIf { it.isNotEmpty() }
        ?: System.getenv(key)?.trim()?.takeIf { it.isNotEmpty() }

fun javaString(value: String): String =
    "\"" + value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\r", "\\r")
        .replace("\n", "\\n") + "\""

val appVersionName = rootProject.extra["vabothamVersionName"] as String
val appVersionCode = rootProject.extra["vabothamAndroidVersionCode"] as Int

val storeFilePath = optionalConfig("VABOTHAM_ANDROID_STORE_FILE")
val storePasswordVal = optionalConfig("VABOTHAM_ANDROID_STORE_PASSWORD")
val keyAliasVal = optionalConfig("VABOTHAM_ANDROID_KEY_ALIAS")
val keyPasswordVal = optionalConfig("VABOTHAM_ANDROID_KEY_PASSWORD")
val allowUnsignedRelease = optionalConfig("VABOTHAM_ALLOW_UNSIGNED_RELEASE")
    ?.equals("true", ignoreCase = true) == true
val signingInputs = listOf(storeFilePath, storePasswordVal, keyAliasVal, keyPasswordVal)
val hasAnySigningInput = signingInputs.any { it != null }
val hasAllSigningInputs = signingInputs.all { it != null }

android {
    namespace = "com.vabotham.app"
    compileSdk {
        version = release(libs.versions.androidCompileSdk.get().toInt()) {
            minorApiLevel = libs.versions.androidCompileSdkMinor.get().toInt()
        }
    }

    defaultConfig {
        applicationId = "com.vabotham.app"
        minSdk = libs.versions.androidMinSdk.get().toInt()
        targetSdk = libs.versions.androidTargetSdk.get().toInt()
        versionCode = appVersionCode
        versionName = appVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Required public client config — NO hardcoded fallbacks (DEV-C1: fail loudly if unset).
        // Validated strictly whenever any :app:androidApp task runs so server/desktop-only
        // builds (e.g. server/Dockerfile :server:installDist) do not require Android keys.
        val clerkPk = optionalConfig("VABOTHAM_CLERK_PUBLISHABLE_KEY")
        val apiBaseUrl = optionalConfig("VABOTHAM_API_BASE_URL")?.trimEnd('/')
        val accountPortalUrl = optionalConfig("VABOTHAM_ACCOUNT_PORTAL_URL")?.trimEnd('/')
        val requireProdFlag = optionalConfig("VABOTHAM_REQUIRE_PROD")
            ?.trim()
            ?.equals("true", ignoreCase = true) == true

        gradle.taskGraph.whenReady {
            val androidTasks = allTasks.filter { task ->
                task.project.path == project.path && task.name != "help"
            }
            if (androidTasks.isNotEmpty()) {
                val missing = buildList {
                    if (clerkPk == null) add("VABOTHAM_CLERK_PUBLISHABLE_KEY")
                    if (apiBaseUrl == null) add("VABOTHAM_API_BASE_URL")
                    if (accountPortalUrl == null) add("VABOTHAM_ACCOUNT_PORTAL_URL")
                }
                if (missing.isNotEmpty()) {
                    error("Missing required config: ${missing.joinToString(", ")} (set via Gradle property -P<KEY>=... or environment variable).")
                }
                val isReleaseTask = androidTasks.any { task ->
                    task.name.matches(Regex("^(assemble|bundle|package|sign|minify|lintVital).*Release.*$"))
                }
                if (requireProdFlag || isReleaseTask) {
                    require(apiBaseUrl!!.startsWith("https://")) {
                        "Production API_BASE_URL must use https:// (VABOTHAM_REQUIRE_PROD=true or release build)"
                    }
                    require(accountPortalUrl!!.startsWith("https://")) {
                        "Production ACCOUNT_PORTAL_URL must use https:// (VABOTHAM_REQUIRE_PROD=true or release build)"
                    }
                    require(clerkPk!!.startsWith("pk_live_")) {
                        "Production CLERK_PUBLISHABLE_KEY must start with pk_live_ (VABOTHAM_REQUIRE_PROD=true or release build)"
                    }
                }
                if (hasAnySigningInput || (isReleaseTask && !allowUnsignedRelease)) {
                    val missingSigning = buildList {
                        if (storeFilePath == null) add("VABOTHAM_ANDROID_STORE_FILE")
                        if (storePasswordVal == null) add("VABOTHAM_ANDROID_STORE_PASSWORD")
                        if (keyAliasVal == null) add("VABOTHAM_ANDROID_KEY_ALIAS")
                        if (keyPasswordVal == null) add("VABOTHAM_ANDROID_KEY_PASSWORD")
                    }
                    if (missingSigning.isNotEmpty()) {
                        error(
                            "Missing required Android release signing config: ${missingSigning.joinToString(", ")} " +
                                "(set via -P<KEY>=... or environment variable; pass -PVABOTHAM_ALLOW_UNSIGNED_RELEASE=true only for unsigned local ProGuard checks).",
                        )
                    }
                    val resolvedStoreFile = rootProject.file(storeFilePath!!)
                    require(resolvedStoreFile.isFile) {
                        "Android release keystore file does not exist: ${resolvedStoreFile.absolutePath}"
                    }
                }
            }
        }
        buildConfigField("String", "CLERK_PUBLISHABLE_KEY", javaString(clerkPk.orEmpty()))
        buildConfigField("String", "API_BASE_URL", javaString(apiBaseUrl.orEmpty()))
        buildConfigField("String", "ACCOUNT_PORTAL_URL", javaString(accountPortalUrl.orEmpty()))
    }

    if (hasAllSigningInputs) {
        signingConfigs {
            create("release") {
                storeFile = rootProject.file(storeFilePath!!)
                storePassword = storePasswordVal
                keyAlias = keyAliasVal
                keyPassword = keyPasswordVal
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasAllSigningInputs) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.clerk.android.ui)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.client.core)

    testImplementation(libs.junit)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
