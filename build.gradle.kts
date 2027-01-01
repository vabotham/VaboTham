import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedArtifactResult
import org.gradle.maven.MavenModule
import org.gradle.maven.MavenPomArtifact
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

buildscript {
    configurations.configureEach {
        resolutionStrategy {
            // Security overrides: keep transitive build-plugin dependencies on patched
            // releases with zero known critical/high OSV advisories.
            force(
                "com.google.guava:guava:33.8.0-jre",
                "org.apache.commons:commons-lang3:3.22.0",
                "org.bitbucket.b_c:jose4j:0.9.7",
                "org.bouncycastle:bcprov-jdk18on:1.87",
                "org.bouncycastle:bcpkix-jdk18on:1.87",
                "org.jdom:jdom2:2.0.6.1",
                "net.java.dev.jna:jna:5.19.1",
                "net.java.dev.jna:jna-platform:5.19.1",
            )
        }
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.multiplatform.library) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.compose.multiplatform) apply false
}

allprojects {
    configurations.configureEach {
        resolutionStrategy {
            // Pin JNA explicitly (desktop Windows Credential Manager/SystemParametersInfo);
            // never inherit older transitive 5.6/5.9 copies from plugins/dependencies.
            force(
                "net.java.dev.jna:jna:5.19.1",
                "net.java.dev.jna:jna-platform:5.19.1",
            )
        }
    }
}

// Security override: keep transitive Wasm NPM dependencies (Ktor client `ws`) patched against
// high-severity Dependabot advisories (`ws` < 8.23.0).
plugins.withType(org.jetbrains.kotlin.gradle.targets.wasm.yarn.WasmYarnPlugin::class.java) {
    extensions.configure(org.jetbrains.kotlin.gradle.targets.wasm.yarn.WasmYarnRootExtension::class.java) {
        resolution("ws", ">=8.23.0")
    }
}

run {
    val versionPropsFile = rootProject.file("version.properties")
    require(versionPropsFile.isFile) {
        "Missing required version.properties at ${versionPropsFile.absolutePath}"
    }
    val props = java.util.Properties().apply {
        versionPropsFile.inputStream().use { load(it) }
    }
    fun configOverrideOrProp(envKey: String, propKey: String): String =
        (project.findProperty(envKey) as String?)?.trim()?.takeIf { it.isNotEmpty() }
            ?: System.getenv(envKey)?.trim()?.takeIf { it.isNotEmpty() }
            ?: props.getProperty(propKey)?.trim()?.takeIf { it.isNotEmpty() }
            ?: error("Missing required $propKey in version.properties (or $envKey override).")

    val versionName = configOverrideOrProp("VABOTHAM_VERSION_NAME", "VERSION_NAME")
    require(Regex("^(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)$").matches(versionName)) {
        "Invalid VERSION_NAME '$versionName': expected SemVer MAJOR.MINOR.PATCH (e.g. 0.1.14)."
    }
    val versionCodeRaw = configOverrideOrProp("VABOTHAM_ANDROID_VERSION_CODE", "ANDROID_VERSION_CODE")
    val versionCode = versionCodeRaw.toIntOrNull()?.takeIf { it > 0 }
        ?: error("Invalid ANDROID_VERSION_CODE '$versionCodeRaw': expected positive integer.")

    extra["vabothamVersionName"] = versionName
    extra["vabothamAndroidVersionCode"] = versionCode
}

