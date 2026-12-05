package com.stonx.swipeclean.room

import android.content.Context
import android.os.StatFs
import android.util.Log
import com.stonx.swipeclean.Downloads
import com.stonx.swipeclean.Native
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.SecureRandom
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.concurrent.thread

class HttpError(val code: Int, message: String, val received: Long? = null) : Exception(message)

/**
 * Movies on this phone: chunked upload → (ffmpeg remux when needed) → fast cutter → parts on demand.
 * Nothing is re-encoded for a normal H.264 MP4; a part is the original bytes with a tiny new header,
 * kept in a small memory cache so several viewers asking for the same part cost one read.
 */
class Movies(private val ctx: Context, private val dir: File) {
    /** [local]: a video already on this phone, picked in Farz. It is read in place and never deleted. */
    class Movie(val mid: String, val room: String, val cid: String, val name: String, val size: Long, var src: File, val local: Boolean = false) {
        @Volatile var received = 0L
        @Volatile var status = "uploading"
        @Volatile var stage = "upload"
        @Volatile var pct = 0.0
        @Volatile var codec = ""
        @Volatile var error: String? = null
        @Volatile var plan: Mp4Plan? = null
        @Volatile var dead = false
        @Volatile var ff: Process? = null
        @Volatile var touched = System.currentTimeMillis()
    }

    private val movies = ConcurrentHashMap<String, Movie>()
    private val byRoom = ConcurrentHashMap<String, String>()
    private val cache = object : LinkedHashMap<String, ByteArray>(16, 0.75f, true) {}
    private var cacheSize = 0L
    private val building = ConcurrentHashMap<String, CompletableFuture<ByteArray>>()
    private val pool = Executors.newFixedThreadPool(2)

    fun get(mid: String): Movie? = movies[mid]

    fun wipe(mid: String) {
        val m = movies.remove(mid)
        if (m != null) {
            byRoom.remove(m.room, mid)
            m.dead = true
            m.ff?.destroyForcibly()
        }
        synchronized(cache) {
            val it = cache.entries.iterator()
            while (it.hasNext()) { val e = it.next(); if (e.key.startsWith("$mid:")) { cacheSize -= e.value.size; it.remove() } }
        }
        File(dir, mid).deleteRecursively()
    }

    fun wipeAll() {
        movies.keys.toList().forEach(::wipe)
        dir.deleteRecursively()
    }

    fun start(room: String, cid: String, name: String?, size: Long): Movie {
        if (size <= 0) throw HttpError(400, "bad size")
        dir.mkdirs()
        val free = runCatching { StatFs(dir.path).availableBytes }.getOrNull()
        // the movie is stored once; a converted copy may need as much again
        if (free != null && free < size * 1.15 + 300L * 1048576) {
            throw HttpError(507, "Not enough free space on the server (${free / 1048576} MB free)")
        }
        val rnd = ByteArray(2).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val mid = "m" + System.currentTimeMillis().toString(36) + rnd
        val mdir = File(dir, mid).apply { mkdirs() }
        val m = Movie(mid, room, cid, (name ?: "movie").take(200), size, File(mdir, "src"))
        m.src.createNewFile()
        movies[mid] = m
        return m
    }

    /** The movie picked in Farz: no upload, it is prepared straight from where it lies. */
    fun startLocal(room: String, file: File): Movie {
        dir.mkdirs()
        val rnd = ByteArray(2).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val mid = "m" + System.currentTimeMillis().toString(36) + rnd
        File(dir, mid).mkdirs()
        val m = Movie(mid, room, "", file.nameWithoutExtension.take(200), file.length(), file, local = true)
        m.received = m.size
        movies[mid] = m
        finish(m)
        return m
    }

    /** One chunk at [offset]; a retry of a chunk that already landed is accepted and ignored. Always reads the body. */
    fun writeChunk(m: Movie, offset: Long, len: Long, body: InputStream): Long = synchronized(m) {
        if (m.status != "uploading") { drain(body, len); throw HttpError(409, "not uploading") }
        if (offset > m.received) { drain(body, len); throw HttpError(409, "gap", m.received) }
        if (offset < m.received) { drain(body, len); return m.received }
        if (len < 0 || offset + len > m.size) { drain(body, len); throw HttpError(400, "bad length") }
        var got = 0L
        RandomAccessFile(m.src, "rw").use { f ->
            f.seek(offset)
            val buf = ByteArray(256 * 1024)
            while (got < len) {
                val r = body.read(buf, 0, minOf(buf.size.toLong(), len - got).toInt())
                if (r < 0) break
                f.write(buf, 0, r)
                got += r
            }
        }
        if (got != len) throw HttpError(400, "short chunk")
        m.received = offset + len
        m.pct = m.received.toDouble() / m.size
        m.touched = System.currentTimeMillis()
        m.received
    }

    fun finish(m: Movie) {
        if (m.status != "uploading") return
        if (m.received != m.size) throw HttpError(409, "incomplete upload (${m.received}/${m.size})")
        m.status = "processing"
        thread(name = "room-prepare") { process(m) }
    }

    private fun plan(file: File): Mp4Plan? = try {
        Mp4Cut.prepare(file, TARGET_BYTES, FIRST_BYTES)
    } catch (e: Exception) {
        Log.w(TAG, "plan failed", e); null
    }

    private class Info(val duration: Double, val vCodec: String?, val aCodec: String?)

