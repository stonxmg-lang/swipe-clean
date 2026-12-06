package com.stonx.swipeclean

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val commentTimeFmt = SimpleDateFormat("d MMM، h:mm a", Locale("ar"))
private val SheetBg = Color(0xFF161618)
private val BubbleBg = Color(0xFF26262A)
private val FieldBg = Color(0xFF2A2A2E)
private val Accent = Color(0xFFFE2C55)

/**
 * Private comments on one file, in a panel over the feed. Nothing leaves the phone.
 * Opens fully with the input visible, and rises above the keyboard.
 */
@Composable
fun BoxScope.CommentsSheet(state: FeedState, item: MediaItem?, visible: Boolean, onDismiss: () -> Unit) {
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
        if (item != null) SheetBody(state, item, onDismiss)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SheetBody(state: FeedState, item: MediaItem, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val comments = state.notes[item.path].orEmpty()
    var field by remember(item.path) { mutableStateOf(TextFieldValue("")) }
    var editing by remember(item.path) { mutableStateOf<Note?>(null) }
    var toDelete by remember { mutableStateOf<Note?>(null) }
    val list = rememberLazyListState()
    val focus = remember { FocusRequester() }

    // Newest comment stays in view after sending.
    LaunchedEffect(comments.size) { if (comments.isNotEmpty()) list.animateScrollToItem(comments.lastIndex) }

    fun send() {
        val t = field.text
        if (t.isBlank()) return
        val e = editing
        field = TextFieldValue("")
        editing = null
        scope.launch { if (e != null) state.editNote(item.path, e, t) else state.addNote(item.path, t) }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.65f)
            .background(SheetBg, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .clickable(remember { MutableInteractionSource() }, null) {} // taps inside don't close it
    ) {
        Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(
                if (comments.isEmpty()) "تعليقات" else "${comments.size} تعليق",
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                modifier = Modifier.align(Alignment.Center),
            )
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterEnd)) {
                Icon(Icons.Filled.Close, "إغلاق", tint = Color.Gray)
            }
        }
        HorizontalDivider(color = Color(0x22FFFFFF))

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (comments.isEmpty()) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(CommentIcon, null, tint = Color(0x44FFFFFF), modifier = Modifier.size(52.dp))
                    Text("لا توجد تعليقات بعد", color = Color.White, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 12.dp))
                    Text("اكتب أول تعليق، يبقى على تلفونك بس", color = Color.Gray, fontSize = 13.sp)
                }
            } else {
                LazyColumn(state = list, contentPadding = PaddingValues(vertical = 8.dp)) {
                    items(comments) { c ->
                        var menu by remember { mutableStateOf(false) }
                        Row(
                            Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                Modifier
                                    .weight(1f, fill = false)
                                    .widthIn(min = 80.dp)
                                    .background(
                                        if (editing == c) Accent.copy(alpha = 0.25f) else BubbleBg,
                                        RoundedCornerShape(18.dp),
                                    )
                                    .combinedClickable(
                                        onClick = {},
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            copy(ctx, c.text)
                                        },
                                    )
                                    .padding(horizontal = 14.dp, vertical = 9.dp)
                            ) {
                                Text(c.text, color = Color.White, fontSize = 15.sp)
                                Text(commentTimeFmt.format(Date(c.at)), color = Color(0xFF8A8A8E), fontSize = 11.sp,
                                    modifier = Modifier.padding(top = 3.dp))
                            }
                            Box {
                                IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) {
                                    Icon(Icons.Filled.MoreVert, "خيارات", tint = Color.Gray, modifier = Modifier.size(20.dp))
                                }
                                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                    DropdownMenuItem(text = { Text("تعديل") }, onClick = {
                                        menu = false
                                        editing = c
                                        field = TextFieldValue(c.text, TextRange(c.text.length))
                                        focus.requestFocus()
                                        keyboard?.show()
                                    })
                                    DropdownMenuItem(text = { Text("حذف", color = Color(0xFFE53935)) }, onClick = {
                                        menu = false
                                        toDelete = c
                                    })
                                    DropdownMenuItem(text = { Text("إلغاء") }, onClick = { menu = false })
                                }
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = Color(0x22FFFFFF))
        if (editing != null) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("تعديل التعليق", color = Accent, fontSize = 12.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { editing = null; field = TextFieldValue("") }) {
                    Text("إلغاء", color = Color.Gray, fontSize = 12.sp)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = field,
                onValueChange = { field = it },
                textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                cursorBrush = SolidColor(Accent),
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }),
                modifier = Modifier.weight(1f).focusRequester(focus),
                decorationBox = { inner ->
                    Box(
                        Modifier.fillMaxWidth().background(FieldBg, RoundedCornerShape(22.dp))
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        if (field.text.isEmpty()) Text("أضف تعليقًا…", color = Color.Gray, fontSize = 15.sp)
                        inner()
                    }
                },
            )
            val ready = field.text.isNotBlank()
            IconButton(
                onClick = { send() },
                enabled = ready,
                modifier = Modifier.padding(start = 8.dp).size(44.dp).background(if (ready) Accent else FieldBg, CircleShape),
            ) {
                Icon(
                    if (editing != null) Icons.Filled.Check else Icons.AutoMirrored.Filled.Send,
                    if (editing != null) "حفظ" else "إرسال",
                    tint = Color.White,
                )
            }
        }
    }

    toDelete?.let { c ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("حذف التعليق؟") },
            text = { Text(c.text) },
            confirmButton = {
                TextButton(onClick = {
                    toDelete = null
                    if (editing == c) { editing = null; field = TextFieldValue("") }
                    scope.launch { state.deleteNote(item.path, c) }
                }) { Text("حذف", color = Color(0xFFE53935)) }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("إلغاء") } },
        )
    }
}