// Resolves the real dependency graph (BOM-managed versions, transitives, Gradle plugins) for the
// OSV security scan in CI. Output: build/resolved-dependencies.txt (group:artifact:version lines).
tasks.register("dumpResolvedDependencies") {
    val outputFile = layout.buildDirectory.file("resolved-dependencies.txt")
    doLast {
        val coordinates = sortedSetOf<String>()
        fun addConfiguration(
            projectPath: String,
            configName: String,
            config: org.gradle.api.artifacts.Configuration?,
            required: Boolean,
        ): Int {
            if (config == null) {
                if (required) {
                    throw GradleException("Missing required configuration $projectPath:$configName")
                }
                return 0
            }
            var count = 0
            try {
                config.incoming.resolutionResult.allComponents.forEach { component ->
                    val id = component.id
                    if (id is org.gradle.api.artifacts.component.ModuleComponentIdentifier) {
                        val group = id.group
                        val name = id.module
                        val version = id.version
                        if (group.isNotEmpty() && name.isNotEmpty() && version.isNotEmpty()) {
                            coordinates += "$group:$name:$version"
                            count++
                        }
                    }
                }
            } catch (e: Exception) {
                throw GradleException(
                    "Failed to resolve $projectPath:$configName for security scan: ${e.message}",
                    e,
                )
            }
            if (required && count == 0) {
                throw GradleException(
                    "Resolved configuration $projectPath:$configName produced no Maven coordinates",
                )
            }
            return count
        }
        rootProject.allprojects.forEach { p ->
            p.buildscript.configurations.findByName("classpath")?.let {
                addConfiguration(p.path, "classpath", it, required = false)
            }
        }
        val selected = mapOf(
            ":server" to listOf("runtimeClasspath", "testRuntimeClasspath"),
            ":core" to listOf("jvmRuntimeClasspath", "jvmTestRuntimeClasspath", "androidRuntimeClasspath"),
            ":shared" to listOf("desktopRuntimeClasspath", "desktopTestRuntimeClasspath", "androidRuntimeClasspath"),
            ":app:androidApp" to listOf("releaseRuntimeClasspath"),
            ":app:desktopApp" to listOf("runtimeClasspath", "testRuntimeClasspath"),
        )
        selected.forEach { (projectPath, configNames) ->
            val target = project(projectPath)
            configNames.forEach { name ->
                val config = target.configurations.findByName(name)
                if (config == null) {
                    throw GradleException("Missing required configuration $projectPath:$name")
                }
                addConfiguration(projectPath, name, config, required = true)
            }
        }
        if (coordinates.size < 100) {
            throw GradleException("Resolved dependency graph is unexpectedly small: ${coordinates.size} coordinates")
        }
        val out = outputFile.get().asFile
        out.parentFile.mkdirs()
        out.writeText(coordinates.joinToString("\n", postfix = "\n"))
        println("Wrote ${coordinates.size} resolved Maven coordinates to ${out.relativeTo(rootDir)}")
    }
}


// Generates the in-app OSS license list from the real desktop + Android client runtime graphs.
// Fails the build if a dependency's POM license cannot be mapped to a bundled canonical text.
// Metadata + license text are computed during configuration and passed to a cacheable task so
// compilation reuses the generated file when dependencies and license texts are unchanged.
@CacheableTask
abstract class GenerateOssLicensesTask : DefaultTask() {
    @get:Input
    abstract val generatedSource: Property<String>

    @get:OutputFile
    abstract val outputFile: RegularFileProperty

    @TaskAction
    fun writeGeneratedSource() {
        val target = outputFile.get().asFile
        target.parentFile.mkdirs()
        target.writeText(generatedSource.get(), Charsets.UTF_8)
        println("Generated OSS licenses -> $target")
    }
}

