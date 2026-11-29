package com.iptvisor.app.player

import android.app.PictureInPictureParams
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Build
import android.util.Rational
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.SessionAvailabilityListener
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.mediarouter.app.MediaRouteButton
import com.google.android.gms.cast.framework.CastButtonFactory
import com.google.android.gms.cast.framework.CastContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
actual class PlaybackManager(private val context: Context) {

    companion object {
        private const val MAX_RETRIES = 3
        private const val DEFAULT_USER_AGENT = "IPTVisor/1.0"
        private var appContextRef: Context? = null

        internal fun initAppContext(ctx: Context) {
            appContextRef = ctx.applicationContext
        }

        internal fun getAppContext(): Context? = appContextRef
    }

    init {
        initAppContext(context)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var exoPlayer: ExoPlayer? = null
    private var castPlayer: CastPlayer? = null
    private var currentExoUserAgent: String? = null

    private var retryCount = 0
    private var retryJob: Job? = null
    private var positionJob: Job? = null

    private var lastLocalUrl: String? = null
    private var lastCastUrl: String? = null
    private var lastTitle: String = ""
    private var lastUserAgent: String = DEFAULT_USER_AGENT
    private var lastIsLive: Boolean = true

    internal val activePlayerFlow = MutableStateFlow<Player?>(null)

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

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _isPlayingFlow.value = isPlaying
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            _isBufferingFlow.value = playbackState == Player.STATE_BUFFERING
            if (playbackState == Player.STATE_READY) {
                retryCount = 0
                _errorFlow.value = null
                refreshTracks()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (retryCount < MAX_RETRIES) {
                retryCount++
                val delayMs = 1500L * retryCount
                retryJob?.cancel()
                retryJob = scope.launch {
                    delay(delayMs)
                    activePlayerFlow.value?.let { player ->
                        player.prepare()
                        player.play()
                    }
                }
            } else {
                _isBufferingFlow.value = false
                _errorFlow.value = error.localizedMessage ?: "Playback failed (${error.errorCodeName})"
            }
        }
    }

    init {
        initCastPlayer()
    }

    private fun initCastPlayer() {
        val castContext = runCatching { CastContext.getSharedInstance(context) }.getOrNull() ?: return
        val player = runCatching { CastPlayer(castContext) }.getOrNull() ?: return
        player.addListener(playerListener)
        player.setSessionAvailabilityListener(object : SessionAvailabilityListener {
            override fun onCastSessionAvailable() {
                switchToCast()
            }

            override fun onCastSessionUnavailable() {
                switchToLocal()
            }
        })
        castPlayer = player
        if (player.isCastSessionAvailable) {
            _isCastingFlow.value = true
            activePlayerFlow.value = player
        }
    }

    private fun getOrCreateExoPlayer(userAgent: String): ExoPlayer {
        val resolvedUa = userAgent.ifBlank { DEFAULT_USER_AGENT }
        val existing = exoPlayer
        if (existing != null && currentExoUserAgent == resolvedUa) {
            return existing
        }

        existing?.let {
            it.removeListener(playerListener)
            it.release()
        }

        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(resolvedUa)
            .setAllowCrossProtocolRedirects(true)

        val player = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpDataSourceFactory))
            .build()
        player.addListener(playerListener)
        exoPlayer = player
        currentExoUserAgent = resolvedUa
        return player
    }

    actual fun play(
        localUrl: String,
        castUrl: String,
        title: String,
        userAgent: String,
        isLive: Boolean,
    ) {
        lastLocalUrl = localUrl
        lastCastUrl = castUrl
        lastTitle = title
        lastUserAgent = userAgent
        lastIsLive = isLive

        retryCount = 0
        retryJob?.cancel()
        _errorFlow.value = null
        _isBufferingFlow.value = true
        _positionMsFlow.value = 0L
        _durationMsFlow.value = 0L

        val cast = castPlayer
        if (cast != null && cast.isCastSessionAvailable) {
            exoPlayer?.pause()
            _isCastingFlow.value = true
            activePlayerFlow.value = cast
            val mediaItem = buildMediaItem(
                url = castUrl,
                title = title,
                forceHlsMime = isLive && castUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true),
            )
            cast.setMediaItem(mediaItem)
            cast.prepare()
            cast.play()
        } else {
            val local = getOrCreateExoPlayer(userAgent)
            _isCastingFlow.value = false
            activePlayerFlow.value = local
            val mediaItem = buildMediaItem(
                url = localUrl,
                title = title,
                forceHlsMime = isLive && localUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true),
            )
            local.setMediaItem(mediaItem)
            local.prepare()
            local.play()
        }
        startPositionPolling()
    }

    private fun startPositionPolling() {
        positionJob?.cancel()
        positionJob = scope.launch {
            while (isActive) {
                val p = activePlayerFlow.value
                if (p != null && !lastIsLive) {
                    _positionMsFlow.value = p.currentPosition.coerceAtLeast(0L)
                    _durationMsFlow.value = p.duration.takeIf { it != C.TIME_UNSET && it > 0L } ?: 0L
                }
                delay(500)
            }
        }
    }

    actual fun retryLast() {
        val localUrl = lastLocalUrl ?: return
        val castUrl = lastCastUrl ?: localUrl
        play(
            localUrl = localUrl,
            castUrl = castUrl,
            title = lastTitle,
            userAgent = lastUserAgent,
            isLive = lastIsLive,
        )
    }

    actual fun togglePlayPause() {
        val player = activePlayerFlow.value ?: return
        if (player.isPlaying) {
            player.pause()
        } else {
            player.play()
        }
    }

    actual fun seekTo(positionMs: Long) {
        activePlayerFlow.value?.seekTo(positionMs.coerceAtLeast(0L))
    }

    actual fun refreshTracks() {
        val tracks = activePlayerFlow.value?.currentTracks ?: run {
            _audioTracksFlow.value = emptyList()
            _subtitleTracksFlow.value = emptyList()
            return
        }
        val audio = mutableListOf<TrackOption>()
        val subs = mutableListOf<TrackOption>()

        tracks.groups.forEachIndexed { groupIdx, group ->
            when (group.type) {
                C.TRACK_TYPE_AUDIO -> {
                    val format = group.getTrackFormat(0)
                    val label = format.label ?: format.language ?: "Audio ${audio.size + 1}"
                    audio.add(
                        TrackOption(
                            id = "audio_$groupIdx",
                            label = label,
                            isSelected = group.isSelected,
                            groupIndex = groupIdx,
                        ),
                    )
                }
                C.TRACK_TYPE_TEXT -> {
                    val format = group.getTrackFormat(0)
                    val label = format.label ?: format.language ?: "Subtítulo ${subs.size + 1}"
                    subs.add(
                        TrackOption(
                            id = "sub_$groupIdx",
                            label = label,
                            isSelected = group.isSelected,
                            groupIndex = groupIdx,
                        ),
                    )
                }
            }
        }
        _audioTracksFlow.value = audio
        _subtitleTracksFlow.value = subs
    }

    actual fun selectAudioTrack(option: TrackOption) {
        val player = activePlayerFlow.value ?: return
        val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
        player.trackSelectionParameters = player.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
            .build()
        refreshTracks()
    }

    actual fun selectSubtitleTrack(option: TrackOption?) {
        val player = activePlayerFlow.value ?: return
        if (option == null) {
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .build()
        } else {
            val group = player.currentTracks.groups.getOrNull(option.groupIndex) ?: return
            player.trackSelectionParameters = player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, 0))
                .build()
        }
        refreshTracks()
    }

    private fun switchToCast() {
        val cast = castPlayer ?: return
        exoPlayer?.pause()
        _isCastingFlow.value = true
        activePlayerFlow.value = cast
        val castUrl = lastCastUrl ?: return
        val mediaItem = buildMediaItem(
            url = castUrl,
            title = lastTitle,
            forceHlsMime = lastIsLive && castUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true),
        )
        cast.setMediaItem(mediaItem)
        cast.prepare()
        cast.play()
    }

    private fun switchToLocal() {
        _isCastingFlow.value = false
        val localUrl = lastLocalUrl
        if (localUrl != null) {
            val local = getOrCreateExoPlayer(lastUserAgent)
            activePlayerFlow.value = local
            val mediaItem = buildMediaItem(
                url = localUrl,
                title = lastTitle,
                forceHlsMime = lastIsLive && localUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true),
            )
            local.setMediaItem(mediaItem)
            local.prepare()
            local.play()
        } else {
            activePlayerFlow.value = exoPlayer
        }
    }

    private fun buildMediaItem(
        url: String,
        title: String,
        forceHlsMime: Boolean,
    ): MediaItem {
        val builder = MediaItem.Builder()
            .setUri(url)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .build(),
            )
        if (forceHlsMime) {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        return builder.build()
    }

    actual fun stopPlayback() {
        retryJob?.cancel()
        positionJob?.cancel()
        exoPlayer?.stop()
        _isPlayingFlow.value = false
        _isBufferingFlow.value = false
    }

    actual fun release() {
        stopPlayback()
        exoPlayer?.let {
            it.removeListener(playerListener)
            it.release()
        }
        exoPlayer = null
        currentExoUserAgent = null
        activePlayerFlow.value = if (_isCastingFlow.value) castPlayer else null
    }
}

