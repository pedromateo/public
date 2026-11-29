package com.iptvisor.app.ui.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.iptvisor.app.di.LocalAppContainer
import com.iptvisor.app.player.PlaybackManager
import com.iptvisor.app.player.PlatformCastButton
import com.iptvisor.app.player.PlatformPlayerLifecycleEffect
import com.iptvisor.app.player.PlatformVideoSurface
import com.iptvisor.app.player.TrackOption
import com.iptvisor.app.player.openInExternalPlayer
import com.iptvisor.app.player.rememberPlatformPipState
import kotlinx.coroutines.delay

@Composable
fun PlayerScreen(
    playlistId: Long,
    streamId: Long?,
    directTitle: String? = null,
    directUrl: String? = null,
    directIsLive: Boolean = false,
    favoriteStableKey: String? = null,
    onBack: () -> Unit,
) {
    val container = LocalAppContainer.current
    val playbackManager = container.playbackManager

    val viewModel: PlayerViewModel = viewModel {
        PlayerViewModel(container.repository, playbackManager)
    }

    val uiState by viewModel.uiState.collectAsState()
    val isPlaying by playbackManager.isPlayingFlow.collectAsState()
    val positionMs by playbackManager.positionMsFlow.collectAsState()
    val durationMs by playbackManager.durationMsFlow.collectAsState()
    val audioTracks by playbackManager.audioTracksFlow.collectAsState()
    val subtitleTracks by playbackManager.subtitleTracksFlow.collectAsState()

    var controlsVisible by remember { mutableStateOf(true) }
    var showTracksDialog by remember { mutableStateOf(false) }

    val (isInPipMode, enterPipAction) = rememberPlatformPipState(playbackManager)

    PlatformPlayerLifecycleEffect(
        isInPipMode = isInPipMode,
        onDisposePlayer = { playbackManager.release() },
    )

    LaunchedEffect(playlistId, streamId, directUrl, favoriteStableKey) {
        if (streamId != null) {
            viewModel.loadStream(playlistId, streamId)
        } else if (favoriteStableKey != null) {
            viewModel.loadFavorite(playlistId, favoriteStableKey)
        } else if (directUrl != null) {
            viewModel.loadDirectUrl(
                playlistId = playlistId,
                title = directTitle.orEmpty(),
                url = directUrl,
                isLive = directIsLive,
            )
        }
    }

    LaunchedEffect(controlsVisible, isPlaying) {
        if (controlsVisible && isPlaying) {
            delay(4_000)
            controlsVisible = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {
                if (!isInPipMode) {
                    controlsVisible = !controlsVisible
                }
            },
    ) {
        PlatformVideoSurface(
            playbackManager = playbackManager,
            modifier = Modifier.fillMaxSize(),
        )

        if (uiState.isCasting && !isInPipMode) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Filled.CastConnected,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(56.dp),
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Transmitiendo a TV",
                    color = Color.White.copy(alpha = 0.9f),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }

        if (!isInPipMode) {
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter),
            ) {
                PlayerTopBar(
                    playbackManager = playbackManager,
                    title = uiState.title,
                    showFavorite = streamId != null,
                    isFavorite = uiState.isFavorite,
                    canExternalPlay = uiState.localUrl.isNotBlank(),
                    canPip = enterPipAction != null,
                    onBack = onBack,
                    onToggleFavorite = viewModel::toggleFavorite,
                    onOpenTracks = {
                        playbackManager.refreshTracks()
                        showTracksDialog = true
                    },
                    onEnterPip = { enterPipAction?.invoke() },
                    onExternalPlayer = { openInExternalPlayer(uiState.localUrl) },
                )
            }

            if (uiState.errorMessage != null) {
                ErrorBanner(
                    message = uiState.errorMessage.orEmpty(),
                    onRetry = viewModel::retry,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else if (uiState.isLoading) {
                CircularProgressIndicator(
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                AnimatedVisibility(
                    visible = controlsVisible,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    IconButton(
                        onClick = { playbackManager.togglePlayPause() },
                        modifier = Modifier
                            .size(68.dp)
                            .background(Color.Black.copy(alpha = 0.55f), CircleShape),
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                            tint = Color.White,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                }
            }

            if (!uiState.isLive && durationMs > 0L) {
                AnimatedVisibility(
                    visible = controlsVisible,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    VodSeekBar(
                        positionMs = positionMs,
                        durationMs = durationMs,
                        onSeek = { targetMs -> playbackManager.seekTo(targetMs) },
                    )
                }
            }
        }
    }

    if (showTracksDialog) {
        TrackSelectionDialog(
            audioTracks = audioTracks,
            subtitleTracks = subtitleTracks,
            onSelectAudio = { playbackManager.selectAudioTrack(it) },
            onSelectSubtitle = { playbackManager.selectSubtitleTrack(it) },
            onDismiss = { showTracksDialog = false },
        )
    }
}

@Composable
private fun PlayerTopBar(
    playbackManager: PlaybackManager,
    title: String,
    showFavorite: Boolean,
    isFavorite: Boolean,
    canExternalPlay: Boolean,
    canPip: Boolean,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onOpenTracks: () -> Unit,
    onEnterPip: () -> Unit,
    onExternalPlayer: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Black.copy(alpha = 0.78f), Color.Transparent),
                ),
            )
            .statusBarsPadding()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Volver",
                tint = Color.White,
            )
        }
        Text(
            text = title,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (showFavorite) {
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = "Favorito",
                    tint = if (isFavorite) Color(0xFFFF5252) else Color.White,
                )
            }
        }
        IconButton(onClick = onOpenTracks) {
            Icon(
                imageVector = Icons.Filled.Subtitles,
                contentDescription = "Pistas de audio y subtítulos",
                tint = Color.White,
            )
        }
        if (canPip) {
            IconButton(onClick = onEnterPip) {
                Icon(
                    imageVector = Icons.Filled.PictureInPictureAlt,
                    contentDescription = "Picture-in-Picture",
                    tint = Color.White,
                )
            }
        }
        PlatformCastButton(
            playbackManager = playbackManager,
            modifier = Modifier.size(40.dp),
        )
        if (canExternalPlay) {
            IconButton(onClick = onExternalPlayer) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = "Reproductor externo",
                    tint = Color.White,
                )
            }
        }
    }
}

