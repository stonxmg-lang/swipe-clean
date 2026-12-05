package com.stonx.swipeclean

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private const val LATEST_RELEASE =
    "https://api.github.com/repos/stonxmg-lang/swipe-clean/releases/latest"

private data class Release(val versionCode: Int, val name: String, val notes: String, val apkUrl: String)

/** Release tags are "v<run number>"; the app's versionCode is 100 + run number. */
private fun fetchLatest(): Release? = runCatching {
    val conn = URL(LATEST_RELEASE).openConnection() as HttpURLConnection
    conn.setRequestProperty("Accept", "application/vnd.github+json")
    conn.connectTimeout = 8000
    conn.readTimeout = 8000
    val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
    val run = json.getString("tag_name").removePrefix("v").toInt()
    val assets = json.getJSONArray("assets")
    val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
        .first { it.getString("name").endsWith(".apk") }
    Release(100 + run, json.optString("name"), json.optString("body"), apk.getString("browser_download_url"))
}.getOrNull()

private fun download(url: String, dest: File, onProgress: (Float) -> Unit) {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.instanceFollowRedirects = true
    val total = conn.contentLengthLong
    dest.parentFile?.mkdirs()
    conn.inputStream.use { input ->
        dest.outputStream().use { out ->
            val buf = ByteArray(64 * 1024)
            var done = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                done += n
                if (total > 0) onProgress(done.toFloat() / total)
            }
        }
    }
}

private fun install(ctx: Context, apk: File) {
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
    ctx.startActivity(
        Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

/** Checks GitHub once on launch and offers the newer version, if there is one. */
@Composable
fun UpdateCheck() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var release by remember { mutableStateOf<Release?>(null) }
    var progress by remember { mutableFloatStateOf(-1f) } // -1 = not downloading
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val latest = withContext(Dispatchers.IO) { fetchLatest() }
        if (latest != null && latest.versionCode > BuildConfig.VERSION_CODE) release = latest
    }

    val r = release ?: return
    AlertDialog(
        onDismissRequest = { if (progress < 0) release = null },
        title = { Text("تحديث جديد: ${r.name}") },
        text = {
            Column {
                if (r.notes.isNotBlank()) Text(r.notes.lineSequence().first())
                if (progress >= 0) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    )
                }
                error?.let { Text(it, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = progress < 0,
                onClick = {
                    // Android asks once to allow this app to install updates.
                    if (!ctx.packageManager.canRequestPackageInstalls()) {
                        ctx.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${ctx.packageName}"),
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                        return@TextButton
                    }
                    error = null
                    progress = 0f
                    scope.launch {
                        val apk = File(ctx.cacheDir, "updates/farz.apk")
                        val ok = withContext(Dispatchers.IO) {
                            runCatching { download(r.apkUrl, apk) { progress = it } }.isSuccess
                        }
                        progress = -1f
                        if (ok) install(ctx, apk) else error = "تعذّر تنزيل التحديث، جرّب مرة ثانية"
                    }
                },
            ) { Text("تحديث") }
        },
        dismissButton = {
            TextButton(enabled = progress < 0, onClick = { release = null }) { Text("بعدين") }
        },
    )
}