    private fun ffprobe(file: File): Info? = try {
        val p = Native.process(ctx, "ffprobe", listOf("-v", "error", "-print_format", "json", "-show_format", "-show_streams", file.path)).start()
        val err = thread { p.errorStream.readBytes() }
        val out = p.inputStream.bufferedReader().readText()
        err.join()
        if (p.waitFor() != 0) null else {
            val j = JSONObject(out)
            val streams = j.optJSONArray("streams") ?: JSONArray()
            var v: String? = null
            var a: String? = null
            for (i in 0 until streams.length()) {
                val s = streams.getJSONObject(i)
                val attached = s.optJSONObject("disposition")?.optInt("attached_pic") == 1
                when (s.optString("codec_type")) {
                    "video" -> if (v == null && !attached) v = s.optString("codec_name")
                    "audio" -> if (a == null) a = s.optString("codec_name")
                }
            }
            Info(j.optJSONObject("format")?.optString("duration")?.toDoubleOrNull() ?: 0.0, v, a)
        }
    } catch (e: Exception) {
        Log.w(TAG, "ffprobe failed", e); null
    }

    private fun remux(m: Movie, info: Info?) {
        m.stage = "convert"; m.pct = 0.0
        val out = File(File(dir, m.mid), "conv.mp4")
        val audioOk = info?.aCodec in setOf("aac", "mp3")
        val args = mutableListOf("-y", "-nostdin", "-i", m.src.path, "-map", "0:v:0", "-map", "0:a:0?", "-sn", "-dn", "-c:v", "copy")
        if (info?.vCodec == "hevc") args += listOf("-tag:v", "hvc1")
        args += if (audioOk) listOf("-c:a", "copy") else listOf("-c:a", "aac", "-b:a", "192k", "-ac", "2")
        args += listOf("-movflags", "+faststart", "-progress", "pipe:1", "-nostats", out.path)
        val p = Native.process(ctx, "ffmpeg", args).start()
        m.ff = p
        var errTail = ""
        val err = thread { p.errorStream.bufferedReader().forEachLine { errTail = (errTail + "\n" + it).takeLast(4000) } }
        val dur = info?.duration ?: 0.0
        val re = Regex("""^out_time_(?:us|ms)=(\d+)""")
        p.inputStream.bufferedReader().forEachLine { l ->
            re.find(l)?.let { if (dur > 0) m.pct = minOf(0.99, it.groupValues[1].toDouble() / 1e6 / dur) }
        }
        val code = p.waitFor()
        err.join()
        m.ff = null
        if (m.dead) throw IllegalStateException("cancelled")
        if (code != 0) throw IllegalStateException("ffmpeg failed: " + (errTail.lines().lastOrNull { it.isNotBlank() } ?: code))
        if (m.local) {
            m.src = out // the user's own file stays untouched
        } else {
            // the converted copy replaces the upload (saves space)
            m.src.delete()
            out.renameTo(m.src)
        }
    }

    private fun process(m: Movie) {
        try {
            m.stage = "probe"; m.pct = 0.0
            var p = plan(m.src)
            if (p == null) {
                if (!Downloads.waitForEngine(180_000)) throw IllegalStateException("ffmpeg is not ready")
                remux(m, ffprobe(m.src))
                m.stage = "probe"
                p = plan(m.src)
            }
            if (p == null) throw IllegalStateException("This movie could not be prepared (unsupported file)")
            if (m.dead) return
            m.plan = p
            m.codec = p.videoCodec
            m.status = "ready"; m.stage = "ready"; m.pct = 1.0
            val prev = byRoom.put(m.room, m.mid)
            if (prev != null && prev != m.mid) wipe(prev) // the room's old movie goes once the new one is ready
            for (i in 0 until minOf(3, p.durations.size)) partAsync(m, i) // warm the start
        } catch (e: Exception) {
            if (m.dead) return
            m.status = "error"
            m.error = e.message ?: e.toString()
            Log.w(TAG, "movie ${m.mid} failed: ${m.error}")
        }
    }

    private fun partAsync(m: Movie, i: Int): CompletableFuture<ByteArray> {
        val key = "${m.mid}:$i"
        synchronized(cache) { cache[key] }?.let { return CompletableFuture.completedFuture(it) }
        return building.computeIfAbsent(key) {
            CompletableFuture.supplyAsync({
                val buf = m.plan!!.build(i)
                if (!m.dead) synchronized(cache) {
                    cache[key] = buf
                    cacheSize += buf.size
                    while (cacheSize > CACHE_BYTES && cache.size > 1) {
                        val first = cache.entries.iterator().next()
                        cacheSize -= first.value.size
                        cache.remove(first.key)
                    }
                }
                buf
            }, pool).whenComplete { _, _ -> building.remove(key) }
        }
    }

    fun part(mid: String, i: Int): ByteArray? {
        val m = movies[mid] ?: return null
        val count = m.plan?.durations?.size ?: return null
        if (m.status != "ready" || i !in 0 until count) return null
        m.touched = System.currentTimeMillis()
        val buf = partAsync(m, i).get()
        if (i + 1 < count) partAsync(m, i + 1) // the next one is almost always asked for next
        return buf
    }

    fun status(m: Movie): JSONObject = JSONObject().apply {
        put("status", m.status); put("stage", m.stage); put("pct", m.pct)
        put("received", m.received); put("size", m.size); put("name", m.name); put("codec", m.codec)
        put("error", m.error ?: JSONObject.NULL)
        if (m.status == "ready") put("parts", JSONArray().apply {
            m.plan!!.durations.forEachIndexed { i, d -> put(JSONObject().put("i", i).put("duration", d)) }
        })
    }

    companion object {
        private const val TAG = "FarzRoom"
        private const val TARGET_BYTES = 12L * 1024 * 1024
        private const val FIRST_BYTES = 3L * 1024 * 1024
        private const val CACHE_BYTES = 96L * 1024 * 1024 // a phone has less memory to spare than a server

        fun drain(body: InputStream, len: Long) {
            var left = len
            val buf = ByteArray(64 * 1024)
            while (left > 0) {
                val r = body.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (r < 0) break
                left -= r
            }
        }
    }
}
