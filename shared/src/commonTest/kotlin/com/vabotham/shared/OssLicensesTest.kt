package com.vabotham.shared

import com.vabotham.shared.licenses.OssLicenses
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class OssLicensesTest {
    @Test
    fun generatedClientLicenseListIsCompleteAndResolvable() {
        assertTrue(OssLicenses.components.size >= 100, "expected real client dependency graph")
        assertEquals(6, OssLicenses.licenses.size)
        OssLicenses.licenses.forEach { license ->
            assertTrue(license.name.isNotBlank())
            assertTrue(license.text.length > 500, "license ${license.id} should contain the full text")
        }
        val apache = OssLicenses.license("apache-2.0")
        val mit = OssLicenses.license("mit")
        val bsd = OssLicenses.license("bsd-3-clause")
        val android = OssLicenses.license("android-sdk-license")
        val ofl = OssLicenses.license("ofl-1.1")
        val unicode = OssLicenses.license("unicode-3.0")
        assertNotNull(apache)
        assertNotNull(mit)
        assertNotNull(bsd)
        assertNotNull(android)
        assertNotNull(ofl)
        assertNotNull(unicode)
        assertTrue(apache.text.contains("Apache License"))
        assertTrue(apache.text.contains("Version 2.0, January 2004"))
        assertTrue(apache.text.contains("TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION"))
        assertTrue(mit.text.contains("Permission is hereby granted, free of charge"))
        assertTrue(mit.text.contains("THE SOFTWARE IS PROVIDED \"AS IS\""))
        assertTrue(bsd.text.contains("Redistributions of source code must retain"))
        assertTrue(bsd.text.contains("Neither the name of the copyright holder"))
        assertTrue(android.text.contains("Android Software Development Kit License Agreement"))
        assertTrue(ofl.text.contains("SIL OPEN FONT LICENSE Version 1.1"))
        assertTrue(unicode.text.contains("UNICODE LICENSE V3"))
        assertTrue(unicode.text.contains("COPYRIGHT AND PERMISSION NOTICE"))
        assertEquals("Apache License 2.0", OssLicenses.licenseName("apache-2.0"))
        assertEquals("unknown-license", OssLicenses.licenseName("unknown-license"))

        OssLicenses.components.forEach { component ->
            assertTrue(component.artifact.contains(":"))
            assertTrue(component.version.isNotBlank())
            assertTrue(component.licenseIds.isNotEmpty())
            component.licenseIds.forEach { id ->
                assertTrue(OssLicenses.license(id) != null, "missing license $id for ${component.artifact}")
            }
        }
    }

    @Test
    fun generatorMapsRepresentativeRealPomsToLicenses() {
        fun component(artifact: String) = OssLicenses.components.firstOrNull { it.artifact == artifact }
        assertTrue(component("com.clerk:clerk-android-api")?.licenseIds?.contains("mit") == true)
        assertTrue(component("androidx.activity:activity-compose")?.licenseIds?.contains("apache-2.0") == true)
        assertTrue(component("com.google.android.gms:play-services-auth")?.licenseIds?.contains("android-sdk-license") == true)
        assertTrue(
            component("androidx.datastore:datastore-preferences-external-protobuf")?.licenseIds?.contains("bsd-3-clause") == true,
        )
        assertTrue(component("org.slf4j:slf4j-api")?.licenseIds?.contains("mit") == true)
        assertTrue(component("org.jetbrains.compose.ui:ui-desktop") != null)
        assertTrue(component("org.jetbrains.compose.ui:ui-desktop")?.projectUrl?.isNotBlank() == true)
        assertTrue(component("fonts:noto-sans-thai")?.licenseIds?.contains("ofl-1.1") == true)
        assertTrue(component("fonts:noto-sans-bengali")?.licenseIds?.contains("ofl-1.1") == true)
        assertTrue(component("fonts:noto-sans-devanagari")?.licenseIds?.contains("ofl-1.1") == true)
        assertTrue(component("fonts:noto-sans-thai")?.desktopOnly == true)
        assertTrue(component("fonts:noto-sans-thai")?.androidOnly == false)
        assertTrue(component("fonts:noto-sans-thai")?.version?.contains("1:2026.12.01-1") == true)
        assertTrue(component("unicode:emoji-test+cldr-annotations")?.licenseIds?.contains("unicode-3.0") == true)
        assertTrue(component("com.clerk:clerk-android-api")?.desktopOnly == false)
        assertTrue(component("com.clerk:clerk-android-api")?.androidOnly == true)
        assertTrue(component("org.jetbrains.compose.ui:ui-desktop")?.desktopOnly == true)
        assertTrue(component("org.jetbrains.compose.ui:ui-desktop")?.androidOnly == false)
        assertTrue(component("androidx.activity:activity-compose")?.androidOnly == true)
        assertTrue(component("org.slf4j:slf4j-api")?.let { !it.desktopOnly && !it.androidOnly } == true)
        assertTrue(OssLicenses.components.none { it.desktopOnly && it.androidOnly })
        assertFalse(OssLicenses.components.any { it.artifact.startsWith("org.flywaydb:") })
        val jna = requireNotNull(component("net.java.dev.jna:jna"))
        val jnaPlatform = requireNotNull(component("net.java.dev.jna:jna-platform"))
        assertEquals(listOf("apache-2.0"), jna.licenseIds)
        assertEquals(listOf("apache-2.0"), jnaPlatform.licenseIds)
        assertEquals("5.19.1", jna.version)
        assertEquals("5.19.1", jnaPlatform.version)
        assertTrue(jna.desktopOnly)
        assertTrue(jnaPlatform.desktopOnly)

        val rendererM3 = requireNotNull(component("com.mikepenz:multiplatform-markdown-renderer-m3"))
        val rendererM3Jvm = requireNotNull(component("com.mikepenz:multiplatform-markdown-renderer-m3-jvm"))
        val rendererM3Android = requireNotNull(component("com.mikepenz:multiplatform-markdown-renderer-m3-android"))
        val rendererCore = requireNotNull(component("com.mikepenz:multiplatform-markdown-renderer"))
        val jetbrainsMarkdown = requireNotNull(component("org.jetbrains:markdown"))
        val immutableCollections = requireNotNull(component("org.jetbrains.kotlinx:kotlinx-collections-immutable"))
        listOf(
            rendererM3,
            rendererM3Jvm,
            rendererM3Android,
            rendererCore,
            jetbrainsMarkdown,
            immutableCollections,
        ).forEach { component ->
            assertEquals(listOf("apache-2.0"), component.licenseIds, component.artifact)
            assertTrue(!component.projectUrl.isNullOrBlank(), component.artifact)
        }
        assertEquals("0.47.0", rendererM3.version)
        assertEquals("0.47.0", rendererM3Jvm.version)
        assertEquals("0.47.0", rendererM3Android.version)
        assertEquals("0.47.0", rendererCore.version)
        assertEquals("0.7.18", jetbrainsMarkdown.version)
        assertEquals("0.5.2", immutableCollections.version)
        assertTrue(rendererM3Jvm.desktopOnly && !rendererM3Jvm.androidOnly)
        assertTrue(rendererM3Android.androidOnly && !rendererM3Android.desktopOnly)
        assertTrue(!jetbrainsMarkdown.desktopOnly && !jetbrainsMarkdown.androidOnly)
    }
}
