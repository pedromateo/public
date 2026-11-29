package com.iptvisor.app.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders

/** Creates the platform-native Ktor [HttpClientEngine] (OkHttp on Android, Darwin on iOS). */
expect fun createDefaultHttpEngine(): HttpClientEngine

/**
 * Factory providing Ktor [HttpClient] instances with timeouts, redirect following,
 * and optional per-playlist `User-Agent` override.
 */
class HttpClientFactory(
    private val engine: HttpClientEngine = createDefaultHttpEngine(),
) {

    val baseClient: HttpClient by lazy { buildClient("") }

    fun clientWithUserAgent(userAgent: String): HttpClient {
        if (userAgent.isBlank()) return baseClient
        return buildClient(userAgent)
    }

    private fun buildClient(userAgent: String): HttpClient =
        HttpClient(engine) {
            followRedirects = true
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000L
                requestTimeoutMillis = 120_000L
                socketTimeoutMillis = 60_000L
            }
            if (userAgent.isNotBlank()) {
                defaultRequest {
                    header(HttpHeaders.UserAgent, userAgent)
                }
            }
        }
}
