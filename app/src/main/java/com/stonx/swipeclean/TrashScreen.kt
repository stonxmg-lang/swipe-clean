package com.stonx.swipeclean

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun TrashScreen(state: FeedState, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var toRestore by remember { mutableStateOf<TrashEntry?>(null) }
    var confirmEmpty by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع") }
            Column {
                Text(
                    "سلة المحذوفات (${state.trash.size})",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    Formatter.formatShortFileSize(ctx, state.trashSize),
                    color = Color.Gray, fontSize = 13.sp,
                )
            }
        }

        if (state.trash.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("السلة فاضية")
            }
        } else {
            Text(
                "اضغط على أي ملف لاسترجاعه، وبيرجع في مكانك الحالي.",
                color = Color.Gray, fontSize = 13.sp,
                modifier = Modifier.padding(vertical = 6.dp),
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(state.trash, key = { it.trashPath }) { e ->
                    Box(
                        Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF222222))
                            .clickable { toRestore = e }
                    ) {
                        AsyncImage(
                            model = ImageRequest.Builder(LocalContext.current)
                                .data(File(e.trashPath))
                                .apply { if (e.isVideo) decoderFactory(VideoFrameDecoder.Factory()) }
                                .build(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (e.isVideo) {
                            Icon(
                                Icons.Filled.PlayArrow, null,
                                tint = Color.White,
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(32.dp)
                                    .background(Color(0x88000000), CircleShape),
                            )
                        }
                    }
                }
            }
            Button(
                onClick = { confirmEmpty = true },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE53935)),
            ) {
                Text("إفراغ السلة نهائيًا", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
    }

    toRestore?.let { e ->
        AlertDialog(
            onDismissRequest = { toRestore = null },
            title = { Text("استرجاع الملف؟") },
            text = { Text("بيرجع لمكانه الأصلي:\n${e.originalPath}") },
            confirmButton = {
                TextButton(onClick = {
                    toRestore = null
                    scope.launch { state.restoreFromTrash(e) }
                }) { Text("استرجاع") }
            },
            dismissButton = { TextButton(onClick = { toRestore = null }) { Text("إلغاء") } },
        )
    }

    if (confirmEmpty) {
        AlertDialog(
            onDismissRequest = { confirmEmpty = false },
            title = { Text("حذف نهائي") },
            text = {
                Text(
                    "بيتحذف ${state.trash.size} ملف " +
                        "(${Formatter.formatShortFileSize(ctx, state.trashSize)}) نهائيًا، " +
                        "وما تقدر ترجعهم بعدها."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmEmpty = false
                    scope.launch {
                        state.emptyTrash()
                        state.message?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
                        state.message = null
                    }
                }) { Text("احذف نهائيًا", color = Color(0xFFE53935)) }
            },
            dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("إلغاء") } },
        )
    }
}
