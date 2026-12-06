package com.stonx.swipeclean

import android.app.Activity
import android.widget.Toast
import android.net.Uri
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.style.TextDirection
import androidx.media3.exoplayer.SeekParameters
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.clickable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.filled.Menu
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
import androidx.compose.ui.draw.clip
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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
fun FeedScreen(
    state: FeedState,
    pager: PagerState,
    openTrash: () -> Unit,
    openCategories: () -> Unit,
    openDownload: () -> Unit,
    openRoom: () -> Unit,
    backFromCategory: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var showNotes by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var showMove by remember { mutableStateOf(false) }
    var showShareOptions by remember { mutableStateOf(false) }
    var fullscreen by remember { mutableStateOf(false) }

    val activeItem = state.currentItem
    LaunchedEffect(activeItem?.path, activeItem?.isVideo) {
        if (activeItem == null || !activeItem.isVideo) fullscreen = false
    }

    val activity = ctx as? Activity
    DisposableEffect(fullscreen) {
        if (fullscreen && activity != null) {
            val win = activity.window
            val ctrl = WindowCompat.getInsetsController(win, win.decorView)
            ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            ctrl.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (fullscreen && activity != null) {
                val win = activity.window
                val ctrl = WindowCompat.getInsetsController(win, win.decorView)
                ctrl.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    if (state.filter != CategoryKey.All) BackHandler(onBack = backFromCategory)
    BackHandler(enabled = fullscreen) { fullscreen = false }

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
        LaunchedEffect(msg, state.messageSeq) {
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
                userScrollEnabled = !fullscreen,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                state.items.getOrNull(page)?.let { item ->
                    FeedPage(
                        item = item,
                        active = page == pager.settledPage,
                        fullscreen = fullscreen,
                        onToggleFullscreen = { fullscreen = !fullscreen },
                        onLike = { state.toggleLike(item.path) },
                    )
                }
            }
        }

        // ---- top bar ----
        if (!fullscreen) Box(Modifier.fillMaxWidth().safeDrawingPadding().padding(horizontal = 12.dp)) {
            Text(
                "Stonx Reel",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                style = shadowText,
                modifier = Modifier.align(AbsoluteAlignment.TopRight).padding(top = 8.dp),
            )
            // Trash, then search to its right (physical order, also in the Arabic layout).
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(Modifier.align(AbsoluteAlignment.TopLeft), verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Filled.Menu, "القائمة", tint = Color.White)
                        }
                        // Restore Arabic direction inside the menu.
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text("الفئات") },
                                    leadingIcon = { Icon(CategoryIcon, null) },
                                    onClick = {
                                        menuOpen = false
                                        openCategories()
                                    },
                                )
                                HorizontalDivider(color = Color(0x22FFFFFF))
                                DropdownMenuItem(
                                    text = { Text("التنزيل") },
                                    leadingIcon = { Icon(DownloadIcon, null) },
                                    trailingIcon = {
                                        if (Downloads.activeCount > 0) Badge { Text("${Downloads.activeCount}") }
                                    },
                                    onClick = {
                                        menuOpen = false
                                        openDownload()
                                    },
                                )
                                HorizontalDivider(color = Color(0x22FFFFFF))
                                DropdownMenuItem(
                                    text = { Text("السينما") },
                                    leadingIcon = { Icon(com.stonx.swipeclean.room.RoomIcon, null) },
                                    trailingIcon = {
                                        if (com.stonx.swipeclean.room.Room.running) Badge(containerColor = Color(0xFF4CAF50)) { Text("●") }
                                    },
                                    onClick = {
                                        menuOpen = false
                                        openRoom()
                                    },
                                )
                                HorizontalDivider(color = Color(0x22FFFFFF))
                                DropdownMenuItem(
                                    text = { Text("سلة المحذوفات") },
                                    leadingIcon = { Icon(Icons.Filled.Delete, null) },
                                    trailingIcon = {
                                        if (state.trash.isNotEmpty()) Badge { Text("${state.trash.size}") }
                                    },
                                    onClick = {
                                        menuOpen = false
                                        openTrash()
                                    },
                                )
                            }
                        }
                    }
                    IconButton(onClick = { showSearch = true }) {
                        Icon(Icons.Filled.Search, "بحث في التعليقات", tint = Color.White)
                    }
                }
            }
            if (state.filter != CategoryKey.All) {
                Row(
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 8.dp)
                        .background(Color(0x99000000), CircleShape)
                        .clickable { state.showAll() }
                        .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(state.filter.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Icon(Icons.Filled.Close, "عرض الكل", tint = Color.White, modifier = Modifier.padding(start = 6.dp).size(16.dp))
                }
            }
        }

        // ---- side buttons, on the physical right like TikTok ----
        if (!state.loading && !fullscreen) {
            Column(
                Modifier
                    .align(AbsoluteAlignment.BottomRight)
                    .safeDrawingPadding()
                    .absolutePadding(right = 10.dp, bottom = 96.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val item = state.currentItem
                val liked = item != null && state.liked[item.path] == true
                SideButton(
                    if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "أحببته",
                    tint = if (liked) Color(0xFFD4153A) else Color.White,
                    enabled = item != null,
                ) { item?.let { state.toggleLike(it.path) } }

                SideButton(
                    CommentIcon, "تعليقات",
                    badge = item?.let { state.notes[it.path]?.size } ?: 0,
                    enabled = item != null,
                ) { showNotes = true }

                SideButton(Icons.Filled.Share, "مشاركة", enabled = item != null) {
                    item?.let {
                        val hasNotes = state.notes[it.path].orEmpty().any { n -> n.text.isNotBlank() }
                        if (hasNotes) showShareOptions = true else shareFile(ctx, it)
                    }
                }

                SideButton(
                    Icons.Filled.Refresh, "استرجاع",
                    badge = state.restorable,
                    enabled = state.restorable > 0,
                ) { scope.launch { state.restoreLast() } }

                SideButton(MoveIcon, "نقل", enabled = item != null) { showMove = true }

                SideButton(
                    Icons.Filled.Delete, "حذف",
                    tint = Color(0xFFFF5252),
                    enabled = item != null,
                ) { scope.launch { state.deleteCurrent() } }
            }
        }

        state.message?.let {
            Text(
                it,
                color = Color.White,
                fontSize = 13.sp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .safeDrawingPadding()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .background(if (state.messageOk) Color(0xDD26262B) else Color(0xCCE53935), CircleShape)
                    .padding(horizontal = 16.dp, vertical = 7.dp),
            )
        }

        // Drawn over the feed (not a separate window) so it rises with the keyboard.
        val sheetItem = state.currentItem
        CommentsSheet(state, sheetItem, visible = showNotes && sheetItem != null) { showNotes = false }
        MoveSheet(state, sheetItem, visible = showMove && sheetItem != null) { showMove = false }
        ShareOptionsSheet(state, sheetItem, visible = showShareOptions && sheetItem != null) { showShareOptions = false }
        CommentSearch(state, visible = showSearch) { showSearch = false }
    }
}

