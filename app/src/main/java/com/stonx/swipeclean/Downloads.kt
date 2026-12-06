package com.stonx.swipeclean

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import java.io.File
import java.util.concurrent.Executors
import kotlin.concurrent.thread

sealed interface DlStatus {
    data object Waiting : DlStatus
    data class Running(val p: DlProgress) : DlStatus
    data object Saving : DlStatus
    data class Done(val path: String) : DlStatus
    /** [detail] is yt-dlp's own words, for copying when the plain [message] isn't enough. */
    data class Failed(val message: String, val detail: String = "") : DlStatus
    data object Canceled : DlStatus
}

/** One link in the queue. Its fields are Compose state, written on the main thread. */
class DlJob(val id: Long, val url: String, val mode: DlMode) {
    var title by mutableStateOf<String?>(null)
    var thumbnail by mutableStateOf<String?>(null)
    var status by mutableStateOf<DlStatus>(DlStatus.Waiting)
    @Volatile var cancelRequested = false
    @Volatile var processId: String? = null

    val finished get() = status is DlStatus.Done || status is DlStatus.Failed || status is DlStatus.Canceled
    val host: String get() = runCatching { java.net.URI(url).host.removePrefix("www.").removePrefix("m.") }.getOrNull() ?: url
}

sealed interface EngineState {
    data object Starting : EngineState
    data object Ready : EngineState
    data class Failed(val message: String) : EngineState
}

/** The download queue: one at a time, in order. The UI reads [jobs]; the service does the work. */
object Downloads {
    private const val TAG = "FarzDownloads"
    private val main = Handler(Looper.getMainLooper())

    val jobs = mutableStateListOf<DlJob>()
    var engine by mutableStateOf<EngineState>(EngineState.Starting)
        private set

    /** Told about each saved file so the feed can show it right away. */
    var onSaved: ((path: String, isVideo: Boolean) -> Unit)? = null

    private val urlRegex = Regex("""https?://[^\s]+""", RegexOption.IGNORE_CASE)

    /** All links in [text] (several lines → several downloads). */
    fun extractUrls(text: String?): List<String> =
        urlRegex.findAll(text.orEmpty()).map { it.value.trimEnd(')', ']', '}', ',', '.', ';', '"', '\'') }
            .distinct().toList()

    // ---------- engine ----------

    /** Unpacks python/ffmpeg on first run, then refreshes yt-dlp at most once a day. */
    fun initEngine(ctx: Context) {
        thread(name = "farz-dl-init") {
            try {
                YoutubeDL.getInstance().init(ctx)
                FFmpeg.getInstance().init(ctx)
                post { engine = EngineState.Ready }
                val prefs = ctx.getSharedPreferences("farz", Context.MODE_PRIVATE)
                val last = prefs.getLong("ytdlp_updated", 0L)
                if (System.currentTimeMillis() - last > 24 * 3600_000L) {
                    runCatching { YoutubeDL.getInstance().updateYoutubeDL(ctx) }
                        .onSuccess { prefs.edit().putLong("ytdlp_updated", System.currentTimeMillis()).apply() }
                        .onFailure { Log.w(TAG, "yt-dlp update failed, using bundled version", it) }
                }
            } catch (e: Throwable) {
                Log.e(TAG, "engine init failed", e)
                post { engine = EngineState.Failed(e.message ?: e.toString()) }
            }
        }
    }

