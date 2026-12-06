package com.stonx.swipeclean

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.LaunchedEffect
import coil.compose.AsyncImage
import java.io.File

private val PageBg = Color(0xFF101012)
private val CardBg = Color(0xFF1E1E22)
private val SheetBg = Color(0xFF161618)
private val FieldBg = Color(0xFF2A2A2E)
private val Accent = Color(0xFFFE2C55)

/** Four rounded tiles, like albums in a gallery: the categories icon. */
internal val CategoryIcon: ImageVector = ImageVector.Builder("category", 24.dp, 24.dp, 24f, 24f)
    .addPath(
        addPathNodes(
            "M5,3h4a2,2 0 0 1 2,2v4a2,2 0 0 1 -2,2h-4a2,2 0 0 1 -2,-2v-4a2,2 0 0 1 2,-2z" +
                "M15,3h4a2,2 0 0 1 2,2v4a2,2 0 0 1 -2,2h-4a2,2 0 0 1 -2,-2v-4a2,2 0 0 1 2,-2z" +
                "M5,13h4a2,2 0 0 1 2,2v4a2,2 0 0 1 -2,2h-4a2,2 0 0 1 -2,-2v-4a2,2 0 0 1 2,-2z" +
                "M15,13h4a2,2 0 0 1 2,2v4a2,2 0 0 1 -2,2h-4a2,2 0 0 1 -2,-2v-4a2,2 0 0 1 2,-2z"
        ),
        fill = SolidColor(Color.White),
        pathFillType = PathFillType.NonZero,
    )
    .build()

private fun emptyHint(key: CategoryKey): String = when (key) {
    CategoryKey.Favorites -> "اضغط ❤️ أو ضغطتين على أي صورة، وتنضاف هنا"
    CategoryKey.Downloads -> "ما فيه ملفات في مجلد التنزيلات"
    CategoryKey.Cinema -> "انقل فيديوهات للسينما من زر النقل، عشان تختارها بسرعة لما تشغّل السينما"
    is CategoryKey.Custom -> "انقل ملفات لهذي الفئة من زر النقل"
    else -> "ما فيه ملفات هنا"
}

// ---------- categories page (laid out like the gallery's albums) ----------