@Composable
private fun SideButton(
    icon: ImageVector,
    description: String,
    tint: Color = Color.White,
    badge: Int = 0,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    BadgedBox(badge = { if (badge > 0) Badge { Text("$badge") } }) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.size(44.dp).background(Color(0x44000000), CircleShape),
        ) {
            Icon(
                icon, description,
                tint = tint.copy(alpha = if (enabled) 1f else 0.4f),
                modifier = Modifier.size(26.dp),
            )
        }
    }
}

/** Folder with an arrow cut out of it. */
internal val MoveIcon: ImageVector = ImageVector.Builder("move", 24.dp, 24.dp, 24f, 24f)
    .addPath(
        addPathNodes(
            "M10,4H4c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V8c0,-1.1 -0.9,-2 -2,-2h-8l-2,-2z" +
                "M13,9.5l4,3.5 -4,3.5V14.5H8v-3h5z"
        ),
        fill = SolidColor(Color.White),
        pathFillType = PathFillType.EvenOdd,
    )
    .build()

/** Rounded speech bubble with three dots cut out of it. */
internal val CommentIcon: ImageVector = ImageVector.Builder("comment", 24.dp, 24.dp, 24f, 24f)
    .addPath(
        addPathNodes(
            "M12,2.5C6.48,2.5 2,6.3 2,11c0,2.4 1.17,4.57 3.05,6.12L4.2,21.4l4.5,-2.1" +
                "c1.04,0.3 2.15,0.45 3.3,0.45 5.52,0 10,-3.8 10,-8.5S17.52,2.5 12,2.5z" +
                "M7.5,9.6a1.4,1.4 0 1,1 0,2.8a1.4,1.4 0 1,1 0,-2.8z" +
                "M12,9.6a1.4,1.4 0 1,1 0,2.8a1.4,1.4 0 1,1 0,-2.8z" +
                "M16.5,9.6a1.4,1.4 0 1,1 0,2.8a1.4,1.4 0 1,1 0,-2.8z"
        ),
        fill = SolidColor(Color.White),
        pathFillType = PathFillType.EvenOdd,
    )
    .build()

