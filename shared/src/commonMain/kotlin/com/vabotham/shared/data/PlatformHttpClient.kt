package com.vabotham.shared.data

import io.ktor.client.HttpClient

expect fun createPlatformHttpClient(streaming: Boolean): HttpClient
