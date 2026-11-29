@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.iptvisor.app.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.interop.UIKitView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIView

/**
 * Bridge implemented in Swift (`IosHybridPlayerBackend`) combining:
 * - `AVPlayer` (HLS/MP4, native AirPlay, Picture-in-Picture)
 * - `MobileVLCKit` (MPEG-TS `.ts`, MKV, AVI, and fallback for any stream AVPlayer cannot open)
 */
interface IosPlaybackBackend {
    fun videoContainerView(): UIView
    fun airPlayButtonView(): UIView
    fun setCallbacks(
        onPlayingChanged: (Boolean) -> Unit,
        onBufferingChanged: (Boolean) -> Unit,
        onError: (String?) -> Unit,
        onPositionChanged: (Long, Long) -> Unit,
        onPipChanged: (Boolean) -> Unit,
        onAirPlayChanged: (Boolean) -> Unit,
        onTracksChanged: (List<TrackOption>, List<TrackOption>) -> Unit,
    )

    fun play(url: String, title: String, userAgent: String, isLive: Boolean)
    fun retry()
    fun togglePlayPause()
    fun seekTo(positionMs: Long)
    fun selectAudioTrack(trackId: String)
    fun selectSubtitleTrack(trackId: String?)
    fun refreshTracks()
    fun enterPip()
    fun canEnterPip(): Boolean
    fun stop()
    fun releasePlayer()
}

actual class PlaybackManager(
    internal val backend: IosPlaybackBackend,
) {
    private val _isCastingFlow = MutableStateFlow(false)
    actual val isCastingFlow: StateFlow<Boolean> = _isCastingFlow.asStateFlow()

    private val _isPlayingFlow = MutableStateFlow(false)
    actual val isPlayingFlow: StateFlow<Boolean> = _isPlayingFlow.asStateFlow()

    private val _isBufferingFlow = MutableStateFlow(false)
    actual val isBufferingFlow: StateFlow<Boolean> = _isBufferingFlow.asStateFlow()

    private val _errorFlow = MutableStateFlow<String?>(null)
    actual val errorFlow: StateFlow<String?> = _errorFlow.asStateFlow()

    private val _positionMsFlow = MutableStateFlow(0L)
    actual val positionMsFlow: StateFlow<Long> = _positionMsFlow.asStateFlow()

    private val _durationMsFlow = MutableStateFlow(0L)
    actual val durationMsFlow: StateFlow<Long> = _durationMsFlow.asStateFlow()

    private val _audioTracksFlow = MutableStateFlow<List<TrackOption>>(emptyList())
    actual val audioTracksFlow: StateFlow<List<TrackOption>> = _audioTracksFlow.asStateFlow()

    private val _subtitleTracksFlow = MutableStateFlow<List<TrackOption>>(emptyList())
    actual val subtitleTracksFlow: StateFlow<List<TrackOption>> = _subtitleTracksFlow.asStateFlow()

    internal val isInPipModeFlow = MutableStateFlow(false)

    init {
        backend.setCallbacks(
            onPlayingChanged = { _isPlayingFlow.value = it },
            onBufferingChanged = { _isBufferingFlow.value = it },
            onError = { _errorFlow.value = it },
            onPositionChanged = { pos, dur ->
                _positionMsFlow.value = pos
                _durationMsFlow.value = dur
            },
            onPipChanged = { isInPipModeFlow.value = it },
            onAirPlayChanged = { _isCastingFlow.value = it },
            onTracksChanged = { audio, subs ->
                _audioTracksFlow.value = audio
                _subtitleTracksFlow.value = subs
            },
        )
    }

    actual fun play(
        localUrl: String,
        castUrl: String,
        title: String,
        userAgent: String,
        isLive: Boolean,
    ) {
        _errorFlow.value = null
        _isBufferingFlow.value = true
        _positionMsFlow.value = 0L
        _durationMsFlow.value = 0L
        backend.play(
            url = localUrl,
            title = title,
            userAgent = userAgent.ifBlank { "IPTVisor/1.0" },
            isLive = isLive,
        )
    }

    actual fun retryLast() {
        backend.retry()
    }

    actual fun togglePlayPause() {
        backend.togglePlayPause()
    }

    actual fun seekTo(positionMs: Long) {
        backend.seekTo(positionMs)
    }

    actual fun selectAudioTrack(option: TrackOption) {
        backend.selectAudioTrack(option.id)
    }

    actual fun selectSubtitleTrack(option: TrackOption?) {
        backend.selectSubtitleTrack(option?.id)
    }

    actual fun refreshTracks() {
        backend.refreshTracks()
    }

    actual fun stopPlayback() {
        backend.stop()
        _isPlayingFlow.value = false
        _isBufferingFlow.value = false
    }

    actual fun release() {
        backend.releasePlayer()
        _isPlayingFlow.value = false
        _isBufferingFlow.value = false
    }
}

@Composable
actual fun PlatformVideoSurface(
    playbackManager: PlaybackManager,
    modifier: Modifier,
) {
    UIKitView(
        factory = { playbackManager.backend.videoContainerView() },
        modifier = modifier,
    )
}

@Composable
actual fun PlatformCastButton(
    playbackManager: PlaybackManager,
    modifier: Modifier,
) {
    UIKitView(
        factory = { playbackManager.backend.airPlayButtonView() },
        modifier = modifier,
    )
}

@Composable
actual fun rememberPlatformPipState(
    playbackManager: PlaybackManager,
): Pair<Boolean, (() -> Unit)?> {
    val isInPip by playbackManager.isInPipModeFlow.collectAsState()
    val enterPip: (() -> Unit)? = if (playbackManager.backend.canEnterPip()) {
        { playbackManager.backend.enterPip() }
    } else {
        null
    }
    return isInPip to enterPip
}

@Composable
actual fun PlatformPlayerLifecycleEffect(
    isInPipMode: Boolean,
    onDisposePlayer: () -> Unit,
) {
    DisposableEffect(Unit) {
        UIApplication.sharedApplication.idleTimerDisabled = true
        onDispose {
            UIApplication.sharedApplication.idleTimerDisabled = false
            onDisposePlayer()
        }
    }
}

actual fun openInExternalPlayer(url: String) {
    val nsUrl = NSURL.URLWithString(url) ?: return
    UIApplication.sharedApplication.openURL(nsUrl)
}