fun buildOssLicensesSource(): String {
    data class LicenseDef(val id: String, val name: String, val file: String)
    data class ComponentInfo(
        val name: String,
        val artifact: String,
        val version: String,
        val coord: String,
        val licenseIds: List<String>,
        val projectUrl: String?,
        val desktopOnly: Boolean = false,
        val androidOnly: Boolean = false,
    )
    data class PomInfo(
        val name: String?,
        val url: String?,
        val licenses: List<Pair<String, String>>,
        val parent: String?,
    )

    val licenseDefs = listOf(
        LicenseDef("apache-2.0", "Apache License 2.0", "tools/licenses/apache-2.0.txt"),
        LicenseDef("mit", "MIT License", "tools/licenses/mit.txt"),
        LicenseDef("bsd-3-clause", "BSD 3-Clause License", "tools/licenses/bsd-3-clause.txt"),
        LicenseDef(
            "android-sdk-license",
            "Android Software Development Kit License",
            "tools/licenses/android-sdk-license.txt",
        ),
        LicenseDef("ofl-1.1", "SIL Open Font License 1.1", "tools/licenses/ofl-1.1.txt"),
        LicenseDef("unicode-3.0", "Unicode License V3", "tools/licenses/unicode-3.0.txt"),
    )
    val defsById = licenseDefs.associateBy { it.id }

    fun classifyLicense(coord: String, name: String, url: String): String {
        val group = coord.substringBefore(':')
        // JNA's POM declares LGPL-2.1-or-later and Apache-2.0; elect Apache-2.0 explicitly.
        if (group == "net.java.dev.jna") return "apache-2.0"
        val lower = "$name $url".lowercase()
        val apache2 = (lower.contains("apache") &&
            Regex("(?:^|[^a-z0-9])2(?:\\.0)?(?:[^a-z0-9]|$)").containsMatchIn(lower) &&
            !lower.contains("1.1")) ||
            lower.contains("apache.org/licenses/license-2.0")
        val ofl = lower.contains("open font license") ||
            lower.contains("openfontlicense") ||
            Regex("\\bofl(?:[- ]?1(?:\\.1)?)?\\b").containsMatchIn(lower)
        return when {
            lower.contains("android software development kit") ||
                lower.contains("developer.android.com/studio/terms") -> "android-sdk-license"
            apache2 -> "apache-2.0"
            lower.contains("bsd-3-clause") || lower.contains("bsd 3-clause") ||
                lower.contains("bsd-3") -> "bsd-3-clause"
            Regex("\\bmit\\b").containsMatchIn(lower) -> "mit"
            ofl -> "ofl-1.1"
            else -> throw GradleException("Unmapped license for POM metadata: name='$name' url='$url'")
        }
    }

    fun childText(parent: Element, tag: String): String? {
        val nodes = parent.childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node is Element && node.tagName == tag) {
                return node.textContent?.trim()?.takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    fun parsePom(file: java.io.File): PomInfo {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isXIncludeAware = false
            isExpandEntityReferences = false
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        }
        val doc = factory.newDocumentBuilder().parse(file)
        val root = doc.documentElement
        val licenses = mutableListOf<Pair<String, String>>()
        val licensesEl = root.childNodes.let { nodes ->
            (0 until nodes.length).map { nodes.item(it) }
                .firstOrNull { it is Element && it.tagName == "licenses" } as? Element
        }
        if (licensesEl != null) {
            val licenseNodes = licensesEl.childNodes
            for (i in 0 until licenseNodes.length) {
                val node = licenseNodes.item(i)
                if (node is Element && node.tagName == "license") {
                    val name = childText(node, "name").orEmpty()
                    val url = childText(node, "url").orEmpty()
                    if (name.isNotBlank() || url.isNotBlank()) licenses += name to url
                }
            }
        }
        val parentEl = root.childNodes.let { nodes ->
            (0 until nodes.length).map { nodes.item(it) }
                .firstOrNull { it is Element && it.tagName == "parent" } as? Element
        }
        val parent = parentEl?.let { el ->
            val g = childText(el, "groupId")
            val a = childText(el, "artifactId")
            val v = childText(el, "version")
            if (!g.isNullOrBlank() && !a.isNullOrBlank() && !v.isNullOrBlank()) "$g:$a:$v" else null
        }
        return PomInfo(
            name = childText(root, "name"),
            url = childText(root, "url"),
            licenses = licenses,
            parent = parent,
        )
    }

    fun queryPoms(coords: Collection<String>): Map<String, java.io.File> {
        if (coords.isEmpty()) return emptyMap()
        val query = dependencies.createArtifactResolutionQuery()
        coords.forEach { coord ->
            val parts = coord.split(':')
            if (parts.size == 3) query.forModule(parts[0], parts[1], parts[2])
        }
        val result = query
            .withArtifacts(MavenModule::class.java, MavenPomArtifact::class.java)
            .execute()
        val found = mutableMapOf<String, java.io.File>()
        result.resolvedComponents.forEach { component ->
            val id = component.id
            if (id is ModuleComponentIdentifier) {
                val coord = "${id.group}:${id.module}:${id.version}"
                component.getArtifacts(MavenPomArtifact::class.java).forEach { artifact ->
                    if (artifact is ResolvedArtifactResult) found[coord] = artifact.file
                }
            }
        }
        return found
    }

    fun collectCoordinates(path: String, configName: String): Set<String> {
        val result = linkedSetOf<String>()
        val cfg = project(path).configurations.getByName(configName)
        cfg.incoming.resolutionResult.allComponents.forEach { component ->
            val id = component.id
            if (id is ModuleComponentIdentifier) {
                result += "${id.group}:${id.module}:${id.version}"
            }
        }
        return result
    }
    val desktopCoordinates = collectCoordinates(":app:desktopApp", "runtimeClasspath")
    val androidCoordinates = collectCoordinates(":app:androidApp", "releaseRuntimeClasspath")
    val coordinates = linkedSetOf<String>().apply {
        addAll(desktopCoordinates)
        addAll(androidCoordinates)
    }
    if (coordinates.size < 50) {
        throw GradleException("Unexpectedly small client dependency graph: ${coordinates.size}")
    }

    val pomFiles = queryPoms(coordinates).toMutableMap()
    val parsedCache = mutableMapOf<String, PomInfo>()
    fun infoFor(coord: String, depth: Int = 0): PomInfo? {
        parsedCache[coord]?.let { return it }
        if (depth > 8) return null
        var file = pomFiles[coord]
        if (file == null) {
            file = queryPoms(listOf(coord))[coord]
            if (file != null) pomFiles[coord] = file
        }
        if (file == null) return null
        val parsed = parsePom(file)
        val resolved = if (parsed.licenses.isEmpty() && parsed.parent != null) {
            val parent = infoFor(parsed.parent, depth + 1)
            parsed.copy(licenses = parent?.licenses.orEmpty())
        } else {
            parsed
        }
        parsedCache[coord] = resolved
        return resolved
    }

    val notoFontVersion = "noto-fonts 1:2026.12.01-1"
    val components = (coordinates.map { coord ->
        val (group, module, version) = coord.split(':').let { Triple(it[0], it[1], it[2]) }
        val info = infoFor(coord)
            ?: throw GradleException("Missing POM for resolved client dependency $coord")
        val licenseIds = info.licenses.map { (licenseName, licenseUrl) ->
            classifyLicense(coord, licenseName, licenseUrl)
        }.distinct()
        val effectiveLicenses = if (licenseIds.isEmpty()) {
            throw GradleException("No license metadata found for resolved client dependency $coord")
        } else {
            licenseIds
        }
        val inDesktop = coord in desktopCoordinates
        val inAndroid = coord in androidCoordinates
        ComponentInfo(
            name = info.name?.trim()?.takeIf { it.isNotEmpty() } ?: "$group:$module",
            artifact = "$group:$module",
            version = version,
            coord = coord,
            licenseIds = effectiveLicenses,
            projectUrl = info.url?.trim()?.takeIf { it.isNotEmpty() },
            desktopOnly = inDesktop && !inAndroid,
            androidOnly = inAndroid && !inDesktop,
        )
    } + listOf(
        ComponentInfo(
            name = "Noto Sans Thai (bundled desktop fallback)",
            artifact = "fonts:noto-sans-thai",
            version = notoFontVersion,
            coord = "fonts:noto-sans-thai",
            licenseIds = listOf("ofl-1.1"),
            projectUrl = "https://github.com/notofonts/noto-fonts",
            desktopOnly = true,
        ),
        ComponentInfo(
            name = "Noto Sans Bengali (bundled desktop fallback)",
            artifact = "fonts:noto-sans-bengali",
            version = notoFontVersion,
            coord = "fonts:noto-sans-bengali",
            licenseIds = listOf("ofl-1.1"),
            projectUrl = "https://github.com/notofonts/noto-fonts",
            desktopOnly = true,
        ),
        ComponentInfo(
            name = "Noto Sans Devanagari (bundled desktop fallback)",
            artifact = "fonts:noto-sans-devanagari",
            version = notoFontVersion,
            coord = "fonts:noto-sans-devanagari",
            licenseIds = listOf("ofl-1.1"),
            projectUrl = "https://github.com/notofonts/noto-fonts",
            desktopOnly = true,
        ),
        ComponentInfo(
            name = "Unicode Emoji Data & CLDR English Annotations (EmojiCatalog)",
            artifact = "unicode:emoji-test+cldr-annotations",
            version = "Unicode 18.0 / CLDR",
            coord = "unicode:emoji-test+cldr-annotations",
            licenseIds = listOf("unicode-3.0"),
            projectUrl = "https://www.unicode.org/license.txt",
        ),
    )).sortedWith(compareBy({ it.name.lowercase() }, { it.artifact }, { it.version }))

    if (defsById.size != licenseDefs.size) throw GradleException("Duplicate license ids")
    val usedLicenseIds = components.flatMap { it.licenseIds }.toSet()
    val licenseTexts = licenseDefs.associate { def ->
        val file = rootProject.file(def.file)
        if (!file.isFile) throw GradleException("Missing canonical license text: ${def.file}")
        def.id to file.readText(Charsets.UTF_8)
    }

    fun kstr(value: String): String = buildString {
        append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '$' -> append("\\$")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
            }
        }
        append('"')
    }

    val out = StringBuilder()
    out.appendLine("package com.vabotham.shared.licenses")
    out.appendLine()
    out.appendLine("/** Generated by the root Gradle task `generateOssLicenses`; do not edit by hand. */")
    out.appendLine("data class OssLicense(val id: String, val name: String, val text: String)")
    out.appendLine(
        "data class OssComponent(val name: String, val artifact: String, val version: String, val licenseIds: List<String>, val projectUrl: String? = null, val desktopOnly: Boolean = false, val androidOnly: Boolean = false)",
    )
    out.appendLine()
    val usedLicenseDefs = licenseDefs.filter { it.id in usedLicenseIds }
    usedLicenseDefs.forEachIndexed { idx, def ->
        val text = licenseTexts[def.id].orEmpty()
        out.appendLine("internal object OssLicenseText$idx {")
        out.appendLine("    val text: String = ${kstr(text)}")
        out.appendLine("}")
        out.appendLine()
    }
    val componentChunks = components.chunked(40)
    componentChunks.forEachIndexed { idx, chunk ->
        out.appendLine("internal object OssComponentChunk$idx {")
        out.appendLine("    val items: List<OssComponent> = listOf(")
        chunk.forEach { c ->
            val ids = c.licenseIds.joinToString(", ") { kstr(it) }
            val url = c.projectUrl?.let { kstr(it) } ?: "null"
            out.appendLine(
                "        OssComponent(${kstr(c.name)}, ${kstr(c.artifact)}, ${kstr(c.version)}, listOf($ids), $url, ${c.desktopOnly}, ${c.androidOnly}),",
            )
        }
        out.appendLine("    )")
        out.appendLine("}")
        out.appendLine()
    }
    out.appendLine("object OssLicenses {")
    out.appendLine("    val licenses: List<OssLicense> by lazy {")
    out.appendLine("        listOf(")
    usedLicenseDefs.forEachIndexed { idx, def ->
        out.appendLine("            OssLicense(${kstr(def.id)}, ${kstr(def.name)}, OssLicenseText$idx.text),")
    }
    out.appendLine("        )")
    out.appendLine("    }")
    out.appendLine()
    out.appendLine("    val components: List<OssComponent> by lazy {")
    out.appendLine("        buildList {")
    componentChunks.indices.forEach { idx ->
        out.appendLine("            addAll(OssComponentChunk$idx.items)")
    }
    out.appendLine("        }")
    out.appendLine("    }")
    out.appendLine()
    out.appendLine("    private val licenseNames: Map<String, String> by lazy {")
    out.appendLine("        mapOf(")
    licenseDefs.forEach { def ->
        out.appendLine("            ${kstr(def.id)} to ${kstr(def.name)},")
    }
    out.appendLine("        )")
    out.appendLine("    }")
    out.appendLine()
    out.appendLine("    fun license(id: String): OssLicense? = licenses.firstOrNull { it.id == id }")
    out.appendLine("    fun licenseName(id: String): String = licenseNames[id] ?: id")
    out.appendLine("}")
    return out.toString()
}

val sharedProject = project(":shared")
val ossLicensesOutputFile = sharedProject.layout.buildDirectory.file(
    "generated/ossLicenses/kotlin/com/vabotham/shared/licenses/OssLicenses.kt",
)
val generateOssLicensesTask = tasks.register<GenerateOssLicensesTask>("generateOssLicenses") {
    group = "build"
    description = "Generates shared OssLicenses.kt from the real client dependency graph and canonical license texts."
    inputs.files(fileTree("tools/licenses"))
    outputFile.set(ossLicensesOutputFile)
}

gradle.projectsEvaluated {
    generateOssLicensesTask.configure {
        generatedSource.set(buildOssLicensesSource())
    }
}
