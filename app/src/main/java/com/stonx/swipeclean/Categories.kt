package com.stonx.swipeclean

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material.icons.filled.PlayArrow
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    is CategoryKey.Custom -> "انقل ملفات لهذي الفئة من زر النقل"
    else -> "ما فيه ملفات هنا"
}

// ---------- categories page ----------

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CategoriesScreen(state: FeedState, onBack: () -> Unit, open: (CategoryKey) -> Unit) {
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Category?>(null) }
    var deleting by remember { mutableStateOf<Category?>(null) }
    val keys = CategoryKey.builtIn + state.customCategories.map { CategoryKey.Custom(it) }

    Column(Modifier.fillMaxSize().background(PageBg).safeDrawingPadding()) {
        Header("الفئات", null, onBack)
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(keys, key = { k -> (k as? CategoryKey.Custom)?.category?.id ?: k.title }) { k ->
                val files = state.itemsOf(k)
                var menu by remember { mutableStateOf(false) }
                Box(
                    Modifier
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(16.dp))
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
                        modifier = Modifier.align(Alignment.Center).size(40.dp),
                    )
                    Column(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                            .padding(12.dp)
                    ) {
                        Text(k.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${files.size} ملف", color = Color(0xCCFFFFFF), fontSize = 12.sp)
                    }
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
            }
            item(key = "add") {
                Column(
                    Modifier
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.5.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp))
                        .clickable { creating = true },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(Icons.Filled.Add, null, tint = Color.White, modifier = Modifier.size(36.dp))
                    Text("إضافة فئة", color = Color.White, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        Text(
            "اضغط مطوّلًا على فئة من فئاتك عشان تغيّر اسمها أو تحذفها",
            color = Color.Gray, fontSize = 12.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(8.dp),
        )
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

// ---------- one category as a grid ----------

@Composable
fun CategoryGridScreen(state: FeedState, key: CategoryKey, onBack: () -> Unit, openFile: (String) -> Unit) {
    val files = state.itemsOf(key)
    Column(Modifier.fillMaxSize().background(PageBg).safeDrawingPadding()) {
        Header(key.title, "${files.size} ملف", onBack)
        if (files.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(top = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(CategoryIcon, null, tint = Color(0x33FFFFFF), modifier = Modifier.size(52.dp))
                Text(emptyHint(key), color = Color.Gray, modifier = Modifier.padding(24.dp))
            }
            return@Column
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(files, key = { it.path }) { f ->
                Box(Modifier.aspectRatio(1f).background(CardBg).clickable { openFile(f.path) }) {
                    AsyncImage(
                        model = File(f.path), contentDescription = null,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                    )
                    if (f.isVideo) {
                        Icon(
                            Icons.Filled.PlayArrow, null, tint = Color.White,
                            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(title: String, subtitle: String?, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = Color.White) }
        Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
        subtitle?.let { Text(it, color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(end = 16.dp)) }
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

/** Picks the category the current file moves to. The file itself never moves on the phone. */
@Composable
fun BoxScope.MoveSheet(state: FeedState, item: MediaItem?, visible: Boolean, onDismiss: () -> Unit) {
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
        if (item != null) MoveBody(state, item, onDismiss)
    }
}

@Composable
private fun MoveBody(state: FeedState, item: MediaItem, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val current = state.categoryOf(item.path)
    var newName by remember { mutableStateOf("") }

    fun moveTo(c: Category) {
        state.moveTo(item.path, c)
        Toast.makeText(ctx, "اتنقل إلى \"${c.name}\"", Toast.LENGTH_SHORT).show()
        onDismiss()
    }

    fun createAndMove() {
        state.createCategory(newName)?.let(::moveTo)
        newName = ""
    }

    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 520.dp)
            .background(SheetBg, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .clickable(remember { MutableInteractionSource() }, null) {}
    ) {
        Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(
                "نقل إلى فئة", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                modifier = Modifier.align(Alignment.Center),
            )
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterEnd)) {
                Icon(Icons.Filled.Close, "إغلاق", tint = Color.Gray)
            }
        }
        Text(
            current?.let { "الحين في: ${it.name}" } ?: "مو في أي فئة",
            color = Color.Gray, fontSize = 12.sp,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp),
        )
        HorizontalDivider(color = Color(0x22FFFFFF))

        if (state.customCategories.isEmpty()) {
            Text(
                "ما عندك فئات لسه. اكتب اسم أول فئة تحت.",
                color = Color.Gray,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 28.dp),
            )
        } else {
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(state.customCategories, key = { it.id }) { c ->
                    val here = c.id == current?.id
                    Row(
                        Modifier.fillMaxWidth().clickable { moveTo(c) }.padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(CategoryIcon, null, tint = if (here) Accent else Color.Gray, modifier = Modifier.size(22.dp))
                        Text(
                            c.name, color = Color.White, fontSize = 16.sp,
                            fontWeight = if (here) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.weight(1f).padding(horizontal = 14.dp),
                        )
                        Text("${state.itemsOf(CategoryKey.Custom(c)).size}", color = Color.Gray, fontSize = 13.sp)
                        if (here) Icon(Icons.Filled.Check, null, tint = Accent, modifier = Modifier.padding(start = 10.dp).size(20.dp))
                    }
                    HorizontalDivider(color = Color(0x11FFFFFF), modifier = Modifier.padding(horizontal = 18.dp))
                }
                if (current != null) {
                    item {
                        Text(
                            "إخراج من الفئة",
                            color = Color(0xFFE57373), fontSize = 15.sp,
                            modifier = Modifier.fillMaxWidth().clickable {
                                state.moveTo(item.path, null)
                                Toast.makeText(ctx, "طلع من \"${current.name}\"", Toast.LENGTH_SHORT).show()
                                onDismiss()
                            }.padding(horizontal = 18.dp, vertical = 14.dp),
                        )
                    }
                }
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