private val countFmt = java.text.NumberFormat.getIntegerInstance(java.util.Locale.US)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CategoriesScreen(state: FeedState, open: (CategoryKey) -> Unit, openFile: (String) -> Unit, openVault: () -> Unit) {
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Category?>(null) }
    var deleting by remember { mutableStateOf<Category?>(null) }
    var moreMenu by remember { mutableStateOf(false) }
    var gridMenu by remember { mutableStateOf(false) }
    val (cols, setCols) = rememberColumns("category_columns", 3)
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val maxCols = if (LocalConfiguration.current.screenWidthDp >= 600) 7 else 5
    // Search here looks for categories by name (letters in order, any letter form).
    val keys = (CategoryKey.builtIn + state.customCategories.map { CategoryKey.Custom(it) })
        .filter { !searching || query.isBlank() || match(it.title, query) != null }
    if (searching) BackHandler { searching = false; query = "" }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(PageBg).safeDrawingPadding()) {
        if (searching) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 17.sp),
                    cursorBrush = SolidColor(Accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    decorationBox = { inner ->
                        Row(
                            Modifier.fillMaxWidth().background(FieldBg, RoundedCornerShape(24.dp))
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Filled.Search, null, tint = Color.Gray, modifier = Modifier.size(20.dp))
                            Box(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                                if (query.isEmpty()) Text("ابحث عن فئة…", color = Color.Gray, fontSize = 17.sp)
                                inner()
                            }
                        }
                    },
                )
                RoundButton({ searching = false; query = "" }) { Icon(Icons.Filled.Close, "إغلاق البحث", tint = Color.White) }
            }
            LaunchedEffect(Unit) { focus.requestFocus() }
        } else {
            BigHeader("الفئات") {
                RoundButton({ searching = true }) { Icon(Icons.Filled.Search, "بحث عن فئة", tint = Color.White) }
                Box {
                    RoundButton({ moreMenu = true }) { Icon(Icons.Filled.MoreVert, "خيارات", tint = Color.White) }
                    DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("الخزانة الخاصة") },
                            leadingIcon = { Icon(Icons.Filled.Lock, null, tint = Accent) },
                            onClick = { moreMenu = false; openVault() },
                        )
                        HorizontalDivider(color = Color(0x22FFFFFF))
                        DropdownMenuItem(
                            text = { Text("إضافة فئة جديدة") },
                            leadingIcon = { Icon(Icons.Filled.Add, null) },
                            onClick = { moreMenu = false; creating = true },
                        )
                        HorizontalDivider(color = Color(0x22FFFFFF))
                        DropdownMenuItem(
                            text = { Text("حجم الشبكة") },
                            leadingIcon = { Icon(CategoryIcon, null, modifier = Modifier.size(20.dp)) },
                            trailingIcon = { Text("$cols", color = Color.Gray, fontSize = 13.sp) },
                            onClick = { moreMenu = false; gridMenu = true },
                        )
                    }
                    GridSizeMenu(
                        expanded = gridMenu,
                        cols = cols,
                        max = maxCols,
                        setCols = setCols,
                        onDismiss = { gridMenu = false },
                    )
                }
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(cols),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            items(keys, key = { k -> (k as? CategoryKey.Custom)?.category?.id ?: k.title }) { k ->
                val files = state.itemsOf(k)
                var menu by remember { mutableStateOf(false) }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(22.dp))
                            .background(CardBg)
                            .combinedClickable(
                                onClick = { open(k) },
                                onLongClick = { if (k is CategoryKey.Custom) menu = true },
                            )
                    ) {
                        files.firstOrNull()?.let {
                            AsyncImage(
                                model = File(it.path), contentDescription = null,
                                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                            )
                        } ?: Icon(
                            CategoryIcon, null, tint = Color(0x33FFFFFF),
                            modifier = Modifier.align(Alignment.Center).size(34.dp),
                        )
                        if (k is CategoryKey.Custom) {
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("إعادة تسمية") }, onClick = {
                                    menu = false
                                    renaming = k.category
                                })
                                HorizontalDivider()
                                DropdownMenuItem(text = { Text("حذف الفئة", color = Color(0xFFE53935)) }, onClick = {
                                    menu = false
                                    deleting = k.category
                                })
                            }
                        }
                    }
                    Text(
                        k.title, color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Text(countFmt.format(files.size), color = Color.Gray, fontSize = 14.sp)
                }
            }
            if (searching && keys.isEmpty()) item(key = "none") {
                Text("ما فيه فئة بهذا الاسم", color = Color.Gray, modifier = Modifier.padding(top = 24.dp))
            }
        }
    }
    }

    if (creating) NameDialog("فئة جديدة", "", onDismiss = { creating = false }) {
        state.createCategory(it)
        creating = false
    }
    renaming?.let { c ->
        NameDialog("إعادة تسمية", c.name, onDismiss = { renaming = null }) {
            state.renameCategory(c, it)
            renaming = null
        }
    }
    deleting?.let { c ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("حذف فئة \"${c.name}\"؟") },
            text = { Text("الملفات اللي فيها ما تنحذف، بس تطلع من الفئة.") },
            confirmButton = {
                TextButton(onClick = {
                    state.deleteCategory(c)
                    deleting = null
                }) { Text("حذف", color = Color(0xFFE53935)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("إلغاء") } },
        )
    }
}

/** Big title on the start side, round buttons on the end side, like the gallery. */
@Composable
private fun BigHeader(title: String, subtitle: String? = null, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 30.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, color = Color.Gray, fontSize = 14.sp) }
        }
        actions()
    }
}

@Composable
private fun RoundButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.padding(start = 10.dp).size(46.dp).clip(CircleShape).background(FieldBg).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

// ---------- grid size ----------

private const val PREFS = "farz"

/** Columns per row: 3 to 5 on a phone, up to 7 on a tablet-sized screen. Remembered per page. */
@Composable
private fun rememberColumns(prefKey: String, default: Int): Pair<Int, (Int) -> Unit> {
    val ctx = LocalContext.current
    val max = if (LocalConfiguration.current.screenWidthDp >= 600) 7 else 5
    val prefs = remember { ctx.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE) }
    var cols by remember { mutableStateOf(prefs.getInt(prefKey, default).coerceIn(3, max)) }
    return cols to { n: Int ->
        cols = n.coerceIn(3, max)
        prefs.edit().putInt(prefKey, cols).apply()
    }
}

