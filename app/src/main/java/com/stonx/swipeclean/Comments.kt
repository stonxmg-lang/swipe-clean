package com.stonx.swipeclean

import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
private val FieldBg = Color(0xFF2A2A2E)
private val Accent = Color(0xFFFE2C55)

/** Private comments on one file, styled like a comments sheet. Nothing leaves the phone. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CommentsSheet(state: FeedState, item: MediaItem, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val comments = state.notes[item.path].orEmpty()
    var text by remember { mutableStateOf("") }
    var toDelete by remember { mutableStateOf<Note?>(null) }
    val list = rememberLazyListState()

    // Newest comment stays in view after sending.
    LaunchedEffect(comments.size) { if (comments.isNotEmpty()) list.animateScrollToItem(comments.lastIndex) }

    fun send() {
        val t = text
        if (t.isBlank()) return
        text = ""
        scope.launch { state.addNote(item.path, t) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SheetBg,
        contentColor = Color.White,
        dragHandle = {
            Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(40.dp, 4.dp).background(Color(0x55FFFFFF), CircleShape))
        },
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.7f).imePadding()) {
            Text(
                if (comments.isEmpty()) "تعليقات" else "${comments.size} تعليق",
                fontWeight = FontWeight.Bold, fontSize = 15.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 10.dp),
            )
            HorizontalDivider(color = Color(0x22FFFFFF))

            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (comments.isEmpty()) {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(CommentIcon, null, tint = Color(0x44FFFFFF), modifier = Modifier.size(56.dp))
                        Text("لا توجد تعليقات بعد", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
                        Text("اكتب أول تعليق، يبقى على تلفونك بس", color = Color.Gray, fontSize = 13.sp)
                    }
                } else {
                    LazyColumn(state = list, contentPadding = PaddingValues(vertical = 8.dp)) {
                        items(comments) { c ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(onClick = {}, onLongClick = { toDelete = c })
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                            ) {
                                Box(
                                    Modifier.size(36.dp).background(Accent.copy(alpha = 0.2f), CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) { Text("أنا", color = Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                                    Text("أنت", color = Color.Gray, fontSize = 12.sp)
                                    Text(c.text, fontSize = 15.sp, modifier = Modifier.padding(vertical = 2.dp))
                                    Text(commentTimeFmt.format(Date(c.at)), color = Color(0xFF8A8A8E), fontSize = 11.sp)
                                }
                            }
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
                    value = text,
                    onValueChange = { text = it },
                    textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
                    cursorBrush = SolidColor(Accent),
                    maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    modifier = Modifier.weight(1f),
                    decorationBox = { field ->
                        Box(
                            Modifier.fillMaxWidth().background(FieldBg, RoundedCornerShape(22.dp))
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                        ) {
                            if (text.isEmpty()) Text("أضف تعليقًا…", color = Color.Gray, fontSize = 15.sp)
                            field()
                        }
                    },
                )
                IconButton(
                    onClick = { send() },
                    enabled = text.isNotBlank(),
                    modifier = Modifier.padding(start = 8.dp).size(44.dp)
                        .background(if (text.isNotBlank()) Accent else FieldBg, CircleShape),
                ) { Icon(Icons.AutoMirrored.Filled.Send, "إرسال", tint = Color.White) }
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
                    scope.launch { state.deleteNote(item.path, c) }
                }) { Text("حذف", color = Color(0xFFE53935)) }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("إلغاء") } },
        )
    }
}

/** Opens Android's share menu for the file. */
fun shareFile(ctx: Context, item: MediaItem) {
    val file = File(item.path)
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
        ?: if (item.isVideo) "video/*" else "image/*"
    val send = Intent(Intent.ACTION_SEND)
        .setType(mime)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(send, "مشاركة").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
