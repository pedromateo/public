package com.iptvisor.app.di

import androidx.compose.runtime.staticCompositionLocalOf
import com.iptvisor.app.data.local.AppDatabase
import com.iptvisor.app.data.remote.HttpClientFactory
import com.iptvisor.app.data.remote.M3uStreamingParser
import com.iptvisor.app.data.remote.XtreamStreamingClient
import com.iptvisor.app.data.repository.PlaylistRepository
import com.iptvisor.app.platform.PlatformFileIO
import com.iptvisor.app.player.PlaybackManager

/**
 * Application-scoped dependency container shared across Android and iOS.
 */
class AppContainer(
    val database: AppDatabase,
    val fileIO: PlatformFileIO,
    val playbackManager: PlaybackManager,
) {
    val httpClientFactory: HttpClientFactory by lazy { HttpClientFactory() }

    val repository: PlaylistRepository by lazy {
        PlaylistRepository(
            fileIO = fileIO,
            database = database,
            m3uParser = M3uStreamingParser(httpClientFactory),
            xtreamClient = XtreamStreamingClient(httpClientFactory),
        )
    }
}

val LocalAppContainer = staticCompositionLocalOf<AppContainer> {
    error("AppContainer not provided in CompositionLocal")
}