/** n small squares in a row: the icon for "n per row". */
@Composable
private fun RowIcon(n: Int, tint: Color) {
    Canvas(Modifier.size(width = 26.dp, height = 14.dp)) {
        val gap = 2.dp.toPx()
        val w = (size.width - gap * (n - 1)) / n
        repeat(n) { i ->
            drawRoundRect(tint, topLeft = Offset(i * (w + gap), (size.height - w).coerceAtLeast(0f) / 2),
                size = Size(w, w.coerceAtMost(size.height)), cornerRadius = CornerRadius(1.5.dp.toPx()))
        }
    }
}

/** Dropdown menu with per-row column choices, each with its own grid icon. */
@Composable
private fun GridSizeMenu(expanded: Boolean, cols: Int, max: Int, setCols: (Int) -> Unit, onDismiss: () -> Unit) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        Text("في الصف الواحد", color = Color.Gray, fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        (3..max).forEach { n ->
            DropdownMenuItem(
                text = { Text("$n") },
                leadingIcon = { RowIcon(n, if (n == cols) Accent else Color.Gray) },
                trailingIcon = { if (n == cols) Icon(Icons.Filled.Check, null, tint = Accent) },
                onClick = { setCols(n); onDismiss() },
            )
        }
    }
}

/** Round grid button with the per-row choices, each with its own grid icon. */
@Composable
private fun GridSizeButton(cols: Int, setCols: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val max = if (LocalConfiguration.current.screenWidthDp >= 600) 7 else 5
    Box {
        RoundButton({ open = true }) { Icon(CategoryIcon, "حجم الشبكة", tint = Color.White, modifier = Modifier.size(22.dp)) }
        GridSizeMenu(expanded = open, cols = cols, max = max, setCols = setCols, onDismiss = { open = false })
    }
}

// ---------- one category as a grid ----------

