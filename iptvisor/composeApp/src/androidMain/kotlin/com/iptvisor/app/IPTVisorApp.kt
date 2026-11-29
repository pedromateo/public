package com.iptvisor.app

import android.app.Application
import com.iptvisor.app.data.local.createAndroidDatabase
import com.iptvisor.app.di.AppContainer
import com.iptvisor.app.platform.AndroidFileIO
import com.iptvisor.app.player.PlaybackManager

/**
 * Android application entry point initializing the shared [AppContainer].
 */
class IPTVisorApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(
            database = createAndroidDatabase(this),
            fileIO = AndroidFileIO(this),
            playbackManager = PlaybackManager(this),
        )
    }
}
