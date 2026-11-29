package com.iptvisor.app.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.StateFlow

/** Represents a selectable audio or subtitle track in the active player. */
data class TrackOption(
    val id: String,
    val label: String,
    val isSelected: Boolean,
    val groupIndex: Int = -1,
    val trackIndex: Int = -1,
)

/**
 * Cross-platform playback coordinator:
 * - Android: Media3 ExoPlayer + Google Cast
 * - iOS: Hybrid AVPlayer (HLS/MP4/PiP/AirPlay) + MobileVLCKit (.ts/MKV/etc.)
 */
expect class PlaybackManager {
    val isCastingFlow: StateFlow<Boolean>
    val isPlayingFlow: StateFlow<Boolean>
    val isBufferingFlow: StateFlow<Boolean>
    val errorFlow: StateFlow<String?>
    val positionMsFlow: StateFlow<Long>
    val durationMsFlow: StateFlow<Long>
    val audioTracksFlow: StateFlow<List<TrackOption>>
    val subtitleTracksFlow: StateFlow<List<TrackOption>>

    fun play(
        localUrl: String,
        castUrl: String,
        title: String,
        userAgent: String,
        isLive: Boolean,
    )

    fun retryLast()
    fun togglePlayPause()
    fun seekTo(positionMs: Long)
    fun selectAudioTrack(option: TrackOption)
    fun selectSubtitleTrack(option: TrackOption?)
    fun refreshTracks()
    fun stopPlayback()
    fun release()
}

/** Platform video surface (PlayerView on Android, AVPlayer/VLC UIView on iOS). */
@Composable
expect fun PlatformVideoSurface(
    playbackManager: PlaybackManager,
    modifier: Modifier,
)

/** Platform casting button (MediaRouteButton for Chromecast on Android, AirPlay picker on iOS). */
@Composable
expect fun PlatformCastButton(
    playbackManager: PlaybackManager,
    modifier: Modifier,
)

/** Platform PiP controller: returns `(isInPipMode, enterPipAction?)`. */
@Composable
expect fun rememberPlatformPipState(
    playbackManager: PlaybackManager,
): Pair<Boolean, (() -> Unit)?>

/** Manages fullscreen / landscape / system bars lifecycle while the player screen is active. */
@Composable
expect fun PlatformPlayerLifecycleEffect(
    isInPipMode: Boolean,
    onDisposePlayer: () -> Unit,
)

/** Opens the stream URL in an external player app if supported by the OS. */
expect fun openInExternalPlayer(url: String)
