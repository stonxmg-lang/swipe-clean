package com.stonx.swipeclean

import android.net.Uri
import android.view.TextureView
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

private val KeepGreen = Color(0xFF43A047)
private val TrashRed = Color(0xFFE53935)

private class CardAnim {
    val x = Animatable(0f)
    val y = Animatable(0f)
    var busy = false
}

@Composable
fun SwipeScreen(state: SortState, openTrash: () -> Unit) {
    val scope = rememberCoroutineScope()
    val cur = state.current
    val anim = remember(state.index, cur?.path) { CardAnim() }
    var widthPx by remember { mutableFloatStateOf(1000f) }

    // Right = keep, left = trash.
    fun fling(right: Boolean) {
        val item = cur ?: return
        if (anim.busy) return
        anim.busy = true
        scope.launch {
            anim.x.animateTo(if (right) widthPx * 1.5f else -widthPx * 1.5f, tween(220))
            if (right) state.keep(item) else state.discard(item)
        }
    }

    fun settleBack() {
        scope.launch {
            launch { anim.x.animateTo(0f, spring()) }
            anim.y.animateTo(0f, spring())
        }
    }

    state.message?.let { msg ->
        LaunchedEffect(msg) {
            kotlinx.coroutines.delay(2500)
            state.message = null
        }
    }

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        // ---- top bar ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("فرز", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(12.dp))
            if (!state.loading) {
                Text("متبقي ${state.remaining}", color = Color.Gray, fontSize = 14.sp)
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { scope.launch { state.undo() } }, enabled = state.canUndo) {
                Text("تراجع")
            }
            BadgedBox(badge = {
                if (state.trash.isNotEmpty()) Badge { Text("${state.trash.size}") }
            }) {
                IconButton(onClick = openTrash) { Icon(Icons.Filled.Delete, "السلة") }
            }
        }

        state.message?.let {
            Text(it, color = TrashRed, modifier = Modifier.padding(vertical = 4.dp))
        }

        // ---- card stack ----
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            val w = constraints.maxWidth.toFloat()
            if (widthPx != w) widthPx = w
            when {
                state.loading -> CircularProgressIndicator()
                cur == null -> Text(
                    "خلصت كل الصور والفيديوهات 🎉\nافتح السلة لو تبي تحذفها نهائيًا.",
                    textAlign = TextAlign.Center,
                )
                else -> {
                    state.next?.let { nxt ->
                        key(nxt.path) {
                            MediaCard(
                                nxt, isTop = false,
                                Modifier.fillMaxSize().graphicsLayer {
                                    val p = (abs(anim.x.value) / widthPx).coerceIn(0f, 1f)
                                    scaleX = 0.92f + 0.08f * p
                                    scaleY = scaleX
                                },
                            )
                        }
                    }
                    key(state.index, cur.path) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    translationX = anim.x.value
                                    translationY = anim.y.value
                                    rotationZ = anim.x.value / widthPx * 12f
                                }
                                .pointerInput(state.index) {
                                    detectDragGestures(
                                        onDragEnd = {
                                            if (abs(anim.x.value) > widthPx * 0.28f) fling(anim.x.value > 0)
                                            else settleBack()
                                        },
                                        onDragCancel = { settleBack() },
                                        onDrag = { change, d ->
                                            change.consume()
                                            scope.launch {
                                                anim.x.snapTo(anim.x.value + d.x)
                                                anim.y.snapTo(anim.y.value + d.y)
                                            }
                                        },
                                    )
                                }
                        ) {
                            MediaCard(cur, isTop = true, Modifier.fillMaxSize())
                            SwipeHint(anim.x.value / widthPx)
                        }
                    }
                }
            }
        }

        // ---- buttons (always physical left = trash, right = keep) ----
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                RoundButton(Icons.Filled.Close, TrashRed, "حذف", enabled = cur != null) { fling(false) }
                RoundButton(Icons.Filled.Check, KeepGreen, "احتفاظ", enabled = cur != null) { fling(true) }
            }
        }
    }
}

@Composable
private fun SwipeHint(progress: Float) {
    val a = (abs(progress) * 3f).coerceIn(0f, 1f)
    if (a <= 0f) return
    val keep = progress > 0
    Box(Modifier.fillMaxSize().padding(24.dp)) {
        Text(
            if (keep) "احتفاظ" else "حذف",
            color = if (keep) KeepGreen else TrashRed,
            fontSize = 28.sp,
            fontWeight = FontWeight.Black,
            modifier = Modifier
                .align(if (keep) Alignment.TopStart else Alignment.TopEnd)
                .graphicsLayer { alpha = a; rotationZ = if (keep) -12f else 12f }
                .border(3.dp, if (keep) KeepGreen else TrashRed, RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun RoundButton(icon: ImageVector, color: Color, label: String, enabled: Boolean, onClick: () -> Unit) {
    FilledIconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(72.dp),
        colors = IconButtonDefaults.filledIconButtonColors(containerColor = color),
    ) {
        Icon(icon, label, tint = Color.White, modifier = Modifier.size(36.dp))
    }
}

private val dateFmt = SimpleDateFormat("d MMMM yyyy", Locale("ar"))

@Composable
fun MediaCard(item: MediaItem, isTop: Boolean, modifier: Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(24.dp))
            .background(Color(0xFF111111))
    ) {
        if (item.isVideo) {
            VideoContent(item, isTop)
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
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                .padding(16.dp)
        ) {
            Text(dateFmt.format(Date(item.date)), color = Color.White, fontWeight = FontWeight.Bold)
            Text(
                (if (item.isVideo) "فيديو" else "صورة") + " • " + File(item.path).name,
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 12.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun VideoContent(item: MediaItem, isTop: Boolean) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (isTop) {
            TopVideo(item.path)
        } else {
            Thumbnail(item.path)
        }
    }
}

@Composable
private fun Thumbnail(path: String) {
    AsyncImage(
        model = File(path),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize(),
    )
}

/**
 * The player is prepared as soon as the video reaches the top of the stack, so a tap only
 * has to call play(). TextureView draws in the normal view layer, above the card background.
 */
@Composable
private fun TopVideo(path: String) {
    val ctx = LocalContext.current
    val player = remember(path) {
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1_000, 5_000, 150, 300)
            .build()
        ExoPlayer.Builder(ctx).setLoadControl(loadControl).build().apply {
            setMediaItem(androidx.media3.common.MediaItem.fromUri(Uri.fromFile(File(path))))
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = false
            prepare()
        }
    }
    var playing by remember(path) { mutableStateOf(false) }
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

    AndroidView(
        factory = { c -> TextureView(c).also { player.setVideoTextureView(it) } },
        modifier = if (ratio > 0f) Modifier.aspectRatio(ratio) else Modifier.fillMaxSize(),
    )
    if (!firstFrame) Thumbnail(path)
    if (!playing) {
        Icon(
            Icons.Filled.PlayArrow, "تشغيل",
            tint = Color.White,
            modifier = Modifier
                .size(80.dp)
                .background(Color(0x88000000), CircleShape)
                .padding(12.dp),
        )
    }
    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(path) {
                detectTapGestures {
                    playing = !playing
                    player.playWhenReady = playing
                }
            }
    )
}