private fun copy(ctx: Context, text: String) {
    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("تعليق", text))
    Toast.makeText(ctx, "تم نسخ التعليق", Toast.LENGTH_SHORT).show()
}

@Composable
fun BoxScope.ShareOptionsSheet(
    state: FeedState,
    item: MediaItem?,
    visible: Boolean,
    onShared: () -> Unit = {},
    onDismiss: () -> Unit,
) = ShareOptionsSheet(state, listOfNotNull(item), visible, onShared, onDismiss)

@Composable
fun BoxScope.ShareOptionsSheet(
    state: FeedState,
    items: List<MediaItem>,
    visible: Boolean,
    onShared: () -> Unit = {},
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
        modifier = Modifier.align(Alignment.BottomCenter),
    ) {
        if (items.isNotEmpty()) ShareOptionsBody(state, items, onShared, onDismiss)
    }
}

@Composable
private fun ShareOptionsBody(state: FeedState, items: List<MediaItem>, onShared: () -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val comments = items.flatMap { item ->
        state.notes[item.path].orEmpty().map { it.text.trim() }.filter { it.isNotEmpty() }
    }
    val attachedText = comments.joinToString("\n")

    Column(
        Modifier
            .fillMaxWidth()
            .background(SheetBg, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .clickable(remember { MutableInteractionSource() }, null) {}
            .navigationBarsPadding()
            .padding(bottom = 16.dp)
    ) {
        Box(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text(
                if (items.size > 1) "مشاركة ${items.size} ملف" else "مشاركة الملف",
                color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                modifier = Modifier.align(Alignment.Center),
            )
            IconButton(onClick = onDismiss, modifier = Modifier.align(Alignment.CenterEnd)) {
                Icon(Icons.Filled.Close, "إغلاق", tint = Color.Gray)
            }
        }
        HorizontalDivider(color = Color(0x22FFFFFF))

        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (attachedText.isNotEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(BubbleBg, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        "${comments.size} تعليق مرفق:",
                        color = Color(0xFF9FA0A6),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        attachedText,
                        color = Color.White,
                        fontSize = 13.5.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Accent)
                    .clickable {
                        onDismiss()
                        onShared()
                        shareFiles(ctx, items, attachedText)
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(CommentIcon, null, tint = Color.White, modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f)) {
                    Text("مشاركة مع التعليقات", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text("إرفاق التعليقات كنص مع المشاركة", color = Color(0xE6FFFFFF), fontSize = 12.sp)
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(FieldBg)
                    .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(14.dp))
                    .clickable {
                        onDismiss()
                        onShared()
                        shareFiles(ctx, items)
                    }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Filled.Share, null, tint = Color.White, modifier = Modifier.size(22.dp))
                Column(Modifier.weight(1f)) {
                    Text("مشاركة بدون التعليقات", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Text(
                        if (items.size > 1) "إرسال الملفات فقط" else "إرسال الملف فقط",
                        color = Color(0xFF9FA0A6),
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

/** Opens Android's share menu for one or more files, optionally attaching comment text. */
fun shareFiles(ctx: Context, items: List<MediaItem>, text: String? = null) {
    if (items.isEmpty()) return
    if (items.size == 1) {
        shareFile(ctx, items[0], text)
        return
    }
    val uris = ArrayList<Uri>(items.size)
    var hasImg = false
    var hasVid = false
    for (item in items) {
        val file = File(item.path)
        uris.add(FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file))
        if (item.isVideo) hasVid = true else hasImg = true
    }
    val mime = when {
        hasImg && hasVid -> "*/*"
        hasVid -> "video/*"
        else -> "image/*"
    }
    val send = Intent(Intent.ACTION_SEND_MULTIPLE)
        .setType(mime)
        .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val noteText = text?.trim().orEmpty()
    if (noteText.isNotEmpty()) {
        send.putExtra(Intent.EXTRA_TEXT, noteText)
    }
    ctx.startActivity(Intent.createChooser(send, "مشاركة").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Opens Android's share menu for the file, optionally attaching comment text. */
fun shareFile(ctx: Context, item: MediaItem, text: String? = null) {
    val file = File(item.path)
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
        ?: if (item.isVideo) "video/*" else "image/*"
    val send = Intent(Intent.ACTION_SEND)
        .setType(mime)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val noteText = text?.trim().orEmpty()
    if (noteText.isNotEmpty()) {
        send.putExtra(Intent.EXTRA_TEXT, noteText)
    }
    ctx.startActivity(Intent.createChooser(send, "مشاركة").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