/** Pause bars icon (avoids needing material-icons-extended). */
private val PauseIcon: ImageVector = ImageVector.Builder("pause", 24.dp, 24.dp, 24f, 24f)
    .addPath(
        addPathNodes("M6,5h4v14H6zM14,5h4v14h-4z"),
        fill = SolidColor(Color.White),
        pathFillType = PathFillType.NonZero,
    )
    .build()

/** Phone outline with a rotation arrow, matching TikTok's fullscreen toggle icon. */
private val RotateScreenIcon: ImageVector = ImageVector.Builder("rotate_screen", 24.dp, 24.dp, 24f, 24f)
    .addPath(
        addPathNodes(
            "M6,4h6a2,2 0 0,1 2,2v12a2,2 0 0,1 -2,2H6a2,2 0 0,1 -2,-2V6a2,2 0 0,1 2,-2z" +
                "M6.2,5.8h5.6a0.4,0.4 0 0,1 0.4,0.4v11.6a0.4,0.4 0 0,1 -0.4,0.4H6.2a0.4,0.4 0 0,1 -0.4,-0.4V6.2a0.4,0.4 0 0,1 0.4,-0.4z"
        ),
        fill = SolidColor(Color.White),
        pathFillType = PathFillType.EvenOdd,
    )
    .addPath(
        addPathNodes(
            "M15.8,5.2c2.6,0.4 4.6,2.6 4.7,5.3h1.3l-2.1,2.5l-2.1,-2.5h1.3c-0.1,-1.8 -1.4,-3.3 -3.1,-3.7z"
        ),
        fill = SolidColor(Color.White),
        pathFillType = PathFillType.NonZero,
    )
    .build()

/**
 * One page of the feed. Gestures, like TikTok:
 * tap = pause/play (videos), double tap = like (with a heart where you tapped),
 * hold on the left or right edge = 2× speed while held (videos).
 */