    fun waitForEngine(timeoutMs: Long): Boolean {
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            when (engine) {
                EngineState.Ready -> return true
                is EngineState.Failed -> return false
                EngineState.Starting -> Thread.sleep(200)
            }
        }
        return engine == EngineState.Ready
    }

    // ---------- queue ----------

    private val worker = Executors.newSingleThreadExecutor()

    fun enqueue(ctx: Context, url: String, mode: DlMode, title: String? = null) {
        val job = DlJob(System.nanoTime(), url, mode)
        job.title = title
        jobs.add(job)
        save(ctx)
        DownloadService.ensureRunning(ctx)
        worker.execute { process(ctx.applicationContext, job) }
    }

    fun retry(ctx: Context, job: DlJob) {
        jobs.remove(job)
        enqueue(ctx, job.url, job.mode)
    }

    /** Waiting: dropped before it starts. Running: the yt-dlp process is stopped. */
    fun cancel(job: DlJob) {
        job.cancelRequested = true
        if (job.status == DlStatus.Waiting) main.postDelayed({ jobs.remove(job) }, 1500)
        if (job.status == DlStatus.Waiting) job.status = DlStatus.Canceled
        job.processId?.let { runCatching { YoutubeDL.getInstance().destroyProcessById(it) } }
    }

    fun remove(job: DlJob) {
        if (!job.finished) cancel(job)
        jobs.remove(job)
    }

    // ---------- the queue survives closing the app ----------

    private fun queueFile(ctx: Context) = File(ctx.filesDir, "download_queue.json")

    /** Saves what is still to download (waiting or running). Called on the main thread. */
    private fun save(ctx: Context) {
        val arr = org.json.JSONArray()
        jobs.filter { !it.finished && !it.cancelRequested }.forEach {
            arr.put(org.json.JSONObject().put("u", it.url).put("m", it.mode.name).put("t", it.title))
        }
        runCatching { queueFile(ctx).writeText(arr.toString()) }
    }

    private var restored = false

    /** On opening the app: puts back what was still downloading or waiting last time. Starts over. */
    fun restore(ctx: Context) {
        if (restored) return
        restored = true
        val f = queueFile(ctx)
        val arr = runCatching { org.json.JSONArray(f.readText()) }.getOrNull() ?: return
        f.delete()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            enqueue(ctx, o.getString("u"), runCatching { DlMode.valueOf(o.getString("m")) }.getOrDefault(DlMode.VIDEO),
                o.optString("t").takeIf { it.isNotBlank() && it != "null" })
        }
    }

    fun clearFinished() = jobs.removeAll { it.finished }

    val activeCount get() = jobs.count { !it.finished }

    private fun post(block: () -> Unit) = main.post(block)

    private fun process(ctx: Context, job: DlJob) {
        if (job.cancelRequested) {
            post { job.status = DlStatus.Canceled; DownloadService.refresh(ctx); save(ctx) }
            return
        }
        val wake = (ctx.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "farz:download")
        try {
            wake.acquire(3 * 3600_000L)
            post { job.status = DlStatus.Running(DlProgress("تجهيز محرك التنزيل…")); DownloadService.refresh(ctx) }
            if (!waitForEngine(180_000)) {
                throw IllegalStateException((engine as? EngineState.Failed)?.message ?: "محرك التنزيل ما اشتغل")
            }
            var lastShown = 0L
            val file = DownloadEngine(
                ctx,
                onProcessId = { job.processId = it },
                onTitle = { t -> post { if (job.title == null) { job.title = t; save(ctx) } } },
                onThumbnail = { f -> post { job.thumbnail = f.path } },
            ).run(job.url, job.mode) { p ->
                // At most ~6 updates a second: smooth bar without flooding the UI.
                val now = System.currentTimeMillis()
                if (now - lastShown > 150 || p.fraction == null) {
                    lastShown = now
                    post { if (!job.cancelRequested) { job.status = DlStatus.Running(p); DownloadService.refresh(ctx) } }
                }
            }
            if (job.cancelRequested) throw InterruptedException()
            post { job.status = DlStatus.Saving; DownloadService.refresh(ctx) }
            val saved = saveToDownloads(ctx, file)
            file.parentFile?.deleteRecursively()
            post {
                job.status = DlStatus.Done(saved.path)
                if (job.title == null) job.title = saved.nameWithoutExtension
                val ext = saved.extension.lowercase()
                if (ext !in AUDIO_EXT) onSaved?.invoke(saved.path, ext !in IMAGE_EXT)
                DownloadService.result(ctx, job)
                save(ctx)
                // The queue is for what is still downloading: a finished one leaves shortly after.
                main.postDelayed({ jobs.remove(job); job.thumbnail?.let { File(it).delete() } }, 4000)
            }
        } catch (e: Throwable) {
            val canceled = job.cancelRequested
            post {
                job.status = if (canceled) DlStatus.Canceled else DlStatus.Failed(shortError(e), (e.message ?: e.toString()).takeLast(3000))
                DownloadService.result(ctx, job)
                save(ctx)
                if (canceled) main.postDelayed({ jobs.remove(job) }, 1500)
            }
        } finally {
            job.processId = null
            if (wake.isHeld) wake.release()
        }
    }

    /** Into Download/Farz, which is what the "التنزيلات" category shows. */
    private fun saveToDownloads(ctx: Context, file: File): File {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "Farz")
        dir.mkdirs()
        var target = File(dir, file.name.replace(Regex("""[\\/:*?"<>|]"""), "_"))
        var n = 2
        while (target.exists()) {
            target = File(dir, "${file.nameWithoutExtension} ($n).${file.extension}")
            n++
        }
        if (!file.renameTo(target)) {
            file.copyTo(target)
            file.delete()
        }
        MediaScannerConnection.scanFile(ctx, arrayOf(target.path), null, null)
        return target
    }

    private fun shortError(e: Throwable): String {
        val msg = e.message ?: e.toString()
        val line = msg.lines().lastOrNull { it.contains("ERROR", ignoreCase = true) }
            ?: msg.lines().firstOrNull { it.isNotBlank() } ?: msg
        return friendly(line).take(220)
    }

    /** The common failures, said plainly. */
    private fun friendly(line: String): String {
        val l = line.lowercase()
        return when {
            "unsupported url" in l -> "الموقع هذا غير مدعوم"
            "private" in l || "login" in l || "sign in" in l -> "المحتوى خاص أو يحتاج تسجيل دخول"
            "requested format" in l -> "يوتيوب ما أعطى صيغة تنفع، جرّب تاني بعد شوية"
            "content isn't available" in l || "try again later" in l -> "يوتيوب مانع التنزيل مؤقتًا، جرّب بعد شوية"
            "video unavailable" in l || "not available" in l -> "الفيديو غير متاح"
            "unable to download webpage" in l || "network" in l || "timed out" in l -> "مشكلة في الاتصال بالنت"
            else -> line.removePrefix("ERROR:").trim()
        }
    }

    private val AUDIO_EXT = setOf("mp3", "m4a", "opus", "ogg", "wav", "aac", "flac")
    private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "heic")
}