/**
 * The category's files as a grid: 4 per row by default, changed with the grid button
 * or by pinching. The choice is remembered.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CategoryGridScreen(state: FeedState, key: CategoryKey, openFile: (String) -> Unit) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val (cols, setCols) = rememberColumns("grid_columns_v2", 4)
    var searching by remember { mutableStateOf(false) }
    val selected = remember(key) { mutableStateListOf<String>() }
    val selecting = selected.isNotEmpty()
    var showMove by remember { mutableStateOf(false) }
    var showShareOptions by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val files = state.itemsOf(key)
    val chosen = files.filter { it.path in selected }
    val gridState = rememberLazyGridState()

    if (selecting) BackHandler { selected.clear() }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(PageBg).safeDrawingPadding()) {
        if (selecting) {
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { selected.clear() }) {
                    Icon(Icons.Filled.Close, "إلغاء التحديد", tint = Color.White)
                }
                Text(
                    "محدد: ${countFmt.format(chosen.size)}",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    modifier = Modifier.weight(1f),
                )
                val allSelected = files.isNotEmpty() && chosen.size == files.size
                TextButton(onClick = {
                    if (allSelected) selected.clear()
                    else {
                        selected.clear()
                        selected.addAll(files.map { it.path })
                    }
                }) {
                    Text(
                        if (allSelected) "إلغاء الكل" else "تحديد الكل",
                        color = Accent,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        } else {
            BigHeader(key.title, subtitle = "${countFmt.format(files.size)} ملف") {
                RoundButton({ searching = true }) { Icon(Icons.Filled.Search, "بحث في تعليقات الفئة", tint = Color.White) }
                GridSizeButton(cols, setCols)
            }
        }
        if (files.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(top = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(CategoryIcon, null, tint = Color(0x33FFFFFF), modifier = Modifier.size(52.dp))
                Text(emptyHint(key), color = Color.Gray, modifier = Modifier.padding(24.dp))
            }
        } else Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(cols),
                modifier = Modifier.fillMaxSize().pointerInput(cols) {
                    // Two fingers: pinch out for bigger tiles (fewer per row), in for smaller.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var zoom = 1f
                        do {
                            val event = awaitPointerEvent()
                            if (event.changes.count { it.pressed } >= 2) {
                                zoom *= event.calculateZoom()
                                if (zoom > 1.35f) { setCols(cols - 1); zoom = 1f }
                                if (zoom < 0.74f) { setCols(cols + 1); zoom = 1f }
                                event.changes.forEach { it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                },
                contentPadding = PaddingValues(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(files, key = { it.path }) { f ->
                    val isSel = f.path in selected
                    Box(
                        Modifier
                            .aspectRatio(1f)
                            .background(CardBg)
                            .then(if (isSel) Modifier.border(2.dp, Accent) else Modifier)
                            .combinedClickable(
                                onClick = {
                                    if (selecting) {
                                        if (isSel) selected.remove(f.path) else selected.add(f.path)
                                    } else {
                                        openFile(f.path)
                                    }
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    if (!isSel) selected.add(f.path)
                                },
                            ),
                    ) {
                        AsyncImage(
                            model = File(f.path), contentDescription = null,
                            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                        )
                        if (f.isVideo) {
                            Icon(
                                Icons.Filled.PlayArrow, null, tint = Color.White,
                                modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).size(if (cols >= 5) 14.dp else 20.dp),
                            )
                        }
                        if (selecting) {
                            Box(
                                Modifier
                                    .align(Alignment.TopStart)
                                    .padding(5.dp)
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(if (isSel) Accent else Color(0x88000000))
                                    .border(1.5.dp, Color.White, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isSel) Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }
            GridFastScroller(gridState = gridState, itemCount = files.size, cols = cols, spacingDp = 2.dp)
        }

        if (selecting && chosen.isNotEmpty()) {
            HorizontalDivider(color = Color(0x22FFFFFF))
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(SheetBg)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GridSelectionAction(
                    icon = Icons.Filled.Share,
                    label = "مشاركة",
                    modifier = Modifier.weight(1f),
                ) {
                    val hasNotes = chosen.any { item ->
                        state.notes[item.path].orEmpty().any { it.text.isNotBlank() }
                    }
                    if (hasNotes) {
                        showShareOptions = true
                    } else {
                        shareFiles(ctx, chosen)
                        selected.clear()
                    }
                }
                GridSelectionAction(
                    icon = MoveIcon,
                    label = "نقل إلى فئة",
                    modifier = Modifier.weight(1f),
                ) { showMove = true }
                GridSelectionAction(
                    icon = Icons.Filled.Delete,
                    label = "حذف",
                    tint = Color(0xFFFF5252),
                    modifier = Modifier.weight(1f),
                ) { confirmDelete = true }
            }
        }
    }
    CommentSearch(state, visible = searching && !selecting, within = key, onOpen = openFile) { searching = false }
    MoveSheet(
        state = state,
        items = chosen,
        visible = showMove && chosen.isNotEmpty(),
        onMoved = { selected.clear() },
        onDismiss = { showMove = false },
    )
    ShareOptionsSheet(
        state = state,
        items = chosen,
        visible = showShareOptions && chosen.isNotEmpty(),
        onShared = { selected.clear() },
        onDismiss = { showShareOptions = false },
    )
    }

    if (confirmDelete && chosen.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(if (chosen.size == 1) "حذف الملف؟" else "حذف ${chosen.size} ملف؟") },
            text = { Text("سيتم نقل الملفات إلى سلة المحذوفات، وتقدر تسترجعها في أي وقت.") },
            confirmButton = {
                TextButton(onClick = {
                    val targets = chosen.toList()
                    confirmDelete = false
                    scope.launch {
                        val n = state.deleteBatch(targets)
                        selected.clear()
                        if (n > 0) {
                            Toast.makeText(
                                ctx,
                                if (n == 1) "تم النقل إلى سلة المحذوفات" else "تم نقل $n ملف إلى سلة المحذوفات",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }) { Text("حذف", color = Color(0xFFE53935)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("إلغاء") } },
        )
    }
}

@Composable
private fun BoxScope.GridFastScroller(
    gridState: LazyGridState,
    itemCount: Int,
    cols: Int,
    spacingDp: Dp,
) {
    if (itemCount <= 0 || cols <= 0) return
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val spacingPx = with(density) { spacingDp.roundToPx() }
    val thumbHeightDp = 46.dp
    val thumbHeightPx = with(density) { thumbHeightDp.toPx() }
    val padPx = with(density) { 8.dp.toPx() }
    val hitPadPx = with(density) { 14.dp.toPx() }

    var trackBoxHeightPx by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var dragThumbY by remember { mutableFloatStateOf(0f) }
    var shown by remember { mutableStateOf(false) }

    val scrollInfo by remember(itemCount, cols, spacingPx) {
        derivedStateOf {
            val layout = gridState.layoutInfo
            val tileH = layout.visibleItemsInfo.firstOrNull()?.size?.height ?: 0
            if (tileH <= 0) {
                Triple(false, 0f, 0)
            } else {
                val rowStep = (tileH + spacingPx).coerceAtLeast(1)
                val totalRows = (itemCount + cols - 1) / cols
                val viewportH = (layout.viewportSize.height - layout.beforeContentPadding - layout.afterContentPadding).coerceAtLeast(1)
                val maxScrollPx = (totalRows * rowStep - spacingPx - viewportH).coerceAtLeast(0)
                if (maxScrollPx <= rowStep) {
                    Triple(false, 0f, 0)
                } else {
                    val curRow = gridState.firstVisibleItemIndex / cols
                    val curPx = curRow * rowStep + gridState.firstVisibleItemScrollOffset
                    val frac = (curPx.toFloat() / maxScrollPx).coerceIn(0f, 1f)
                    Triple(true, frac, maxScrollPx)
                }
            }
        }
    }

    val scrollable = scrollInfo.first
    val scrollFrac = scrollInfo.second
    val maxScrollPx = scrollInfo.third

    LaunchedEffect(gridState.isScrollInProgress, dragging, scrollable) {
        if (!scrollable) {
            shown = false
        } else if (gridState.isScrollInProgress || dragging) {
            shown = true
        } else if (shown) {
            delay(1200)
            shown = false
        }
    }

    val alpha by animateFloatAsState(
        targetValue = if (shown && scrollable) 1f else 0f,
        label = "fastScrollAlpha",
    )

    val maxThumbY = (trackBoxHeightPx - thumbHeightPx - padPx * 2f).coerceAtLeast(1f)
    val activeFrac = if (dragging) (dragThumbY / maxThumbY).coerceIn(0f, 1f) else scrollFrac
    val thumbOffsetPx = padPx + activeFrac * maxThumbY
    val displayPos = ((activeFrac * (itemCount - 1)).roundToInt() + 1).coerceIn(1, itemCount)

    val latestShown by rememberUpdatedState(shown && scrollable)
    val latestThumbTop by rememberUpdatedState(thumbOffsetPx)
    val latestMaxThumbY by rememberUpdatedState(maxThumbY)
    val latestMaxScrollPx by rememberUpdatedState(maxScrollPx)
    val latestCols by rememberUpdatedState(cols)
    val latestItemCount by rememberUpdatedState(itemCount)

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            Modifier
                .align(Alignment.TopStart)
                .fillMaxHeight()
                .width(180.dp)
                .onSizeChanged { trackBoxHeightPx = it.height.toFloat() },
        ) {
            // Stationary hit column on the physical left edge; only consumes touches on the thumb pill.
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .fillMaxHeight()
                    .width(48.dp)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (!latestShown) return@awaitEachGesture
                            val top = latestThumbTop
                            if (down.position.y < top - hitPadPx || down.position.y > top + thumbHeightPx + hitPadPx) {
                                return@awaitEachGesture
                            }
                            down.consume()
                            val grabOffset = down.position.y - top
                            dragThumbY = (top - padPx).coerceIn(0f, latestMaxThumbY)
                            dragging = true
                            var scrollJob: Job? = null
                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!ch.pressed) {
                                        ch.consume()
                                        break
                                    }
                                    ch.consume()
                                    val newThumbY = (ch.position.y - padPx - grabOffset).coerceIn(0f, latestMaxThumbY)
                                    dragThumbY = newThumbY
                                    val frac = (newThumbY / latestMaxThumbY).coerceIn(0f, 1f)
                                    val mScroll = latestMaxScrollPx
                                    val c = latestCols
                                    val count = latestItemCount
                                    val tileH = gridState.layoutInfo.visibleItemsInfo.firstOrNull()?.size?.height ?: 1
                                    val rowStep = (tileH + spacingPx).coerceAtLeast(1)
                                    val targetPx = (frac * mScroll).roundToInt().coerceIn(0, mScroll)
                                    val totalRows = (count + c - 1) / c
                                    val targetRow = (targetPx / rowStep).coerceIn(0, (totalRows - 1).coerceAtLeast(0))
                                    val targetOff = (targetPx - targetRow * rowStep).coerceAtLeast(0)
                                    val targetIdx = (targetRow * c).coerceIn(0, (count - 1).coerceAtLeast(0))
                                    scrollJob?.cancel()
                                    scrollJob = scope.launch { gridState.scrollToItem(targetIdx, targetOff) }
                                }
                            } finally {
                                dragging = false
                            }
                        }
                    },
            )

            if (alpha > 0.01f) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .offset { IntOffset(with(density) { 8.dp.roundToPx() }, thumbOffsetPx.roundToInt()) }
                        .alpha(alpha),
                ) {
                    Column(
                        modifier = Modifier
                            .size(width = 28.dp, height = thumbHeightDp)
                            .clip(CircleShape)
                            .background(Color(0xE6222226))
                            .border(
                                width = if (dragging) 1.5.dp else 1.dp,
                                color = if (dragging) Accent else Color(0x38FFFFFF),
                                shape = CircleShape,
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(Icons.Filled.KeyboardArrowUp, null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Icon(Icons.Filled.KeyboardArrowDown, null, tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${countFmt.format(displayPos)} / ${countFmt.format(itemCount)}",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0xD91A1A1E))
                            .border(1.dp, Color(0x28FFFFFF), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun GridSelectionAction(
    icon: ImageVector,
    label: String,
    tint: Color = Color.White,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = tint, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onDone: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it },
                singleLine = true, placeholder = { Text("اسم الفئة") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) onDone(name) }),
            )
        },
        confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { onDone(name) }) { Text("حفظ") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

// ---------- move sheet (same style as comments) ----------

/** Picks the category the selected file(s) move to. Files themselves never move on the phone. */
@Composable
fun BoxScope.MoveSheet(
    state: FeedState,
    item: MediaItem?,
    visible: Boolean,
    onMoved: () -> Unit = {},
    onDismiss: () -> Unit,
) = MoveSheet(state, listOfNotNull(item), visible, onMoved, onDismiss)

