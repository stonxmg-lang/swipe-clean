package com.stonx.swipeclean

import android.Manifest
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage

private val PageBg = Color(0xFF101012)
private val CardBg = Color(0xFF1C1C20)
private val FieldBg = Color(0xFF26262B)
private val Accent = Color(0xFFFE2C55)
private val Ok = Color(0xFF4CAF50)
private val Bad = Color(0xFFE57373)

private fun icon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    .addPath(addPathNodes(path), fill = SolidColor(Color.White))
    .build()

/** Arrow into a tray. */
internal val DownloadIcon = icon("download", "M11,3h2v9.2l3.3,-3.3 1.4,1.4L12,16 6.3,10.3l1.4,-1.4L11,12.2zM4,18h16v2H4z")
private val PasteIcon = icon(
    "paste",
    "M19,3h-4.2C14.4,1.8 13.3,1 12,1s-2.4,0.8 -2.8,2H5c-1.1,0 -2,0.9 -2,2v15c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2V5c0,-1.1 -0.9,-2 -2,-2z" +
        "M12,3c0.55,0 1,0.45 1,1s-0.45,1 -1,1 -1,-0.45 -1,-1 0.45,-1 1,-1zM19,20H5V5h2v3h10V5h2v15z",
)
private val MusicIcon = icon("music", "M12,3v10.55c-0.59,-0.34 -1.27,-0.55 -2,-0.55 -2.21,0 -4,1.79 -4,4s1.79,4 4,4 4,-1.79 4,-4V7h4V3h-6z")

/**
 * The downloader (formerly the Stown app), built into Farz:
 * a rounded link field, video / audio buttons, and the queue right under them.
 */
@Composable
fun DownloadScreen(initialText: String?, onOpenFile: (String) -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf(initialText.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(initialText) { if (!initialText.isNullOrBlank()) text = initialText }

    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    fun start(mode: DlMode) {
        val urls = Downloads.extractUrls(text)
        if (urls.isEmpty()) {
            error = "حط رابط صحيح يبدأ بـ http"
            return
        }
        error = null
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        urls.forEach { Downloads.enqueue(ctx, it, mode) }
        Toast.makeText(
            ctx,
            if (urls.size > 1) "انضاف ${urls.size} روابط للطابور" else "انضاف للطابور",
            Toast.LENGTH_SHORT,
        ).show()
        text = ""
    }

    fun paste() {
        val clip = ctx.getSystemService(ClipboardManager::class.java).primaryClip
        val t = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
        val urls = Downloads.extractUrls(t)
        if (urls.isEmpty()) Toast.makeText(ctx, "ما فيه رابط في الحافظة", Toast.LENGTH_SHORT).show()
        else { text = urls.joinToString("\n"); error = null }
    }

    // Running and waiting first (in queue order), then finished ones, newest on top.
    val ordered = Downloads.jobs.filter { !it.finished } + Downloads.jobs.filter { it.finished }.reversed()

    Column(Modifier.fillMaxSize().background(PageBg).safeDrawingPadding().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("التنزيل", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 30.sp, modifier = Modifier.weight(1f))
            if (Downloads.jobs.any { it.finished }) {
                Text(
                    "مسح المنتهية", color = Color.Gray, fontSize = 13.sp,
                    modifier = Modifier.clip(CircleShape).background(FieldBg)
                        .clickable { Downloads.clearFinished() }.padding(horizontal = 14.dp, vertical = 8.dp),
                )
            }
        }

        // ---- engine state ----
        when (val e = Downloads.engine) {
            EngineState.Starting -> Banner("تجهيز محرك التنزيل… أول مرة ياخذ دقيقة", busy = true)
            is EngineState.Failed -> Banner("محرك التنزيل ما اشتغل: ${e.message}", busy = false)
            EngineState.Ready -> Unit
        }

        // ---- link field: fully rounded ----
        BasicTextField(
            value = text,
            onValueChange = { text = it; error = null },
            textStyle = TextStyle(color = Color.White, fontSize = 15.sp, textDirection = TextDirection.Ltr),
            cursorBrush = SolidColor(Accent),
            maxLines = 4,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            decorationBox = { inner ->
                Row(
                    Modifier.fillMaxWidth()
                        .background(FieldBg, RoundedCornerShape(28.dp))
                        .border(1.dp, if (error != null) Bad else Color.Transparent, RoundedCornerShape(28.dp))
                        .padding(start = 20.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f).padding(vertical = 10.dp)) {
                        if (text.isEmpty()) Text("ضع الرابط هنا", color = Color.Gray, fontSize = 15.sp)
                        inner()
                    }
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(Color(0xFF34343A))
                            .clickable { if (text.isEmpty()) paste() else { text = ""; error = null } },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (text.isEmpty()) PasteIcon else Icons.Filled.Close,
                            if (text.isEmpty()) "لصق" else "مسح",
                            tint = Color.White, modifier = Modifier.size(20.dp),
                        )
                    }
                }
            },
        )
        error?.let { Text(it, color = Bad, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 28.dp)) }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PillButton("فيديو", Icons.Filled.PlayArrow, Accent, Modifier.weight(1f)) { start(DlMode.VIDEO) }
            PillButton("صوت", MusicIcon, FieldBg, Modifier.weight(1f)) { start(DlMode.AUDIO) }
        }

        // ---- the queue, stacked right under the field ----
        if (ordered.isEmpty()) {
            Column(
                Modifier.fillMaxWidth().padding(top = 56.dp, start = 32.dp, end = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(DownloadIcon, null, tint = Color(0x33FFFFFF), modifier = Modifier.size(56.dp))
                Text("الطابور فاضي", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp))
                Text(
                    "انسخ رابط من يوتيوب أو إنستغرام أو تيك توك وحطه فوق، أو شارك الرابط لـ Stonx Reel على طول. تقدر تحط كذا رابط مرة وحدة، كل واحد في سطر.",
                    color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp),
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(ordered, key = { it.id }) { job -> JobCard(job, ordered.filter { !it.finished }.indexOf(job), onOpenFile) }
            }
        }
    }
}