@Composable
private fun FeedPage(
    item: MediaItem,
    active: Boolean,
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onLike: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var paused by remember(item.path) { mutableStateOf(false) }
    var fast by remember(item.path) { mutableStateOf(false) }
    var heartAt by remember(item.path) { mutableStateOf<Offset?>(null) }
    var heartKey by remember(item.path) { mutableIntStateOf(0) }
    var seekReq by remember(item.path) { mutableStateOf<SeekRequest?>(null) }
    var fsControls by remember(item.path, fullscreen) { mutableStateOf(fullscreen) }
    var fsInteraction by remember(item.path, fullscreen) { mutableIntStateOf(0) }
    val playing = item.isVideo && active

    LaunchedEffect(fullscreen, fsControls, paused, fsInteraction) {
        if (fullscreen && fsControls && !paused) {
            delay(3000)
            fsControls = false
        }
    }

    val gestures: @Composable () -> Unit = {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(item.path, playing, fullscreen) {
                    detectTapGestures(
                        onTap = {
                            if (playing) {
                                if (fullscreen) {
                                    fsControls = !fsControls
                                    if (fsControls) fsInteraction++
                                } else {
                                    paused = !paused
                                }
                            }
                        },
                        onDoubleTap = { o ->
                            val left = o.x < size.width * 0.3f
                            val right = o.x > size.width * 0.7f
                            if (playing && (left || right)) {
                                // Like YouTube: left side back 10 s, right side forward 10 s.
                                seekReq = SeekRequest(if (right) 10_000 else -10_000, (seekReq?.id ?: 0) + 1)
                                if (fullscreen && fsControls) fsInteraction++
                            } else {
                                onLike()
                                heartAt = o
                                heartKey++
                            }
                        },
                        onLongPress = { /* handled in onPress; stops a hold from counting as a tap */ },
                        onPress = { o ->
                            val edge = o.x < size.width * 0.3f || o.x > size.width * 0.7f
                            if (playing && edge) {
                                val hold = scope.launch {
                                    delay(350)
                                    fast = true
                                }
                                tryAwaitRelease()
                                hold.cancel()
                                fast = false
                            }
                        },
                    )
                }
        )
    }

    // Rotate only the video stage in-place inside the portrait Activity so the rest of the app never flips.
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        val stageMod = if (fullscreen) {
            Modifier
                .requiredSize(width = maxHeight, height = maxWidth)
                .graphicsLayer { rotationZ = 90f }
        } else {
            Modifier.fillMaxSize()
        }
        val showFsOverlay = fsControls || paused
        Box(stageMod, contentAlignment = Alignment.Center) {
            if (playing) {
                FeedVideo(
                    path = item.path,
                    paused = paused,
                    fast = fast,
                    seekReq = seekReq,
                    fullscreen = fullscreen,
                    showFsControls = showFsOverlay,
                    onScrubTouch = {
                        fsControls = true
                        fsInteraction++
                    },
                    onToggleFullscreen = onToggleFullscreen,
                    overlay = gestures,
                )
            } else {
                AsyncImage(
                    model = File(item.path),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )
                gestures()
            }

            if (playing && !fullscreen && paused) {
                Icon(
                    Icons.Filled.PlayArrow, "تشغيل",
                    tint = Color.White,
                    modifier = Modifier
                        .size(80.dp)
                        .background(Color(0x66000000), CircleShape)
                        .padding(12.dp),
                )
            }
            AnimatedVisibility(
                visible = playing && fullscreen && showFsOverlay,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                IconButton(
                    onClick = {
                        paused = !paused
                        fsControls = true
                        fsInteraction++
                    },
                    modifier = Modifier
                        .size(72.dp)
                        .background(Color(0x66000000), CircleShape),
                ) {
                    Icon(
                        if (paused) Icons.Filled.PlayArrow else PauseIcon,
                        if (paused) "تشغيل" else "إيقاف",
                        tint = Color.White,
                        modifier = Modifier.size(44.dp),
                    )
                }
            }
            seekReq?.let { SeekFlash(it) }
            heartAt?.let { HeartBurst(it, heartKey) }

            if (fast) {
                Row(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .then(if (fullscreen) Modifier.padding(bottom = 28.dp) else Modifier.safeDrawingPadding().padding(bottom = 48.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("السرعة: 2x", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, style = shadowText)
                    Icon(
                        Icons.Filled.PlayArrow, null,
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.padding(start = 8.dp).size(16.dp).graphicsLayer { scaleX = -1f },
                    )
                }
            } else if (!fullscreen) Column(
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
}

private data class SeekRequest(val deltaMs: Long, val id: Int)

/** "10 »»" / "«« 10" bubble on the side that was double-tapped. */
@Composable
private fun BoxScope.SeekFlash(req: SeekRequest) {
    var visible by remember(req.id) { mutableStateOf(true) }
    LaunchedEffect(req.id) {
        delay(650)
        visible = false
    }
    if (!visible) return
    val forward = req.deltaMs > 0
    Text(
        if (forward) "10 »»" else "«« 10",
        color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
        style = TextStyle(textDirection = TextDirection.Ltr),
        modifier = Modifier
            .align(if (forward) AbsoluteAlignment.CenterRight else AbsoluteAlignment.CenterLeft)
            .padding(horizontal = 32.dp)
            .background(Color(0x55000000), CircleShape)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

/** A heart that pops and fades where the user double-tapped. */
@Composable
private fun BoxScope.HeartBurst(at: Offset, key: Int) {
    val anim = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { anim.animateTo(1f, tween(700)) }
    val p = anim.value
    if (p >= 1f) return
    val sizePx = with(LocalDensity.current) { 96.dp.toPx() }
    Icon(
        Icons.Filled.Favorite, null,
        tint = Color(0xFFD4153A),
        modifier = Modifier
            .align(AbsoluteAlignment.TopLeft)
            .absoluteOffset { IntOffset((at.x - sizePx / 2).toInt(), (at.y - sizePx / 2).toInt()) }
            .size(96.dp)
            .graphicsLayer {
                val grow = if (p < 0.3f) 0.6f + p / 0.3f * 0.6f else 1.2f - (p - 0.3f) * 0.3f
                scaleX = grow
                scaleY = grow
                alpha = if (p < 0.6f) 1f else 1f - (p - 0.6f) / 0.4f
                translationY = -p * 60f
            },
    )
}

/** The video of the current page: plays on its own; [overlay] sits between the video and the seek bar. */
@Composable
private fun FeedVideo(
    path: String,
    paused: Boolean,
    fast: Boolean,
    seekReq: SeekRequest?,
    fullscreen: Boolean,
    showFsControls: Boolean,
    onScrubTouch: () -> Unit,
    onToggleFullscreen: () -> Unit,
    overlay: @Composable () -> Unit,
) {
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
    var firstFrame by remember(path) { mutableStateOf(false) }
    var ratio by remember(path) { mutableFloatStateOf(0f) }

    LaunchedEffect(player, paused) { player.playWhenReady = !paused }
    LaunchedEffect(player, fast) { player.setPlaybackSpeed(if (fast) 2f else 1f) }
    LaunchedEffect(player, seekReq) {
        seekReq ?: return@LaunchedEffect
        val end = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        player.seekTo((player.currentPosition + seekReq.deltaMs).coerceIn(0L, end))
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    val rot = videoSize.unappliedRotationDegrees
                    val w = if (rot == 90 || rot == 270) videoSize.height else videoSize.width
                    val h = if (rot == 90 || rot == 270) videoSize.width else videoSize.height
                    ratio = w * videoSize.pixelWidthHeightRatio / h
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

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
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
        overlay()
        // TikTok-style fullscreen pill shown right underneath landscape videos only.
        if (!fullscreen && ratio > 1.05f) {
            val videoH = (maxWidth / ratio).coerceAtMost(maxHeight)
            val btnTop = ((maxHeight + videoH) / 2 + 16.dp).coerceAtMost((maxHeight - 130.dp).coerceAtLeast(16.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = btnTop)
                    .clip(CircleShape)
                    .background(Color(0xCC1E1E22))
                    .border(1.dp, Color(0x33FFFFFF), CircleShape)
                    .clickable(onClick = onToggleFullscreen)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                Icon(RotateScreenIcon, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Text("شاشة كاملة", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
        AnimatedVisibility(
            visible = fullscreen && showFsControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopStart),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .padding(horizontal = 24.dp, vertical = 14.dp)
                    .clip(CircleShape)
                    .background(Color(0x991E1E22))
                    .border(1.dp, Color(0x33FFFFFF), CircleShape)
                    .clickable(onClick = onToggleFullscreen)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Icon(RotateScreenIcon, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Text("تصغير", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
        AnimatedVisibility(
            visible = !fullscreen || showFsControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            SeekBar(
                player = player,
                onTouch = { if (fullscreen) onScrubTouch() },
                modifier = if (fullscreen) {
                    Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                } else {
                    Modifier.safeDrawingPadding().padding(bottom = 2.dp)
                },
            )
        }
    }
}

private fun formatTime(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/** Thin TikTok-style progress bar: tap to jump, drag to scrub. Grows while dragging. */
@Composable
private fun SeekBar(player: ExoPlayer, modifier: Modifier, onTouch: () -> Unit = {}) {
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
                        detectTapGestures { o ->
                            onTouch()
                            seekTo((o.x / size.width).coerceIn(0f, 1f))
                        }
                    }
                    .pointerInput(player) {
                        detectHorizontalDragGestures(
                            onDragStart = { o ->
                                onTouch()
                                dragging = true
                                dragFrac = (o.x / size.width).coerceIn(0f, 1f)
                                player.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                            },
                            onDragEnd = {
                                onTouch()
                                player.setSeekParameters(SeekParameters.EXACT)
                                seekTo(dragFrac)
                                pos = (dragFrac * dur).toLong()
                                dragging = false
                            },
                            onDragCancel = {
                                onTouch()
                                player.setSeekParameters(SeekParameters.EXACT)
                                dragging = false
                            },
                            onHorizontalDrag = { change, _ ->
                                change.consume()
                                onTouch()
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
