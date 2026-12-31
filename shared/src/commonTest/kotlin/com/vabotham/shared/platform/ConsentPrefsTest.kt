package com.vabotham.shared.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConsentPrefsTest {
    @Test
    fun disablingPersistsFalseAndSkipsPermissionRequest() {
        var persisted: Boolean? = null
        var requested = false
        var result: Boolean? = null
        applyNotificationsEnabled(
            enabled = false,
            actions = PlatformActions(
                requestNotificationsPermission = {
                    requested = true
                    it(true)
                },
            ),
            persist = { persisted = it },
        ) { result = it }
        assertEquals(false, persisted)
        assertFalse(requested)
        assertEquals(false, result)
    }

    @Test
    fun enablingPersistsTrueAndReportsRequestGrant() {
        var persisted: Boolean? = null
        var result: Boolean? = null
        applyNotificationsEnabled(
            enabled = true,
            actions = PlatformActions(
                requestNotificationsPermission = { it(true) },
            ),
            persist = { persisted = it },
        ) { result = it }
        assertTrue(persisted == true)
        assertEquals(true, result)
    }

    @Test
    fun deniedPermissionPersistsInactiveAndReportsFalse() {
        var persisted: Boolean? = null
        var result: Boolean? = null
        applyNotificationsEnabled(
            enabled = true,
            actions = PlatformActions(
                requestNotificationsPermission = { it(false) },
            ),
            persist = { persisted = it },
        ) { result = it }
        assertEquals(false, persisted)
        assertEquals(false, result)
    }

    @Test
    fun enableWithoutOsRequestSucceedsImmediately() {
        var persisted: Boolean? = null
        var result: Boolean? = null
        applyNotificationsEnabled(
            enabled = true,
            actions = PlatformActions(requestNotificationsPermission = null),
            persist = { persisted = it },
        ) { result = it }
        assertTrue(persisted == true)
        assertEquals(true, result)
    }

    @Test
    fun consentOwnerBindingPreservesFirstOwnerAndResetsOnAccountChange() {
        val legacy = AppConsentState(promptSeen = true, notificationsEnabled = true)
        val claimed = transitionAppConsentOwner(legacy, "owner-a")
        assertEquals("owner-a", claimed.state.ownerRef)
        assertEquals(true, claimed.state.promptSeen)
        assertEquals(true, claimed.state.notificationsEnabled)
        assertFalse(claimed.ownerChanged)

        val same = transitionAppConsentOwner(claimed.state, "owner-a")
        assertEquals(claimed.state, same.state)
        assertFalse(same.ownerChanged)

        val switched = transitionAppConsentOwner(claimed.state, "owner-b")
        assertEquals("owner-b", switched.state.ownerRef)
        assertFalse(switched.state.promptSeen)
        assertFalse(switched.state.notificationsEnabled)
        assertTrue(switched.ownerChanged)
    }

    @Test
    fun accountOwnerRefIsStableAndAccountSpecific() {
        val first = accountOwnerRef("user_1")
        assertEquals(first, accountOwnerRef("user_1"))
        assertEquals(16, first.length)
        assertTrue(first.all { it in "0123456789abcdef" })
        assertTrue(first != accountOwnerRef("user_2"))
    }
}
