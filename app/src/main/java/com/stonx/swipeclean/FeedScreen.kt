package com.stonx.swipeclean

import android.net.Uri
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.media3.exoplayer.SeekParameters
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val shadowText = TextStyle(shadow = Shadow(Color.Black, blurRadius = 8f))
private val dateFmt = SimpleDateFormat("d MMMM yyyy", Locale("ar"))

@Composable
fun FeedScreen(state: FeedState, pager: PagerState, openTrash: () -> Unit) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var showNotes by remember { mutableStateOf(false) }

    if (showNotes) {
        state.currentItem?.let { NotesSheet(state, it) { showNotes = false } } ?: run { showNotes = false }
    }

    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.collect { state.current = it }
    }
    LaunchedEffect(state.scrollTo) {
        state.scrollTo?.let {
            pager.scrollToPage(it)
            state.scrollTo = null
        }
    }
    state.message?.let { msg ->
        LaunchedEffect(msg) {
            delay(2500)
            state.message = null
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            state.items.isEmpty() -> Text(
                "ما فيه صور ولا فيديوهات",
                color = Color.White,
                modifier = Modifier.align(Alignment.Center),
            )
            else -> VerticalPager(
                state = pager,
                key = { state.items.getOrNull(it)?.path ?: it },
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                state.items.getOrNull(page)?.let { item ->
                    FeedPage(item, active = page == pager.settledPage)
                }
            }
        }

        // ---- top bar ----
        Box(Modifier.fillMaxWidth().safeDrawingPadding().padding(horizontal = 12.dp)) {
            Text(
                "فرز",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                style = shadowText,
                modifier = Modifier.align(AbsoluteAlignment.TopRight).padding(top = 8.dp),
            )
            BadgedBox(
                badge = { if (state.trash.isNotEmpty()) Badge { Text("${state.trash.size}") } },
                modifier = Modifier.align(AbsoluteAlignment.TopLeft),
            ) {
                IconButton(onClick = openTrash) {
                    Icon(Icons.Filled.Delete, "السلة", tint = Color.White)
                }
            }
            state.message?.let {
                Text(
                    it,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 56.dp)
                        .background(Color(0xCCE53935), CircleShape)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }

        // ---- side buttons, on the physical right like TikTok ----
        if (!state.loading) {
            Column(
                Modifier
                    .align(AbsoluteAlignment.BottomRight)
                    .safeDrawingPadding()
                    .absolutePadding(right = 10.dp, bottom = 96.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                val item = state.currentItem
                val liked = item != null && state.liked[item.path] == true
                SideButton(
                    if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "أحببته",
                    tint = if (liked) Color(0xFFFF4D6D) else Color.White,
                    enabled = item != null,
                ) { item?.let { state.toggleLike(it.path) } }

                SideButton(
                    Icons.Filled.Email, "ملاحظات",
                    badge = item?.let { state.notes[it.path]?.size } ?: 0,
                    enabled = item != null,
                ) { showNotes = true }

                SideButton(Icons.Filled.Share, "مشاركة", enabled = item != null) {
                    item?.let { shareFile(ctx, it) }
                }

                SideButton(
                    Icons.Filled.Refresh, "استرجاع",
                    badge = state.restorable,
                    enabled = state.restorable > 0,
                ) { scope.launch { state.restoreLast() } }

                Spacer(Modifier.height(40.dp)) // empty slot, so delete is hard to hit by mistake

                SideButton(
                    Icons.Filled.Delete, "حذف",
                    tint = Color(0xFFFF5252),
                    enabled = item != null,
                ) { scope.launch { state.deleteCurrent() } }
            }
        }
    }
}

@Composable
private fun SideButton(
    icon: ImageVector,
    label: String,
    tint: Color = Color.White,
    badge: Int = 0,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val alpha = if (enabled) 1f else 0.4f
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        BadgedBox(badge = { if (badge > 0) Badge { Text("$badge") } }) {
            IconButton(
                onClick = onClick,
                enabled = enabled,
                modifier = Modifier.size(52.dp).background(Color(0x55000000), CircleShape),
            ) {
                Icon(icon, label, tint = tint.copy(alpha = alpha), modifier = Modifier.size(30.dp))
            }
        }
        Text(label, color = Color.White.copy(alpha = alpha), fontSize = 12.sp, style = shadowText)
    }
}

