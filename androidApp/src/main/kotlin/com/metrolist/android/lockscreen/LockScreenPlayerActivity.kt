/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.android.lockscreen

import android.app.KeyguardManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.metrolist.android.playback.AudioCacheManager
import com.metrolist.android.playback.PlayerConnection
import com.metrolist.android.playback.SongDownloadManager
import com.metrolist.android.ui.theme.MetrolistTheme
import com.metrolist.android.viewmodels.PlaybackViewModel
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.action_download
import com.metrolist.shared.generated.resources.add_to_favorites
import com.metrolist.shared.generated.resources.app_name
import com.metrolist.shared.generated.resources.could_not_queue_download
import com.metrolist.shared.generated.resources.lock_screen_player_unlock_hint
import com.metrolist.shared.generated.resources.lyrics
import com.metrolist.shared.generated.resources.lyrics_auto_scroll_btn
import com.metrolist.shared.generated.resources.lyrics_not_found
import com.metrolist.shared.generated.resources.next
import com.metrolist.shared.generated.resources.pause
import com.metrolist.shared.generated.resources.play
import com.metrolist.shared.generated.resources.previous
import com.metrolist.shared.generated.resources.queue
import com.metrolist.shared.generated.resources.queued_song
import com.metrolist.shared.generated.resources.remove_from_favorites
import com.metrolist.shared.generated.resources.shuffle
import com.metrolist.shared.generated.resources.unknown_artist
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.displayNames
import com.metrolist.shared.state.SongLikeState
import com.metrolist.shared.ui.components.images.AsyncImage
import com.metrolist.shared.ui.components.isLikedAsState
import com.metrolist.shared.ui.components.lyrics.LyricsView
import com.metrolist.shared.ui.icons.MetrolistIcons
import com.metrolist.shared.ui.theme.resolveThemeSeedColor
import com.metrolist.shared.viewmodels.PlayerViewModel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.android.ext.android.inject
import org.koin.compose.viewmodel.koinViewModel
import kotlin.math.abs

/** Full-screen player shown over the keyguard, styled with the app theme and the current artwork colors. */
class LockScreenPlayerActivity : ComponentActivity() {
    private val playerConnection: PlayerConnection by inject()
    private val playerViewModel: PlayerViewModel by inject()
    private val downloadManager: SongDownloadManager by inject()
    private val audioCacheManager: AudioCacheManager by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isShowing = true
        showOverKeyguard()
        enableEdgeToEdge()
        androidx.core.app.NotificationManagerCompat
            .from(this)
            .cancel(LockScreenPlayerLauncher.NOTIFICATION_ID)
        playerConnection.ensureConnected()

        setContent {
            val playbackViewModel: PlaybackViewModel = koinViewModel()
            val materialYouEnabled = Settings.shared.materialYouEnabled
            val artworkColorsEnabled = materialYouEnabled && Settings.shared.dynamicTheme
            val hasDynamicColorSdk = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            Settings.shared.systemInDarkTheme = isSystemInDarkTheme()
            val darkTheme = Settings.shared.getCurrentThemeIsDark()
            val artworkSeedColor = playbackViewModel.seedColor.collectAsState().value.takeIf { artworkColorsEnabled }

            MetrolistTheme(
                darkTheme = darkTheme,
                dynamicColor = materialYouEnabled && hasDynamicColorSdk && artworkSeedColor == null,
                themeColor =
                    resolveThemeSeedColor(
                        materialYouEnabled = materialYouEnabled,
                        songArtworkColorsEnabled = artworkColorsEnabled,
                        selectedThemeColor = Settings.shared.selectedThemeColor,
                        artworkSeedColor = artworkSeedColor,
                    ),
                themeColorFromArtwork = artworkSeedColor != null,
                pureBlack = Settings.shared.isPureBlackTheme(darkTheme),
            ) {
                LockScreenPlayerContent(
                    playerConnection = playerConnection,
                    playerViewModel = playerViewModel,
                    downloadManager = downloadManager,
                    audioCacheManager = audioCacheManager,
                    onUnlock = { unlock() },
                    onClose = { finish() },
                )
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // The next screen-on starts a fresh instance, so a stale one never covers the normal lock screen.
        if (!isChangingConfigurations) finish()
    }

    override fun onDestroy() {
        isShowing = false
        super.onDestroy()
    }

    private fun showOverKeyguard() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
    }

    private fun unlock(afterUnlock: (() -> Unit)? = null) {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && keyguard != null) {
            keyguard.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        afterUnlock?.invoke()
                        finish()
                    }
                },
            )
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD)
            afterUnlock?.invoke()
            finish()
        }
    }

    companion object {
        @Volatile
        var isShowing: Boolean = false
            private set
    }
}

