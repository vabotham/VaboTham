@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.vabotham.web

import androidx.compose.ui.window.ComposeViewport
import com.vabotham.shared.data.RemoteApiClient
import com.vabotham.shared.diagnostics.ClientDiagnostics
import com.vabotham.shared.state.BoardController
import org.jetbrains.compose.resources.configureWebResources

internal var activeWebLanguageTag: String = "en"

fun main() {
    ClientDiagnostics.init(WebBuildConfig.APP_VERSION)
    ClientDiagnostics.installUncaughtHandlers()
    val prefs = WebPrefs()
    val initialLanguageTag = prefs.loadLanguageTag()
    val systemLanguageTag = browserLanguageTag()
    activeWebLanguageTag = initialLanguageTag ?: systemLanguageTag
    val auth = WebClerkAuth()
    val hooks = WebPlatformHooks()
    val repository = RemoteApiClient(
        baseUrl = WebBuildConfig.API_BASE_URL,
        tokenProvider = auth,
        clientPlatform = "web",
        appVersion = WebBuildConfig.APP_VERSION,
        acceptLanguageProvider = { activeWebLanguageTag },
        sseTransport = WebFetchSseTransport(),
    )
    val controller = BoardController(repository, hooks)
    val actions = createWebPlatformActions()

    configureWebResources {
        resourcePathMapping { path ->
            val normalized = path.removePrefix("./").removePrefix("/")
            val sep = if ('?' in normalized) "&" else "?"
            "/app/$normalized${sep}v=${WebBuildConfig.RESOURCES_VERSION}"
        }
    }
    ComposeViewport(viewportContainerId = "vabotham-root") {
        WebApp(
            auth = auth,
            controller = controller,
            hooks = hooks,
            prefs = prefs,
            actions = actions,
            initialLanguageTag = initialLanguageTag,
            systemLanguageTag = systemLanguageTag,
        )
    }
}
