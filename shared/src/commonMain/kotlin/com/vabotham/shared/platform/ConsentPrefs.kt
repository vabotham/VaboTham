package com.vabotham.shared.platform

expect fun appConsentPromptSeen(): Boolean
expect fun markAppConsentPromptSeen()
expect fun appNotificationsEnabled(): Boolean
expect fun setAppNotificationsEnabled(enabled: Boolean)
internal expect fun bindAppConsentOwnerByRef(ownerRef: String): Boolean

internal data class AppConsentState(
    val ownerRef: String? = null,
    val promptSeen: Boolean = false,
    val notificationsEnabled: Boolean = false,
)

internal data class AppConsentOwnerTransition(
    val state: AppConsentState,
    val ownerChanged: Boolean,
)

/** Binds consent state to the signed-in account; switching owners resets account-scoped choices. */
internal fun transitionAppConsentOwner(current: AppConsentState, ownerRef: String): AppConsentOwnerTransition =
    when (current.ownerRef) {
        null -> AppConsentOwnerTransition(current.copy(ownerRef = ownerRef), ownerChanged = false)
        ownerRef -> AppConsentOwnerTransition(current, ownerChanged = false)
        else -> AppConsentOwnerTransition(AppConsentState(ownerRef = ownerRef), ownerChanged = true)
    }

internal fun accountOwnerRef(userId: String): String {
    var hash = 1469598103934665603uL
    for (b in userId.encodeToByteArray()) {
        hash = hash xor b.toUByte().toULong()
        hash *= 1099511628211uL
    }
    return hash.toString(16).padStart(16, '0')
}

/** Must be called when a signed-in account is bound so consent/prompt state is account-scoped. */
fun bindAppConsentOwner(userId: String): Boolean = bindAppConsentOwnerByRef(accountOwnerRef(userId))

fun notificationsEffectivelyEnabled(actions: PlatformActions): Boolean =
    appNotificationsEnabled() && actions.notificationsPermissionGranted()

fun applyNotificationsEnabled(
    enabled: Boolean,
    actions: PlatformActions,
    persist: (Boolean) -> Unit = ::setAppNotificationsEnabled,
    onResult: (Boolean) -> Unit,
) {
    if (!enabled) {
        persist(false)
        onResult(false)
        return
    }
    val request = actions.requestNotificationsPermission
    if (request == null) {
        persist(true)
        onResult(true)
    } else {
        request { granted ->
            persist(granted)
            onResult(granted)
        }
    }
}