@Composable
private fun LockScreenPlayerContent(
    playerConnection: PlayerConnection,
    playerViewModel: PlayerViewModel,
    downloadManager: SongDownloadManager,
    audioCacheManager: AudioCacheManager,
    onUnlock: () -> Unit,
    onClose: () -> Unit,
) {
    var mode by remember { mutableStateOf(LockPanel.Player) }
    val song by playerConnection.currentSong.collectAsState()
    val isPlaying by playerConnection.isPlaying.collectAsState()
    val shuffleEnabled by playerConnection.shuffleModeEnabled.collectAsState()
    val canSkipPrevious by playerConnection.canSkipPrevious.collectAsState()
    val canSkipNext by playerConnection.canSkipNext.collectAsState()

    val currentSong = song
    LaunchedEffect(currentSong == null) {
        if (currentSong == null) onClose()
    }
    if (currentSong == null) return

    val colors = MaterialTheme.colorScheme
    val background =
        Brush.verticalGradient(
            0f to colors.surfaceContainerLowest,
            0.55f to colors.surfaceContainerLow,
            1f to colors.primaryContainer.copy(alpha = 0.55f),
        )
    val isLiked = SongLikeState.isLikedAsState(currentSong.id)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var downloadRefresh by remember { mutableIntStateOf(0) }
    var isDownloaded by remember(currentSong.id) { mutableStateOf(false) }
    LaunchedEffect(currentSong.id, downloadRefresh) {
        isDownloaded = audioCacheManager.isDownloaded(currentSong.id, readSpanProbe = true)
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(background)
                .pointerInput(mode) {
                    if (mode != LockPanel.Player) return@pointerInput
                    var total = 0f
                    detectVerticalDragGestures(
                        onDragStart = { total = 0f },
                        onDragEnd = { if (total < -UNLOCK_SWIPE_PX) onUnlock() },
                        onVerticalDrag = { _, delta -> total += delta },
                    )
                },
    ) {
        Column(
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(16.dp))
            Surface(
                shape = CircleShape,
                color = Color.Transparent,
                contentColor = colors.onSurface,
                border = BorderStroke(1.dp, colors.outline),
            ) {
                Text(
                    text = stringResource(Res.string.app_name),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }

            val artistText = currentSong.artists.displayNames().ifBlank { stringResource(Res.string.unknown_artist) }
            when (mode) {
                LockPanel.Player -> {
                    Spacer(Modifier.weight(1f))

                    AsyncImage(
                        url = currentSong.thumbnail,
                        contentDescription = null,
                        modifier =
                            Modifier
                                .fillMaxWidth(0.82f)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(28.dp))
                                .pointerInput(canSkipPrevious, canSkipNext) {
                                    var total = 0f
                                    detectHorizontalDragGestures(
                                        onDragStart = { total = 0f },
                                        onDragEnd = {
                                            if (abs(total) > TRACK_SWIPE_PX) {
                                                if (total < 0f && canSkipNext) {
                                                    playerConnection.skipToNext()
                                                } else if (total > 0f && canSkipPrevious) {
                                                    playerConnection.skipToPrevious()
                                                }
                                            }
                                        },
                                        onHorizontalDrag = { _, delta -> total += delta },
                                    )
                                },
                    )

                    Spacer(Modifier.height(32.dp))

                    Text(
                        text = currentSong.title,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = currentSong.artists.displayNames().ifBlank { stringResource(Res.string.unknown_artist) },
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )


                    Spacer(Modifier.weight(1f))
                }
                LockPanel.Lyrics -> {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = currentSong.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = artistText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    LockLyricsPanel(playerViewModel, Modifier.weight(1f).fillMaxWidth())
                }
                LockPanel.Queue -> {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = stringResource(Res.string.queue),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(8.dp))
                    LockQueuePanel(playerViewModel, Modifier.weight(1f).fillMaxWidth())
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = playerConnection::skipToPrevious,
                    enabled = canSkipPrevious,
                    modifier = Modifier.size(64.dp),
                ) {
                    Icon(
                        imageVector = MetrolistIcons.Rounded.SkipPrevious,
                        contentDescription = stringResource(Res.string.previous),
                        tint = colors.onSurface,
                        modifier = Modifier.size(40.dp),
                    )
                }
                Box(
                    modifier =
                        Modifier
                            .size(80.dp)
                            .clip(CircleShape)
                            .background(colors.primary)
                            .clickable(role = Role.Button, onClick = playerConnection::togglePlayPause),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isPlaying) MetrolistIcons.Rounded.Pause else MetrolistIcons.Rounded.PlayArrow,
                        contentDescription = stringResource(if (isPlaying) Res.string.pause else Res.string.play),
                        tint = colors.onPrimary,
                        modifier = Modifier.size(44.dp),
                    )
                }
                IconButton(
                    onClick = playerConnection::skipToNext,
                    enabled = canSkipNext,
                    modifier = Modifier.size(64.dp),
                ) {
                    Icon(
                        imageVector = MetrolistIcons.Rounded.SkipNext,
                        contentDescription = stringResource(Res.string.next),
                        tint = colors.onSurface,
                        modifier = Modifier.size(40.dp),
                    )
                }
            }

            Spacer(Modifier.height(36.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = playerConnection::toggleShuffle) {
                    Icon(
                        imageVector = MetrolistIcons.Rounded.Shuffle,
                        contentDescription = stringResource(Res.string.shuffle),
                        tint = if (shuffleEnabled) colors.primary else colors.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { mode = if (mode == LockPanel.Queue) LockPanel.Player else LockPanel.Queue }) {
                    Icon(
                        imageVector = MetrolistIcons.AutoMirrored.Filled.QueueMusic,
                        contentDescription = stringResource(Res.string.queue),
                        tint = if (mode == LockPanel.Queue) colors.primary else colors.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { SongLikeState.toggleLike(currentSong) }) {
                    Icon(
                        imageVector = if (isLiked) MetrolistIcons.Rounded.Favorite else MetrolistIcons.Rounded.FavoriteBorder,
                        contentDescription =
                            stringResource(if (isLiked) Res.string.remove_from_favorites else Res.string.add_to_favorites),
                        tint = if (isLiked) colors.primary else colors.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = {
                        if (!isDownloaded) {
                            scope.launch {
                                val ok = downloadManager.download(currentSong)
                                Toast
                                    .makeText(
                                        context,
                                        if (ok) getString(Res.string.queued_song, currentSong.title) else getString(Res.string.could_not_queue_download),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                if (ok) downloadRefresh++
                            }
                        }
                    },
                ) {
                    Icon(
                        imageVector = if (isDownloaded) MetrolistIcons.Outlined.OfflinePin else MetrolistIcons.Outlined.Download,
                        contentDescription = stringResource(Res.string.action_download),
                        tint = if (isDownloaded) colors.primary else colors.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { mode = if (mode == LockPanel.Lyrics) LockPanel.Player else LockPanel.Lyrics }) {
                    Icon(
                        imageVector = MetrolistIcons.Outlined.Lyrics,
                        contentDescription = stringResource(Res.string.lyrics),
                        tint = if (mode == LockPanel.Lyrics) colors.primary else colors.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
            Text(
                text = stringResource(Res.string.lock_screen_player_unlock_hint),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.clickable(onClick = onUnlock).padding(8.dp),
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

private const val UNLOCK_SWIPE_PX = 160f
private const val TRACK_SWIPE_PX = 120f

private enum class LockPanel { Player, Lyrics, Queue }

@Composable
private fun LockLyricsPanel(
    viewModel: PlayerViewModel,
    modifier: Modifier = Modifier,
) {
    val ui by viewModel.uiState.collectAsState()
    val speed by viewModel.playbackSpeed.collectAsState()
    val song = ui.currentSong
    LaunchedEffect(song?.id) { song?.let { viewModel.loadLyrics(it) } }

    LyricsView(
        noLyricsText = stringResource(Res.string.lyrics_not_found),
        autoScrollText = stringResource(Res.string.lyrics_auto_scroll_btn),
        lyricsProvidedBy = { it },
        lyrics = ui.lyrics,
        currentPositionFlow = viewModel.currentPosition,
        positionReader = viewModel::currentPositionMs,
        playbackSpeed = speed,
        timingOffsetMs = ui.lyricsOffsetMs,
        isPlaying = ui.isPlaying,
        onSeek = { _, _ -> },
        modifier = modifier,
        isLoading = ui.isLyricsLoading,
        textColor = MaterialTheme.colorScheme.onSurface,
        songId = song?.id,
    )
}

@Composable
private fun LockQueuePanel(
    viewModel: PlayerViewModel,
    modifier: Modifier = Modifier,
) {
    val ui by viewModel.uiState.collectAsState()
    val items = ui.queueItems
    val keys = ui.queueEntryKeys
    val currentIndex = ui.currentQueueIndex
    val listState = rememberLazyListState()
    val colors = MaterialTheme.colorScheme

    LaunchedEffect(currentIndex, items.size) {
        if (currentIndex in items.indices) listState.scrollToItem((currentIndex - 1).coerceAtLeast(0))
    }

    LazyColumn(state = listState, modifier = modifier) {
        itemsIndexed(items, key = { index, _ -> index }) { index, item ->
            val isCurrent = index == currentIndex
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (isCurrent) colors.primaryContainer.copy(alpha = 0.6f) else Color.Transparent)
                        .clickable { keys.getOrNull(index)?.let(viewModel::playQueueEntry) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    url = item.thumbnail,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)),
                )
                Spacer(Modifier.size(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                        color = if (isCurrent) colors.onPrimaryContainer else colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = item.artists,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
