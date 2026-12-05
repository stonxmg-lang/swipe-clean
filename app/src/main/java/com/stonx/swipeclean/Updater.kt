package com.stonx.swipeclean

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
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
    val part = File(dest.path + ".part")
    conn.inputStream.use { input ->
        part.outputStream().use { out ->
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
    part.renameTo(dest)
}

/**
 * Android installs silently only when this app is its own installer of record (Android 12+).
 * The first update through [installApk] makes it so; until then Android shows one confirmation.
 */
private fun canUpdateSilently(ctx: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        runCatching {
            ctx.packageManager.getInstallSourceInfo(ctx.packageName).installingPackageName == ctx.packageName
        }.getOrDefault(false)

/** Installs through Android's own PackageInstaller (the same API app stores use). */
private fun installApk(ctx: Context, apk: File) {
    val installer = ctx.packageManager.packageInstaller
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
        setAppPackageName(ctx.packageName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
    }
    val id = installer.createSession(params)
    installer.openSession(id).use { session ->
        session.openWrite("farz.apk", 0, apk.length()).use { out ->
            apk.inputStream().use { it.copyTo(out) }
            session.fsync(out)
        }
        val callback = PendingIntent.getBroadcast(
            ctx, id,
            Intent(ctx, InstallResultReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        session.commit(callback.intentSender)
    }
}

/** Receives the install result; shows Android's confirmation when it is still required. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                confirm?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> Toast.makeText(
                ctx,
                "تعذّر تثبيت التحديث: " + (intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""),
                Toast.LENGTH_LONG,
            ).show()
        }
    }
}

/**
 * On every launch: look for a newer release on GitHub.
 * - Silent mode available: download in the background and install when the user leaves the app,
 *   so the next launch is already the new version (like store updates).
 * - Otherwise: ask once (enable "install unknown apps", then one confirmation from Android).
 */
@Composable
fun UpdateCheck() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var release by remember { mutableStateOf<Release?>(null) }
    var checked by remember { mutableStateOf(false) }
    var readyApk by remember { mutableStateOf<File?>(null) }   // downloaded, waiting for ON_STOP
    var askUser by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(-1f) }      // -1 = not downloading
    var error by remember { mutableStateOf<String?>(null) }
    val apk = remember { File(ctx.cacheDir, "updates/farz.apk") }
    var resumes by remember { mutableStateOf(0) } // re-read the install permission after Settings

    fun downloadThen(after: (File) -> Unit) {
        progress = 0f
        error = null
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { download(release!!.apkUrl, apk) { progress = it } }.isSuccess
            }
            progress = -1f
            if (ok) after(apk) else error = "تعذّر تنزيل التحديث"
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        resumes++
        if (checked) return@LifecycleEventEffect
        checked = true
        scope.launch {
            val latest = withContext(Dispatchers.IO) { fetchLatest() } ?: return@launch
            if (latest.versionCode <= BuildConfig.VERSION_CODE) return@launch
            release = latest
            if (ctx.packageManager.canRequestPackageInstalls() && canUpdateSilently(ctx)) {
                downloadThen { readyApk = it }
            } else {
                askUser = true
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        readyApk?.let {
            readyApk = null
            runCatching { installApk(ctx, it) }
        }
    }

    val r = release ?: return
    if (!askUser) return
    val needsPermission = resumes >= 0 && !ctx.packageManager.canRequestPackageInstalls()
    AlertDialog(
        onDismissRequest = { if (progress < 0) askUser = false },
        title = { Text("تحديث جديد: ${r.name}") },
        text = {
            Column {
                Text(
                    if (needsPermission) {
                        "عشان فرز يحدّث نفسه، اسمح له مرة وحدة بتثبيت التطبيقات، وارجع."
                    } else {
                        "بعد هذا التحديث، التحديثات الجاية تنزل لحالها بدون ما تسألك."
                    }
                )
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
                    if (needsPermission) {
                        ctx.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${ctx.packageName}"),
                            )
                        )
                    } else {
                        downloadThen {
                            askUser = false
                            runCatching { installApk(ctx, it) }
                                .onFailure { e -> error = "تعذّر التثبيت: ${e.message}"; askUser = true }
                        }
                    }
                },
            ) { Text(if (needsPermission) "السماح" else "تحديث") }
        },
        dismissButton = {
            TextButton(enabled = progress < 0, onClick = { askUser = false }) { Text("بعدين") }
        },
    )
}