@OptIn(UnstableApi::class)
@Composable
actual fun PlatformVideoSurface(
    playbackManager: PlaybackManager,
    modifier: Modifier,
) {
    val activePlayer by playbackManager.activePlayerFlow.collectAsState()
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                keepScreenOn = true
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }
        },
        update = { playerView ->
            playerView.player = activePlayer
        },
        modifier = modifier,
    )
}

@Composable
actual fun PlatformCastButton(
    playbackManager: PlaybackManager,
    modifier: Modifier,
) {
    AndroidView(
        factory = { ctx ->
            MediaRouteButton(ctx).apply {
                runCatching { CastButtonFactory.setUpMediaRouteButton(ctx, this) }
            }
        },
        modifier = modifier,
    )
}

@Composable
actual fun rememberPlatformPipState(
    playbackManager: PlaybackManager,
): Pair<Boolean, (() -> Unit)?> {
    val context = LocalContext.current
    val activity = remember(context) { context.findComponentActivity() }
    var isInPipMode by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                activity?.isInPictureInPictureMode == true,
        )
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
        DisposableEffect(activity) {
            val listener = Consumer<PictureInPictureModeChangedInfo> { info ->
                isInPipMode = info.isInPictureInPictureMode
            }
            activity.addOnPictureInPictureModeChangedListener(listener)
            onDispose {
                activity.removeOnPictureInPictureModeChangedListener(listener)
            }
        }
    }

    val enterPip: (() -> Unit)? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity != null) {
        {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            runCatching { activity.enterPictureInPictureMode(params) }
        }
    } else {
        null
    }

    return isInPipMode to enterPip
}

@Composable
actual fun PlatformPlayerLifecycleEffect(
    isInPipMode: Boolean,
    onDisposePlayer: () -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findComponentActivity() }

    LaunchedEffect(activity, isInPipMode) {
        if (activity != null && !isInPipMode) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    DisposableEffect(activity) {
        onDispose {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            activity?.window?.let { window ->
                WindowCompat.getInsetsController(window, window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
            onDisposePlayer()
        }
    }
}

actual fun openInExternalPlayer(url: String) {
    val context = PlaybackManager.getAppContext() ?: return
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(Uri.parse(url), "video/*")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching {
        context.startActivity(
            Intent.createChooser(intent, "Abrir con reproductor externo").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    }
}

private tailrec fun Context.findComponentActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findComponentActivity()
    else -> null
}
