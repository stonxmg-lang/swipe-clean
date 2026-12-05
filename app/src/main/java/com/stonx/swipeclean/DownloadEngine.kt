package com.stonx.swipeclean

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

enum class DlMode { VIDEO, AUDIO }

/** What the engine reports while it works. [fraction] is 0..1 for the whole job, or null when unknown. */
data class DlProgress(
    val stage: String,
    val fraction: Float? = null,
    val size: String? = null,
    val speed: String? = null,
    val eta: String? = null,
)

/**
 * Runs yt-dlp for one link and returns the finished file (in the app cache).
 * Ported from Stown. Progress covers the whole job: yt-dlp downloads video and audio
 * as separate parts (each 0–100%), then merges them; here that becomes one bar.
 */
class DownloadEngine(
    private val context: Context,
    private val onProcessId: (String) -> Unit = {},
    private val onTitle: (String) -> Unit = {},
    private val onThumbnail: (File) -> Unit = {},
) {

    private data class Profile(val extractorArgs: String?, val useJs: Boolean)

    fun run(url: String, mode: DlMode, onProgress: (DlProgress) -> Unit): File {
        val base = File(context.cacheDir, "dl/${System.currentTimeMillis()}")
        base.mkdirs()

        // Instagram photo posts have no video stream; for VIDEO mode we turn them into
        // a real video: the picture(s) + the post's song, with ffmpeg.
        if (mode == DlMode.VIDEO && "instagram.com" in url) {
            try {
                return runProfiles(url, mode, base, onProgress)
            } catch (e: Exception) {
                if ("no video in this post" !in (e.message ?: "").lowercase()) throw e
                onProgress(DlProgress("تحويل الصور إلى فيديو…"))
                return instagramSlideshow(url, base, onProgress)
            }
        }
        return runProfiles(url, mode, base, onProgress)
    }

    private fun runProfiles(url: String, mode: DlMode, base: File, onProgress: (DlProgress) -> Unit): File {
        val jsAvailable = findQjs() != null
        // "android" client first: plain direct streams (fast, audio included). Default client as
        // a quality fallback, tv_embedded last because it never needs a PO token.
        val profiles = listOf(
            Profile("youtube:player_client=android", jsAvailable),
            Profile(null, jsAvailable),
            Profile("youtube:player_client=tv_embedded", jsAvailable),
        )

        var lastError: Exception? = null
        var jsBroken = false

        for ((index, profile) in profiles.withIndex()) {
            if (index > 0) onProgress(DlProgress("محاولة بطريقة ثانية (${index + 1} من ${profiles.size})…"))
            // Each attempt gets its own folder, so a broken leftover is never picked up.
            val dir = File(base, "a${index + 1}").apply { mkdirs() }
            val request = build(url, mode, dir, profile.useJs && !jsBroken)
            profile.extractorArgs?.let { request.addOption("--extractor-args", it) }
            try {
                execute(request, mode, onProgress)
                val files = dir.listFiles()?.filter { it.isFile && !isTemp(it.name) }.orEmpty()
                val best = files.maxByOrNull { it.length() }
                if (best != null) {
                    val out = File(base, best.name)
                    if (best.renameTo(out)) {
                        base.listFiles()?.forEach { if (it.isDirectory) it.deleteRecursively() }
                        return out
                    }
                    return best
                }
                lastError = IllegalStateException("لم يتم العثور على الملف بعد التنزيل")
            } catch (e: Exception) {
                lastError = e
                when {
                    looksLikeOptionError(e) -> jsBroken = true
                    isRetryableMediaError(e) -> continue
                    else -> throw e
                }
            }
        }
        base.deleteRecursively()
        throw lastError ?: IllegalStateException("فشل التنزيل")
    }

    // ---------- progress ----------

    private val formatsLine = Regex("""Downloading \d+ format\(s\): (\S+)""")
    private val destLine = Regex("""\[download] Destination: (.+)$""")
    private val thumbLine = Regex("""Writing video thumbnail .* to: (.+)$""")
    private val pctLine = Regex(
        """\[download]\s+([\d.]+)%\s+of\s+~?\s*([\d.]+\s*\w+)(?:\s+at\s+(\S+))?(?:\s+ETA\s+(\S+))?"""
    )

    private fun execute(request: YoutubeDLRequest, mode: DlMode, onProgress: (DlProgress) -> Unit) {
        val processId = "farz-${System.nanoTime()}"
        onProcessId(processId)

        var parts = if (mode == DlMode.VIDEO) 2 else 1 // corrected once yt-dlp names the formats
        var part = 0
        var lastFraction = 0f
        onProgress(DlProgress("جاري التحضير…"))

        YoutubeDL.getInstance().execute(request, processId) { progress, _, line ->
            val l = line ?: return@execute
            formatsLine.find(l)?.let { parts = it.groupValues[1].split('+').size.coerceAtLeast(1) }
            // The thumbnail is written before the video: hand it over and take it out of the
            // folder, so it is never mistaken for the result.
            thumbLine.find(l)?.let { m ->
                val f = File(m.groupValues[1].trim())
                if (f.exists()) {
                    val keep = File(context.cacheDir, "dl-thumbs/${f.name}")
                    keep.parentFile?.mkdirs()
                    if (f.renameTo(keep) || runCatching { f.copyTo(keep, true); f.delete() }.isSuccess) onThumbnail(keep)
                }
            }
            destLine.find(l)?.let { m ->
                part = (part + 1).coerceAtMost(parts)
                titleOf(File(m.groupValues[1]).nameWithoutExtension)?.let(onTitle)
            }
            when {
                "[Merger]" in l || "[VideoRemuxer]" in l || "[VideoConvertor]" in l ->
                    onProgress(DlProgress("دمج الصوت مع الفيديو…", fraction = null))
                "[ExtractAudio]" in l ->
                    onProgress(DlProgress("تحويل إلى MP3…", fraction = null))
                else -> {
                    val m = pctLine.find(l)
                    val pct = m?.groupValues?.get(1)?.toFloatOrNull() ?: progress.takeIf { it >= 0f }
                    if (pct != null) {
                        val p = part.coerceAtLeast(1)
                        // Never go backwards when the next part starts at 0%.
                        val whole = (((p - 1) + pct / 100f) / parts).coerceIn(0f, 1f)
                        lastFraction = maxOf(lastFraction, whole)
                        val stage = when {
                            parts == 1 -> "جاري التنزيل"
                            p == 1 -> "تنزيل الفيديو"
                            else -> "تنزيل الصوت"
                        }
                        onProgress(
                            DlProgress(
                                stage, lastFraction,
                                size = m?.groupValues?.get(2)?.let(::arabicUnits),
                                speed = m?.groupValues?.get(3)?.takeIf { "Unknown" !in it }?.let(::arabicUnits),
                                eta = m?.groupValues?.get(4)?.takeIf { "Unknown" !in it },
                            )
                        )
                    }
                }
            }
        }
    }

    /** "%(title).80s [%(id)s]" → title */
    private fun titleOf(name: String): String? =
        name.replace(Regex("""\s*\[[^\]]+]$"""), "").replace(Regex("""\.f\d+$"""), "").trim().ifBlank { null }

    private fun arabicUnits(s: String) = s.replace("MiB", " م.ب").replace("KiB", " ك.ب").replace("GiB", " ج.ب")
        .replace("/s", "/ث")

    // ---------- Instagram photo posts ----------

    private fun instagramSlideshow(url: String, base: File, onProgress: (DlProgress) -> Unit): File {
        val shortcode = Regex("""/(?:p|reel|reels)/([A-Za-z0-9_-]+)""").find(url)?.groupValues?.get(1)
            ?: throw IllegalStateException("تعذر قراءة رابط انستجرام")
        val work = File(base, "ig").apply { mkdirs() }

        onProgress(DlProgress("قراءة البوست…"))
        val page = httpGet("https://www.instagram.com/p/$shortcode/", withCookies = true)
        val imageUrls = Regex(""""display_url"\s*:\s*"([^"]+)"""").findAll(page)
            .map { it.groupValues[1].replace("\\u0026", "&") }.distinct().toList()
        if (imageUrls.isEmpty()) {
            throw IllegalStateException("انستجرام يطلب تسجيل الدخول لعرض هذا البوست، ضع cookies.txt")
        }

        val images = imageUrls.take(20).mapIndexed { i, u ->
            onProgress(DlProgress("تنزيل الصور…", (i.toFloat() / imageUrls.size.coerceAtMost(20)) * 0.8f))
            File(work, "img_%02d.jpg".format(i + 1)).also { httpDownload(u, it, withCookies = false) }
        }

        onProgress(DlProgress("البحث عن الصوت…", 0.85f))
        val audioUrl = listOf(
            Regex(""""progressive_download_url"\s*:\s*"([^"]+)""""),
            Regex(""""audio_url"\s*:\s*"([^"]+)""""),
        ).firstNotNullOfOrNull { it.find(page)?.groupValues?.get(1)?.replace("\\u0026", "&") }
        val audio = audioUrl?.let {
            runCatching { File(work, "audio.m4a").also { f -> httpDownload(it, f, withCookies = true) } }
                .getOrNull()?.takeIf { f -> f.length() > 0L }
        }

        onProgress(DlProgress("صناعة الفيديو…", 0.9f))
        val out = File(work, "out.mp4")
        makeVideo(images, audio, out)
        if (!out.exists() || out.length() == 0L) throw IllegalStateException("فشل إنشاء الفيديو من الصور")
        onTitle("Instagram $shortcode")
        val finalFile = File(base, "instagram_$shortcode.mp4")
        out.renameTo(finalFile)
        work.deleteRecursively()
        return finalFile
    }

    private fun makeVideo(images: List<File>, audio: File?, out: File) {
        val single = images.size == 1
        val cmd = StringBuilder("-y ")
        if (single) cmd.append("-loop 1 -i ${images[0].absolutePath} ")
        else images.forEach { cmd.append("-loop 1 -t $SEG -i ${it.absolutePath} ") }

        val audioIndex = if (single) 1 else images.size
        if (audio != null) {
            cmd.append(if (single) "-i ${audio.absolutePath} " else "-stream_loop -1 -i ${audio.absolutePath} ")
        } else {
            cmd.append("-f lavfi -i anullsrc=r=44100:cl=stereo ")
        }
        if (!single) {
            val filter = buildString {
                images.indices.forEach { append("[$it:v]fps=30,scale=trunc(iw/2)*2:trunc(ih/2)*2,format=yuv420p[v$it];") }
                images.indices.forEach { append("[v$it]") }
                append("concat=n=${images.size}:v=1:a=0[v]")
            }
            cmd.append("-filter_complex $filter -map [v] -map $audioIndex:a ")
            cmd.append("-c:v libx264 -preset veryfast -crf 23 -c:a aac -b:a 192k ")
            cmd.append("-t ${images.size * SEG} -movflags +faststart ${out.absolutePath}")
        } else {
            cmd.append("-r 1 -c:v libx264 -preset veryfast -crf 23 -pix_fmt yuv420p ")
            cmd.append("-c:a aac -b:a 192k -shortest -movflags +faststart ${out.absolutePath}")
        }
        runFfmpeg(cmd.toString())
    }

    /** The library's ffmpeg module has no execute API, so run its binary directly. */
    private fun runFfmpeg(cmd: String) {
        val binDir = File(context.applicationInfo.nativeLibraryDir)
        val ffmpeg = File(binDir, "libffmpeg.so")
        if (!ffmpeg.exists()) throw IllegalStateException("الملف التنفيذي ffmpeg غير موجود")
        val packages = File(context.noBackupFilesDir, "youtubedl-android/packages")
        val ldPath = listOf("python", "ffmpeg").joinToString(":") { File(packages, it).absolutePath + "/usr/lib" }
        val args = mutableListOf(ffmpeg.absolutePath).apply { addAll(cmd.split(" ").filter { it.isNotEmpty() }) }
        val pb = ProcessBuilder(args).redirectErrorStream(true)
        pb.environment().apply {
            this["LD_LIBRARY_PATH"] = ldPath
            this["PATH"] = (System.getenv("PATH") ?: "") + ":" + binDir.absolutePath
            this["TMPDIR"] = context.cacheDir.absolutePath
        }
        val proc = pb.start()
        val output = proc.inputStream.bufferedReader().use { it.readText() }
        val code = proc.waitFor()
        if (code != 0) throw IllegalStateException("ffmpeg فشل (كود $code): ${output.takeLast(400)}")
    }

    private fun httpGet(url: String, withCookies: Boolean): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 20_000
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
        if (withCookies) cookieHeader()?.let { conn.setRequestProperty("Cookie", it) }
        return try {
            if (conn.responseCode != 200) throw IllegalStateException("HTTP ${conn.responseCode} أثناء قراءة البوست")
            conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            conn.disconnect()
        }
    }

    private fun httpDownload(url: String, out: File, withCookies: Boolean) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 120_000
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.setRequestProperty("Referer", "https://www.instagram.com/")
        if (withCookies) cookieHeader()?.let { conn.setRequestProperty("Cookie", it) }
        try {
            if (conn.responseCode != 200) throw IllegalStateException("HTTP ${conn.responseCode} أثناء التنزيل")
            conn.inputStream.use { input -> out.outputStream().use { input.copyTo(it) } }
        } finally {
            conn.disconnect()
        }
    }

    private fun cookieHeader(): String? = cookiesFile()?.readLines()
        ?.filter { it.isNotBlank() && !it.startsWith("#") }
        ?.mapNotNull { line -> line.split("\t").takeIf { it.size >= 7 }?.let { it[5] + "=" + it[6] } }
        ?.joinToString("; ")?.ifBlank { null }

    private fun findQjs(): File? =
        File(context.applicationInfo.nativeLibraryDir, "libqjs.so").takeIf { it.exists() }

    private fun build(url: String, mode: DlMode, dir: File, withJs: Boolean): YoutubeDLRequest {
        val request = YoutubeDLRequest(url)
        request.addOption("--no-playlist")
        request.addOption("--newline")
        request.addOption("--write-thumbnail") // shown in the queue while downloading
        request.addOption("-o", File(dir, "%(title).80s [%(id)s].%(ext)s").absolutePath)
        // Optional members-only support: a Netscape cookies.txt in Android/data/<app>/files/.
        cookiesFile()?.let { request.addOption("--cookies", it.absolutePath) }
        request.addOption("--user-agent", USER_AGENT)
        request.addOption("--retries", "10")
        request.addOption("--fragment-retries", "10")
        request.addOption("--extractor-retries", "3")
        request.addOption("--check-formats")
        request.addOption("-N", "4")
        when (mode) {
            DlMode.VIDEO -> {
                // AAC audio: Opus-in-MP4 plays silent on many Android players.
                request.addOption("-f", "bv*+ba[ext=m4a]/bv*+ba[acodec^=mp4a]/bv*+ba/b")
                request.addOption("--merge-output-format", "mp4")
            }
            DlMode.AUDIO -> {
                request.addOption("-f", "ba[ext=m4a]/ba/b")
                request.addOption("-x")
                request.addOption("--audio-format", "mp3")
                request.addOption("--audio-quality", "0")
            }
        }
        val qjs = findQjs()
        if (withJs && qjs != null) {
            request.addOption("--js-runtimes", "quickjs:${qjs.absolutePath}")
            request.addOption("--remote-components", "ejs:github")
        }
        return request
    }

    private fun cookiesFile(): File? =
        context.getExternalFilesDir(null)?.let { File(it, "cookies.txt") }?.takeIf { it.isFile && it.length() > 0 }

    private fun isTemp(name: String): Boolean {
        val n = name.lowercase()
        return ".part" in n || n.endsWith(".ytdl") || n.endsWith(".temp") || n.endsWith(".tmp") || n.endsWith(".json")
    }

    private fun looksLikeOptionError(e: Throwable): Boolean {
        val m = (e.message ?: "").lowercase()
        return "no such option" in m || "unrecognized arguments" in m || "unknown option" in m
    }

    private fun isRetryableMediaError(e: Throwable): Boolean {
        val m = (e.message ?: "").lowercase()
        return "403" in m || "unable to download video data" in m || "unable to download webpage" in m ||
            "forbidden" in m
    }

    companion object {
        private const val SEG = 5
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