@Composable
private fun FeedPage(item: MediaItem, active: Boolean) {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        if (item.isVideo && active) {
            FeedVideo(item.path)
        } else {
            AsyncImage(
                model = File(item.path),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000))))
                .safeDrawingPadding()
                .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 40.dp)
        ) {
            val file = File(item.path)
            Text(
                dateFmt.format(Date(item.date)),
                color = Color.White, fontWeight = FontWeight.Bold, style = shadowText,
            )
            Text(
                "📁 " + (file.parentFile?.name ?: ""),
                color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, style = shadowText, maxLines = 1,
            )
        }
    }
}

/** Plays as soon as its page is on screen; a tap pauses and resumes. */
@Composable
private fun FeedVideo(path: String) {
    val ctx = LocalContext.current
    val player = remember(path) {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1_000, 5_000, 150, 300)
            .build()
        ExoPlayer.Builder(ctx).setLoadControl(loadControl).build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(Uri.fromFile(File(path))))
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = true
            prepare()
        }
    }
    var paused by remember(path) { mutableStateOf(false) }
    var firstFrame by remember(path) { mutableStateOf(false) }
    var ratio by remember(path) { mutableFloatStateOf(0f) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                }
            }

            override fun onRenderedFirstFrame() {
                firstFrame = true
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { c -> TextureView(c).also { player.setVideoTextureView(it) } },
            modifier = if (ratio > 0f) Modifier.aspectRatio(ratio) else Modifier.fillMaxSize(),
        )
        if (!firstFrame) {
            AsyncImage(
                model = File(path),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
        if (paused) {
            Icon(
                Icons.Filled.PlayArrow, "تشغيل",
                tint = Color.White,
                modifier = Modifier
                    .size(80.dp)
                    .background(Color(0x66000000), CircleShape)
                    .padding(12.dp),
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(path) {
                    detectTapGestures {
                        paused = !paused
                        player.playWhenReady = !paused
                    }
                }
        )
        SeekBar(
            player,
            Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(bottom = 2.dp),
        )
    }
}

private fun formatTime(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/** Thin TikTok-style progress bar: tap to jump, drag to scrub. Grows while dragging. */
@Composable
private fun SeekBar(player: ExoPlayer, modifier: Modifier) {
    var pos by remember(player) { mutableLongStateOf(0L) }
    var dur by remember(player) { mutableLongStateOf(0L) }
    var dragging by remember(player) { mutableStateOf(false) }
    var dragFrac by remember(player) { mutableFloatStateOf(0f) }

    LaunchedEffect(player) {
        while (true) {
            if (!dragging) {
                pos = player.currentPosition
                dur = player.duration.coerceAtLeast(0L)
            }
            delay(100)
        }
    }

    fun seekTo(frac: Float) {
        if (dur > 0) player.seekTo((frac * dur).toLong())
    }

    val frac = when {
        dragging -> dragFrac
        dur > 0 -> (pos.toFloat() / dur).coerceIn(0f, 1f)
        else -> 0f
    }
    val barHeight = if (dragging) 6.dp else 3.dp

    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (dragging && dur > 0) {
            Text(
                "${formatTime((dragFrac * dur).toLong())} / ${formatTime(dur)}",
                color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, style = shadowText,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        // The timeline always runs left to right, even in the Arabic layout.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .pointerInput(player) {
                        detectTapGestures { o -> seekTo((o.x / size.width).coerceIn(0f, 1f)) }
                    }
                    .pointerInput(player) {
                        detectHorizontalDragGestures(
                            onDragStart = { o ->
                                dragging = true
                                dragFrac = (o.x / size.width).coerceIn(0f, 1f)
                                player.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                            },
                            onDragEnd = {
                                player.setSeekParameters(SeekParameters.EXACT)
                                seekTo(dragFrac)
                                pos = (dragFrac * dur).toLong()
                                dragging = false
                            },
                            onDragCancel = {
                                player.setSeekParameters(SeekParameters.EXACT)
                                dragging = false
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                dragFrac = (change.position.x / size.width).coerceIn(0f, 1f)
                                seekTo(dragFrac) // live preview while scrubbing
                            },
                        )
                    },
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(Modifier.fillMaxWidth().height(barHeight).background(Color(0x55FFFFFF)))
                Box(Modifier.fillMaxWidth(frac).height(barHeight).background(Color.White))
            }
        }
    }
}
