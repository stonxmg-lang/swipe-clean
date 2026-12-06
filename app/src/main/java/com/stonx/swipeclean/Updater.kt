package com.stonx.swipeclean

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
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
private const val CHECK_EVERY_MS = 2 * 60 * 1000L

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

/** Installs through Android's own PackageInstaller: no other app is involved. */
private fun installApk(ctx: Context, apk: File) {
    val installer = ctx.packageManager.packageInstaller
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
        setAppPackageName(ctx.packageName)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Silent once Farz installed itself before; otherwise Android shows one confirmation.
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

// ---------- notifications ----------

private object UpdateNotice {
    private const val CHANNEL = "updates"
    private const val ID = 7001

    private fun channel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "تحديثات Stonx Reel", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun openApp(ctx: Context) = PendingIntent.getActivity(
        ctx, 0,
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE,
    )

    fun show(ctx: Context, title: String, text: String, progress: Float? = null, ongoing: Boolean = false) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return
        channel(ctx)
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(true)
            .setAutoCancel(!ongoing)
            .setContentIntent(openApp(ctx))
        if (progress != null) b.setProgress(100, (progress * 100).toInt(), progress < 0f)
        if (!ongoing) b.setSmallIcon(android.R.drawable.stat_sys_download_done)
        runCatching { NotificationManagerCompat.from(ctx).notify(ID, b.build()) }
    }

    fun cancel(ctx: Context) = NotificationManagerCompat.from(ctx).cancel(ID)
}

/** Result of the install: Android's confirmation when needed, or the error. */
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
            PackageInstaller.STATUS_SUCCESS -> Unit // the app restarts; UpdatedReceiver says so
            else -> {
                val why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""
                UpdateNotice.show(ctx, "تعذّر تحديث Stonx Reel", "افتح التطبيق وجرّب مرة ثانية. $why")
                Toast.makeText(ctx, "تعذّر تثبيت التحديث", Toast.LENGTH_LONG).show()
            }
        }
    }
}

/** Runs right after the new version is installed. */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        UpdateNotice.show(ctx, "تم تحديث Stonx Reel", "أنت الآن على ${BuildConfig.VERSION_NAME}. اضغط للفتح")
    }
}

// ---------- in-app flow ----------

private enum class Stage { Offer, NeedsPermission, Downloading, Installing, Failed }

/**
 * Checks GitHub each time the app comes to the front (at most every 2 minutes).
 * A newer version is offered in a dialog; nothing happens without "تحديث".
 * Progress is shown in the dialog and in a notification.
 */