@Composable
private fun VodSeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragPositionMs by remember { mutableLongStateOf(positionMs) }
    val displayPos = if (isDragging) dragPositionMs else positionMs

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)),
                ),
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Slider(
            value = (displayPos.toFloat() / durationMs.coerceAtLeast(1L)).coerceIn(0f, 1f),
            onValueChange = { fraction ->
                isDragging = true
                dragPositionMs = (fraction * durationMs).toLong()
            },
            onValueChangeFinished = {
                isDragging = false
                onSeek(dragPositionMs)
            },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatDuration(displayPos),
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
            )
            Text(
                text = formatDuration(durationMs),
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun ErrorBanner(
    message: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(24.dp)
            .background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = message,
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Button(onClick = onRetry) {
            Icon(
                imageVector = Icons.Filled.Refresh,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text("Reintentar")
        }
    }
}

@Composable
private fun TrackSelectionDialog(
    audioTracks: List<TrackOption>,
    subtitleTracks: List<TrackOption>,
    onSelectAudio: (TrackOption) -> Unit,
    onSelectSubtitle: (TrackOption?) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Audio y subtítulos") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                Text(
                    text = "Audio",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                if (audioTracks.isEmpty()) {
                    Text(
                        text = "Sin pistas de audio disponibles",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    audioTracks.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectAudio(option) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = option.isSelected,
                                onClick = { onSelectAudio(option) },
                            )
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Subtítulos",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Spacer(modifier = Modifier.height(4.dp))
                val noSubSelected = subtitleTracks.none { it.isSelected }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectSubtitle(null) }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = noSubSelected,
                        onClick = { onSelectSubtitle(null) },
                    )
                    Text(text = "Desactivados", style = MaterialTheme.typography.bodyMedium)
                }
                subtitleTracks.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectSubtitle(option) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = option.isSelected,
                            onClick = { onSelectSubtitle(option) },
                        )
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar")
            }
        },
    )
}

private fun formatDuration(millis: Long): String {
    val totalSeconds = (millis / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    fun pad(v: Long) = if (v < 10) "0$v" else "$v"
    return if (hours > 0) {
        "$hours:${pad(minutes)}:${pad(seconds)}"
    } else {
        "${pad(minutes)}:${pad(seconds)}"
    }
}