@Composable
private fun Banner(text: String, busy: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
            .background(Color(0xFF2A2320), RoundedCornerShape(16.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Accent)
        else Icon(Icons.Filled.Warning, null, tint = Bad, modifier = Modifier.size(18.dp))
        Text(text, color = Color(0xFFE0E0E0), fontSize = 13.sp, modifier = Modifier.padding(start = 10.dp))
    }
}

@Composable
private fun PillButton(label: String, icon: ImageVector, bg: Color, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(50.dp).clip(RoundedCornerShape(25.dp)).background(bg).clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
        Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

/** One link: title, site, stage, a smooth bar with %, size, speed and time left. */
@Composable
private fun JobCard(job: DlJob, queuePos: Int, onOpenFile: (String) -> Unit) {
    val ctx = LocalContext.current
    val st = job.status
    val done = st as? DlStatus.Done
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardBg)
            .clickable(enabled = done != null) { done?.let { onOpenFile(it.path) } }
            .animateContentSize()
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val thumb = (st as? DlStatus.Done)?.path?.takeIf { job.mode == DlMode.VIDEO } ?: job.thumbnail
            if (thumb != null) {
                Box(Modifier.size(width = 64.dp, height = 40.dp).clip(RoundedCornerShape(10.dp)).background(FieldBg)) {
                    AsyncImage(
                        model = java.io.File(thumb), contentDescription = null,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                    )
                    if (job.mode == DlMode.AUDIO) Icon(MusicIcon, null, tint = Color.White,
                        modifier = Modifier.align(Alignment.Center).size(16.dp))
                }
            } else Box(
                Modifier.size(38.dp).clip(CircleShape).background(
                    when (st) {
                        is DlStatus.Done -> Ok.copy(alpha = 0.2f)
                        is DlStatus.Failed -> Bad.copy(alpha = 0.2f)
                        else -> Accent.copy(alpha = 0.18f)
                    }
                ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (job.mode == DlMode.AUDIO) MusicIcon else Icons.Filled.PlayArrow, null,
                    tint = when (st) { is DlStatus.Done -> Ok; is DlStatus.Failed -> Bad; else -> Accent },
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    job.title ?: job.url, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(
                    job.host + " · " + (if (job.mode == DlMode.AUDIO) "صوت" else "فيديو"),
                    color = Color.Gray, fontSize = 12.sp, maxLines = 1,
                )
            }
            when (st) {
                is DlStatus.Failed, DlStatus.Canceled -> Row {
                    SmallRound(Icons.Filled.Refresh, "إعادة") { Downloads.retry(ctx, job) }
                    SmallRound(Icons.Filled.Close, "إزالة") { Downloads.remove(job) }
                }
                is DlStatus.Done -> SmallRound(Icons.Filled.Close, "إزالة من القائمة") { Downloads.remove(job) }
                else -> SmallRound(Icons.Filled.Close, "إلغاء") { Downloads.cancel(job) }
            }
        }

        when (st) {
            DlStatus.Waiting -> StatusLine(if (queuePos > 0) "في الطابور · رقم ${queuePos + 1}" else "في الانتظار…", Color.Gray)
            is DlStatus.Running -> {
                val p = st.p
                val f = p.fraction
                val shown by animateFloatAsState(f ?: 0f, label = "dl")
                Row(Modifier.padding(top = 10.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (f == null) {
                        LinearProgressIndicator(
                            Modifier.weight(1f).height(6.dp).clip(CircleShape),
                            color = Accent, trackColor = Color(0x22FFFFFF), strokeCap = StrokeCap.Round,
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { shown },
                            modifier = Modifier.weight(1f).height(6.dp).clip(CircleShape),
                            color = Accent, trackColor = Color(0x22FFFFFF), strokeCap = StrokeCap.Round,
                            gapSize = 0.dp, drawStopIndicator = {},
                        )
                        Text("${(f * 100).toInt()}%", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 10.dp))
                    }
                }
                StatusLine(
                    listOfNotNull(p.stage, p.size, p.speed, p.eta?.let { "باقي $it" }).joinToString(" · "),
                    Color(0xFFBDBDBD),
                )
            }
            DlStatus.Saving -> StatusLine("جاري الحفظ…", Color(0xFFBDBDBD))
            is DlStatus.Done -> StatusLine("تم · محفوظ في Download/Farz · اضغط للفتح", Ok)
            is DlStatus.Failed -> Text(
                st.message + "  ·  نسخ التفاصيل", color = Bad, fontSize = 12.sp, maxLines = 3, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp, end = 8.dp).clickable {
                    ctx.getSystemService(ClipboardManager::class.java)
                        .setPrimaryClip(android.content.ClipData.newPlainText("error", st.detail.ifBlank { st.message }))
                    Toast.makeText(ctx, "اتنسخ الخطأ، ابعته لي", Toast.LENGTH_SHORT).show()
                },
            )
            DlStatus.Canceled -> StatusLine("اتلغى", Color.Gray)
        }
    }
}

@Composable
private fun StatusLine(text: String, color: Color) {
    Text(text, color = color, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, end = 8.dp))
}

@Composable
private fun SmallRound(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(CircleShape).background(Color(0xFF2C2C32)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = Color.White, modifier = Modifier.size(18.dp)) }
}
