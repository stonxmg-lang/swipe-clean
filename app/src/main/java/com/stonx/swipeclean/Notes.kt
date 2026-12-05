package com.stonx.swipeclean

import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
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

private val noteTimeFmt = SimpleDateFormat("d MMM yyyy، h:mm a", Locale("ar"))

/** Private notes on one file, shown like a comments sheet. Nothing leaves the phone. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun NotesSheet(state: FeedState, item: MediaItem, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val notes = state.notes[item.path].orEmpty()
    var text by remember { mutableStateOf("") }
    var toDelete by remember { mutableStateOf<Note?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 16.dp)) {
            Text(
                "ملاحظات (${notes.size})",
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Text(
                "خاصة بك، محفوظة على هذا التلفون بس",
                color = Color.Gray, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp),
            )
            HorizontalDivider()

            if (notes.isEmpty()) {
                Text(
                    "ما فيه ملاحظات على هذا الملف. اكتب أول وحدة 👇",
                    color = Color.Gray,
                    modifier = Modifier.padding(vertical = 24.dp).align(Alignment.CenterHorizontally),
                )
            } else {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(notes) { n ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .combinedClickable(onClick = {}, onLongClick = { toDelete = n })
                                .padding(vertical = 10.dp)
                        ) {
                            Text(n.text)
                            Text(noteTimeFmt.format(Date(n.at)), color = Color.Gray, fontSize = 11.sp)
                        }
                    }
                }
                Text(
                    "اضغط مطولًا على ملاحظة لحذفها",
                    color = Color.Gray, fontSize = 11.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text("اكتب ملاحظة…") },
                    modifier = Modifier.weight(1f),
                    maxLines = 4,
                )
                IconButton(
                    onClick = {
                        val t = text
                        text = ""
                        scope.launch { state.addNote(item.path, t) }
                    },
                    enabled = text.isNotBlank(),
                ) { Icon(Icons.AutoMirrored.Filled.Send, "إرسال") }
            }
        }
    }

    toDelete?.let { n ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("حذف الملاحظة؟") },
            text = { Text(n.text) },
            confirmButton = {
                TextButton(onClick = {
                    toDelete = null
                    scope.launch { state.deleteNote(item.path, n) }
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