/** Keeps downloads alive in the background, with a progress notification and a cancel action. */
class DownloadService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        channels(this)
        ServiceCompat.startForeground(
            this, ONGOING_ID, ongoing(this), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        if (intent?.action == ACTION_CANCEL) {
            Downloads.jobs.filter { !it.finished }.forEach { Downloads.cancel(it) }
        }
        if (Downloads.activeCount == 0) stopSelfNow()
        return START_NOT_STICKY
    }

    private fun stopSelfNow() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        private const val ACTION_CANCEL = "com.stonx.swipeclean.CANCEL_DOWNLOADS"
        private const val CH_PROGRESS = "dl_progress"
        private const val CH_RESULT = "dl_result"
        private const val ONGOING_ID = 8001

        fun ensureRunning(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java))
        }

        private fun channels(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CH_PROGRESS, "التنزيلات الجارية", NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel(CH_RESULT, "نتائج التنزيل", NotificationManager.IMPORTANCE_DEFAULT))
        }

        private fun openApp(ctx: Context) = PendingIntent.getActivity(
            ctx, 1,
            Intent(ctx, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_DOWNLOADS)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )

        private fun ongoing(ctx: Context): Notification {
            val active = Downloads.jobs.filter { !it.finished }
            val job = active.firstOrNull { it.status !is DlStatus.Waiting } ?: active.firstOrNull()
            val run = (job?.status as? DlStatus.Running)?.p
            val title = job?.title ?: job?.host ?: "Stonx Reel"
            val text = buildString {
                append(
                    when (job?.status) {
                        is DlStatus.Running -> run!!.stage + (run.fraction?.let { " ${(it * 100).toInt()}%" } ?: "")
                        DlStatus.Saving -> "جاري الحفظ…"
                        else -> "في الانتظار"
                    }
                )
                if (active.size > 1) append(" · ${active.size - 1} في الطابور")
            }
            val cancel = PendingIntent.getService(
                ctx, 2, Intent(ctx, DownloadService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE,
            )
            return NotificationCompat.Builder(ctx, CH_PROGRESS)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(openApp(ctx))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setProgress(100, ((run?.fraction ?: 0f) * 100).toInt(), run?.fraction == null)
                .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إلغاء الكل", cancel)
                .build()
        }

        /** Updates the ongoing notification, or stops the service when the queue is empty. */
        fun refresh(ctx: Context) {
            if (Downloads.activeCount == 0) {
                ctx.getSystemService(NotificationManager::class.java).cancel(ONGOING_ID)
                ctx.stopService(Intent(ctx, DownloadService::class.java))
                return
            }
            channels(ctx)
            runCatching { ctx.getSystemService(NotificationManager::class.java).notify(ONGOING_ID, ongoing(ctx)) }
        }

        fun result(ctx: Context, job: DlJob) {
            refresh(ctx)
            if (job.status == DlStatus.Canceled) return
            val ok = job.status is DlStatus.Done
            val n = NotificationCompat.Builder(ctx, CH_RESULT)
                .setSmallIcon(if (ok) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
                .setContentTitle(if (ok) "تم التنزيل" else "فشل التنزيل")
                .setContentText(if (ok) job.title ?: job.host else (job.status as DlStatus.Failed).message)
                .setContentIntent(openApp(ctx))
                .setAutoCancel(true)
                .build()
            runCatching { ctx.getSystemService(NotificationManager::class.java).notify((job.id % 100000).toInt() + 9000, n) }
        }
    }
}