@Composable
fun UpdateCheck() {
    val ctx = LocalContext.current
    val app = ctx.applicationContext
    val scope = rememberCoroutineScope()
    var release by remember { mutableStateOf<Release?>(null) }
    var stage by remember { mutableStateOf<Stage?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var lastCheck by remember { mutableLongStateOf(0L) }
    var skipped by remember { mutableIntStateOf(0) } // version the user said "later" to
    val apk = remember { File(ctx.cacheDir, "updates/farz.apk") }

    fun startDownload() {
        val r = release ?: return
        stage = Stage.Downloading
        progress = 0f
        scope.launch {
            UpdateNotice.show(app, "جاري تحديث Stonx Reel", "تنزيل ${r.name}…", progress = 0f, ongoing = true)
            var lastPct = -1
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    download(r.apkUrl, apk) { p ->
                        progress = p
                        val pct = (p * 100).toInt()
                        if (pct != lastPct) {
                            lastPct = pct
                            UpdateNotice.show(app, "جاري تحديث Stonx Reel", "تنزيل ${r.name}… $pct%", p, ongoing = true)
                        }
                    }
                }.isSuccess
            }
            if (!ok) {
                stage = Stage.Failed
                UpdateNotice.show(app, "تعذّر تحديث Stonx Reel", "ما قدر ينزّل التحديث. تأكد من النت.")
                return@launch
            }
            stage = Stage.Installing
            UpdateNotice.show(app, "جاري تحديث Stonx Reel", "تثبيت ${r.name}… التطبيق بيقفل ويرجع", -1f, ongoing = true)
            val installed = withContext(Dispatchers.IO) { runCatching { installApk(app, apk) }.isSuccess }
            if (!installed) {
                stage = Stage.Failed
                UpdateNotice.show(app, "تعذّر تحديث Stonx Reel", "ما قدر يثبّت التحديث.")
            }
        }
    }

    fun proceed() {
        if (!ctx.packageManager.canRequestPackageInstalls()) stage = Stage.NeedsPermission else startDownload()
    }

    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        proceed() // update either way; the notification is a bonus
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        // Back from the "install apps" setting: carry on by itself.
        if (stage == Stage.NeedsPermission && ctx.packageManager.canRequestPackageInstalls()) {
            startDownload()
            return@LifecycleEventEffect
        }
        if (stage != null) return@LifecycleEventEffect
        val now = System.currentTimeMillis()
        if (now - lastCheck < CHECK_EVERY_MS) return@LifecycleEventEffect
        lastCheck = now
        scope.launch {
            val latest = withContext(Dispatchers.IO) { fetchLatest() } ?: return@launch
            if (latest.versionCode <= BuildConfig.VERSION_CODE || latest.versionCode == skipped) return@launch
            release = latest
            stage = Stage.Offer
        }
    }

    val r = release ?: return
    val s = stage ?: return
    val busy = s == Stage.Downloading || s == Stage.Installing

    AlertDialog(
        onDismissRequest = { if (!busy) stage = null },
        title = {
            Text(
                when (s) {
                    Stage.Offer -> "فيه تحديث جديد"
                    Stage.NeedsPermission -> "خطوة وحدة قبل التحديث"
                    Stage.Downloading -> "جاري التنزيل…"
                    Stage.Installing -> "جاري التثبيت…"
                    Stage.Failed -> "ما تم التحديث"
                }
            )
        },
        text = {
            Column {
                when (s) {
                    Stage.Offer -> {
                        Text("أنت على ${BuildConfig.VERSION_NAME}، والجديد ${r.name.removePrefix("Stonx Reel ").removePrefix("فرز ")}.")
                        if (r.notes.isNotBlank()) {
                            Text(r.notes.lineSequence().first(), modifier = Modifier.padding(top = 8.dp))
                        }
                        Text("تحدّث الحين؟", modifier = Modifier.padding(top = 8.dp))
                    }
                    Stage.NeedsPermission -> Text(
                        "أندرويد يطلب تسمح لـ Stonx Reel يثبّت تحديثاته. فعّل \"السماح من هذا المصدر\" وارجع، والتحديث يكمل لحاله."
                    )
                    Stage.Downloading -> {
                        Text("${(progress * 100).toInt()}%")
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        )
                    }
                    Stage.Installing -> {
                        Text("التطبيق بيقفل ويرجع على النسخة الجديدة. لو طلب أندرويد تأكيد، اضغط \"تحديث\".")
                        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
                    }
                    Stage.Failed -> Text("صار خطأ أثناء التحديث. تأكد من النت وجرّب مرة ثانية.")
                }
            }
        },
        confirmButton = {
            when (s) {
                Stage.Offer, Stage.Failed -> TextButton(onClick = {
                    UpdateNotice.cancel(app)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                    ) {
                        askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        proceed()
                    }
                }) { Text(if (s == Stage.Failed) "حاول مرة ثانية" else "تحديث") }
                Stage.NeedsPermission -> TextButton(onClick = {
                    ctx.startActivity(
                        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    )
                }) { Text("افتح الإعداد") }
                else -> Unit
            }
        },
        dismissButton = {
            if (!busy) {
                TextButton(onClick = {
                    skipped = r.versionCode
                    stage = null
                }) { Text("بعدين") }
            }
        },
    )
}
