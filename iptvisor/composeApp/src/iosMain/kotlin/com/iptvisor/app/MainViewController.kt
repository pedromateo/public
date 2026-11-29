package com.iptvisor.app

import androidx.compose.ui.window.ComposeUIViewController
import com.iptvisor.app.data.local.createIosDatabase
import com.iptvisor.app.di.AppContainer
import com.iptvisor.app.platform.IosFileIO
import com.iptvisor.app.player.IosPlaybackBackend
import com.iptvisor.app.player.PlaybackManager
import platform.UIKit.UIViewController

fun MainViewController(playbackBackend: IosPlaybackBackend): UIViewController {
    val container = AppContainer(
        database = createIosDatabase(),
        fileIO = IosFileIO(),
        playbackManager = PlaybackManager(playbackBackend),
    )
    return ComposeUIViewController {
        IPTVisorRoot(container = container)
    }
}