@Composable
fun BoxScope.MoveSheet(
    state: FeedState,
    items: List<MediaItem>,
    visible: Boolean,
    onMoved: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    if (visible) BackHandler(onBack = onDismiss)
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.matchParentSize()) {
        Box(
            Modifier.fillMaxSize().background(Color(0x66000000))
                .clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss)
        )
    }
    AnimatedVisibility(
        visible,
        enter = slideInVertically { it },
        exit = slideOutVertically { it },
        modifier = Modifier.align(Alignment.BottomCenter).imePadding(),
    ) {
        if (items.isNotEmpty()) MoveBody(state, items, onMoved, onDismiss)
    }
}

@Composable
private fun MoveBody(state: FeedState, items: List<MediaItem>, onMoved: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val current = items.map { state.categoryOf(it.path) }.distinct().singleOrNull()
    val anyInCategory = items.any { state.categoryOf(it.path) != null }
    val allVideos = items.all { it.isVideo }
    var newName by remember { mutableStateOf("") }

    fun moveTo(c: Category) {
        state.moveBatchTo(items.map { it.path }, c)
        val msg = if (items.size == 1) "اتنقل إلى \"${c.name}\"" else "اتنقل ${items.size} ملف إلى \"${c.name}\""
        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
        onMoved()
        onDismiss()
    }

    fun createAndMove() {
        state.createCategory(newName)?.let(::moveTo)
        newName = ""
    }

    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 580.dp)
            .background(SheetBg, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .clickable(remember { MutableInteractionSource() }, null) {}
    ) {
        Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(
                if (items.size > 1) "نقل ${items.size} ملف إلى فئة" else "نقل إلى فئة",
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                modifier = Modifier.align(Alignment.Center),
            )
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterEnd)) {
                Icon(Icons.Filled.Close, "إغلاق", tint = Color.Gray)
            }
        }
        Text(
            current?.let { "الحين في: ${it.name}" }
                ?: if (anyInCategory) "في فئات مختلفة" else "مو في أي فئة",
            color = Color.Gray, fontSize = 12.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp),
        )
        HorizontalDivider(color = Color(0x22FFFFFF))

        // The cinema takes videos only.
        val targets = (if (allVideos) listOf(CategoryKey.CINEMA) else emptyList()) + state.customCategories
        if (targets.isEmpty()) {
            Text(
                "ما عندك فئات لسه. اكتب اسم أول فئة تحت.",
                color = Color.Gray,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 28.dp),
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.weight(1f, fill = false),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(targets, key = { it.id }) { c ->
                    val here = c.id == current?.id
                    val key = if (c.id == CategoryKey.CINEMA.id) CategoryKey.Cinema else CategoryKey.Custom(c)
                    val files = state.itemsOf(key)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clickable { moveTo(c) },
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(18.dp))
                                .background(CardBg)
                                .then(if (here) Modifier.border(2.dp, Accent, RoundedCornerShape(18.dp)) else Modifier),
                        ) {
                            files.firstOrNull()?.let { first ->
                                AsyncImage(
                                    model = File(first.path), contentDescription = null,
                                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                                )
                            } ?: Icon(
                                CategoryIcon, null, tint = Color(0x33FFFFFF),
                                modifier = Modifier.align(Alignment.Center).size(28.dp),
                            )
                            if (here) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(Accent),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Filled.Check, null, tint = Color.White, modifier = Modifier.size(14.dp))
                                }
                            }
                        }
                        Text(
                            c.name,
                            color = if (here) Accent else Color.White,
                            fontSize = 14.sp,
                            fontWeight = if (here) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                        Text(countFmt.format(files.size), color = Color.Gray, fontSize = 12.sp)
                    }
                }
            }
        }

        if (anyInCategory) {
            HorizontalDivider(color = Color(0x18FFFFFF), modifier = Modifier.padding(horizontal = 18.dp))
            Text(
                "إخراج من الفئة",
                color = Color(0xFFE57373), fontSize = 15.sp,
                modifier = Modifier.fillMaxWidth().clickable {
                    state.moveBatchTo(items.map { it.path }, null)
                    val msg = if (items.size == 1 && current != null) "طلع من \"${current.name}\""
                    else "طلع ${items.size} ملف من الفئة"
                    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                    onMoved()
                    onDismiss()
                }.padding(horizontal = 18.dp, vertical = 12.dp),
            )
        }

        if (state.showVaultInMove) {
            HorizontalDivider(color = Color(0x18FFFFFF), modifier = Modifier.padding(horizontal = 18.dp))
            // Private vault option kept compact below the categories grid.
            Row(
                Modifier.fillMaxWidth().clickable {
                    scope.launch {
                        val n = state.moveBatchToVault(items)
                        if (n > 0) {
                            Toast.makeText(
                                ctx,
                                if (n == 1) "تم النقل إلى الخزانة الخاصة" else "اتنقل $n ملف للخزانة الخاصة",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        onMoved()
                        onDismiss()
                    }
                }.padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Lock, null, tint = Accent, modifier = Modifier.size(20.dp))
                Text(
                    "الخزانة الخاصة",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                )
            }
        }

        HorizontalDivider(color = Color(0x22FFFFFF))
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = newName,
                onValueChange = { newName = it },
                singleLine = true,
                textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                cursorBrush = SolidColor(Accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { createAndMove() }),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    Box(
                        Modifier.fillMaxWidth().background(FieldBg, RoundedCornerShape(22.dp))
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        if (newName.isEmpty()) Text("فئة جديدة…", color = Color.Gray, fontSize = 15.sp)
                        inner()
                    }
                },
            )
            val ready = newName.isNotBlank()
            IconButton(
                onClick = { createAndMove() },
                enabled = ready,
                modifier = Modifier.padding(start = 8.dp).size(44.dp).background(if (ready) Accent else FieldBg, CircleShape),
            ) { Icon(Icons.Filled.Add, "إنشاء ونقل", tint = Color.White) }
        }
    }
}
