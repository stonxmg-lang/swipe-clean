package com.stonx.swipeclean.room

import android.content.Context
import android.util.Log
import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoWSD
import fi.iki.elonen.NanoWSD.WebSocketFrame.CloseCode
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * The watch room's server (formerly server.js + relay.js on Termux), inside Farz:
 * serves the room pages, takes the movie upload, hands out its parts, and passes the
 * room's messages between browsers over one WebSocket each.
 */
class RoomServer(
    private val ctx: Context,
    port: Int,
    /** The one room this phone runs, its owner's secret, and how many people it takes. */
    val roomId: String,
    private val ownerKey: String,
    private val maxPeople: Int,
    /** The owner closed the cinema from inside the room. */
    private val onClosed: () -> Unit = {},
) : NanoWSD("0.0.0.0", port) {
    val movies = Movies(ctx, File(ctx.filesDir, "room-movies"))
    /** The movie picked in Farz before starting. */
    @Volatile var preset: Movies.Movie? = null
    /** The public link (Cloudflare), once it works. */
    @Volatile var publicUrl: String? = null
    private val sessions = ConcurrentHashMap<String, Pair<String, Peer>>() // cid -> (room, socket)

    // ---------- relay (a tiny stand-in for the PeerJS broker) ----------
    private val lock = Any()
    private val peers = HashMap<String, Peer>()                      // peer id -> socket
    private val conns = HashMap<String, Pair<Peer, Peer>>()          // connection id -> (a, b)
    private val all = ConcurrentHashMap.newKeySet<Peer>()
    private val heartbeat = Executors.newSingleThreadScheduledExecutor()
    private val rnd = SecureRandom()

    /** People in the room right now (each open page counts once). */
    val peopleCount: Int get() = synchronized(lock) { peers.values.mapNotNull { it.cid }.distinct().size }
    val capacity get() = maxPeople

    inner class Peer(handshake: IHTTPSession) : WebSocket(handshake) {
        @Volatile var alive = true
        var peerId: String? = null
        var cid: String? = null

        fun tx(m: JSONObject) { try { if (isOpen) send(m.toString()) } catch (_: IOException) {} }

        override fun onOpen() { all += this }
        override fun onClose(code: CloseCode?, reason: String?, initiatedByRemote: Boolean) { all -= this; synchronized(lock) { dropAll(this) } }
        override fun onPong(pong: WebSocketFrame?) { alive = true }
        override fun onException(exception: IOException?) {}

        override fun onMessage(frame: WebSocketFrame) {
            val raw = frame.textPayload ?: return
            if (raw.length > MAX_MSG) return
            val m = runCatching { JSONObject(raw) }.getOrNull() ?: return
            synchronized(lock) { handle(this, m) }
        }
    }

    private fun newId(): String = "p" + ByteArray(8).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) }

    private fun dropConn(c: String, from: Peer, notify: Boolean) {
        val x = conns.remove(c) ?: return
        val other = if (x.first === from) x.second else x.first
        if (notify) other.tx(JSONObject().put("t", "close").put("c", c))
    }

    private fun dropAll(ws: Peer) {
        conns.filterValues { it.first === ws || it.second === ws }.keys.toList().forEach { dropConn(it, ws, true) }
        ws.peerId?.let { if (peers[it] === ws) peers.remove(it) }
        ws.peerId = null
    }

    private fun handle(ws: Peer, m: JSONObject) {
        when (m.optString("t")) {
            "reg" -> {
                if (ws.peerId != null) return
                var id = m.optString("id").takeIf { Regex("""^[\w.-]{1,80}$""").matches(it) }
                ws.cid = m.optString("cid").takeIf { m.has("cid") && it.isNotEmpty() }
                if (id != null && peers.containsKey(id)) {
                    val old = peers.getValue(id)
                    // the same browser coming back (its old socket may be a ghost after a network change) takes its
                    // name straight back; anyone else waits until the old socket stops answering pings
                    if (old.isOpen && old.alive && !(ws.cid != null && old.cid == ws.cid)) {
                        ws.tx(JSONObject().put("t", "err").put("type", "unavailable-id").put("message", "ID \"$id\" is taken"))
                        return
                    }
                    runCatching { old.close(CloseCode.GoingAway, "", false) }
                    dropAll(old)
                }
                if (id == null) { do id = newId() while (peers.containsKey(id)) }
                ws.peerId = id
                peers[id!!] = ws
                ws.cid?.let { sessions[it] = m.optString("room") to ws }
                ws.tx(JSONObject().put("t", "open").put("id", id))
            }
            "conn" -> {
                if (ws.peerId == null) return
                val to = peers[m.optString("to")]
                val c = m.optString("c")
                if (c.isEmpty() || conns.containsKey(c)) return
                if (to == null || to === ws) {
                    ws.tx(JSONObject().put("t", "cerr").put("c", c).put("type", "peer-unavailable").put("message", "Could not connect to peer " + m.optString("to")))
                    return
                }
                conns[c] = ws to to
                to.tx(JSONObject().put("t", "conn").put("c", c).put("from", ws.peerId).put("label", m.optString("label")))
                ws.tx(JSONObject().put("t", "copen").put("c", c))
            }
            "msg" -> {
                if (ws.peerId == null) return
                val c = m.optString("c")
                val x = conns[c] ?: return
                val other = when { x.first === ws -> x.second; x.second === ws -> x.first; else -> return }
                other.tx(JSONObject().put("t", "msg").put("c", c).put("d", m.opt("d")))
            }
            "close" -> if (ws.peerId != null) dropConn(m.optString("c"), ws, true)
        }
    }

    /** Tells every open page the cinema is closed (they show it and stop). */
    fun sayClosed() {
        val bye = JSONObject().put("t", "closed")
        all.toList().forEach { it.tx(bye) }
    }

    override fun openWebSocket(handshake: IHTTPSession): WebSocket = Peer(handshake)

    override fun start(timeout: Int, daemon: Boolean) {
        movies.wipeAll() // leftovers of an earlier run are never reused
        super.start(timeout, daemon)
        // phones that vanish without saying goodbye: ping everyone, drop whoever never answers
        heartbeat.scheduleWithFixedDelay({
            for (ws in all.toList()) {
                if (!ws.alive) { runCatching { ws.close(CloseCode.GoingAway, "", false) }; continue }
                ws.alive = false
                runCatching { ws.ping(ByteArray(0)) }
            }
        }, 15, 15, TimeUnit.SECONDS)
    }

    override fun stop() {
        heartbeat.shutdownNow()
        runCatching { super.stop() }
        movies.wipeAll()
    }

    // ---------- HTTP ----------
    override fun serveHttp(session: IHTTPSession): Response = try {
        if (session.uri.startsWith("/api/")) api(session) else serveStatic(session)
    } catch (e: HttpError) {
        json(e.code, JSONObject().put("error", e.message).apply { e.received?.let { put("received", it) } })
    } catch (e: Exception) {
        Log.w("FarzRoom", "request failed ${session.uri}", e)
        json(500, JSONObject().put("error", "server error"))
    }

    private fun status(code: Int): Response.IStatus =
        Response.Status.lookup(code) ?: object : Response.IStatus {
            override fun getDescription() = "$code Error"
            override fun getRequestStatus() = code
        }

    private fun json(code: Int, obj: JSONObject): Response =
        newFixedLengthResponse(status(code), "application/json", obj.toString()).apply { addHeader("Cache-Control", "no-store") }

    private fun serveStatic(s: IHTTPSession): Response {
        var p = s.uri
        // No front page: whoever opens the bare link goes straight to the room.
        if (p == "/" || p.isEmpty() || p == "/index.html") {
            return newFixedLengthResponse(Response.Status.TEMPORARY_REDIRECT, "text/plain", "").apply { addHeader("Location", "/r/$roomId") }
        }
        // The owner enters from Farz: their name and ownership are set, then straight in (no name gate).
        Regex("""^/owner/([\w-]+)$""").find(p)?.let { m ->
            if (m.groupValues[1] != roomId || s.parameters["k"]?.firstOrNull() != ownerKey) return json(403, JSONObject().put("error", "forbidden"))
            val name = JSONObject.quote(s.parameters["n"]?.firstOrNull().orEmpty().take(24))
            val id = JSONObject.quote(roomId)
            val html = "<!doctype html><meta charset=utf-8><script>try{localStorage.setItem('wr_name',$name);" +
                "localStorage.setItem('wr2_own_'+$id,'1');localStorage.setItem('farz_k_'+$id,${JSONObject.quote(ownerKey)});sessionStorage.setItem('wr_autojoin','1')}catch(e){}" +
                "location.replace('/r/'+$id)</script>"
            return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html).apply { addHeader("Cache-Control", "no-store") }
        }
        if (Regex("""^/r/[\w-]+/?$""").matches(p) || p == "/room") p = "/room.html"
        if (".." in p) return json(403, JSONObject().put("error", "forbidden"))
        val bytes = asset(p) ?: asset("$p.html")?.also { p = "$p.html" } ?: return json(404, JSONObject().put("error", "not found"))
        val ext = p.substringAfterLast('.', "").lowercase()
        val proto = s.headers["x-forwarded-proto"]?.takeIf { it == "https" || it == "http" } ?: "https"
        val host = s.headers["host"]
        val base = publicUrl ?: host?.takeIf { !it.startsWith("localhost") && !it.startsWith("127.0.0.1") }?.let { "$proto://$it" }
        val ogImage = if (base != null) "$base/og.jpg" else "/og.jpg"
        val body = when (p) {
            // how many people the room takes depends on this phone
            "/room.html" -> String(bytes)
                .replace("const MAX = 5;", "const MAX = $maxPeople;")
                .replace("const HAS_PRESET = false;", "const HAS_PRESET = ${preset != null};")
                .replace("__OG_IMAGE__", ogImage)
                .replace("__MAX__", maxPeople.toString())
                .toByteArray()
            "/i18n.js" -> Regex("""(roomFull5|fullP|sendLink|f1b|gateCap): '([^']*)'""").replace(String(bytes)) {
                "${it.groupValues[1]}: '${it.groupValues[2].replace(Regex("[5۵]"), maxPeople.toString())}'"
            }.toByteArray()
            else -> bytes
        }
        return newFixedLengthResponse(Response.Status.OK, MIME[ext] ?: "application/octet-stream", ByteArrayInputStream(body), body.size.toLong()).apply {
            addHeader("Cache-Control", if (p.startsWith("/vendor/")) "public, max-age=31536000, immutable" else "no-cache")
            addHeader("X-Content-Type-Options", "nosniff")
        }
    }

    private fun asset(path: String): ByteArray? =
        runCatching { ctx.assets.open("room" + path).use { it.readBytes() } }.getOrNull()

    private fun api(s: IHTTPSession): Response {
        val parts = s.uri.split('/').filter { it.isNotEmpty() } // ["api", ...]
        val cid = s.headers["x-cid"].orEmpty()
        val q = { k: String -> s.parameters[k]?.firstOrNull() }
        val method = s.method
        val len = s.headers["content-length"]?.toLongOrNull() ?: 0L

        if (s.uri == "/api/health") return json(200, JSONObject().put("ok", true))
        // POST /api/close?k=<owner key>: everyone out, then the whole cinema stops
        if (s.uri == "/api/close") {
            Movies.drain(s.inputStream, len)
            if (q("k") != ownerKey) return json(403, JSONObject().put("error", "forbidden"))
            sayClosed()
            Thread { Thread.sleep(1500); onClosed() }.start()
            return json(200, JSONObject().put("ok", true))
        }
        if (s.uri == "/api/public") { Movies.drain(s.inputStream, len); return json(200, JSONObject().put("url", publicUrl ?: JSONObject.NULL)) }

        // GET /api/room/<id>/movie: the movie picked in Farz, which the owner's page puts on screen
        if (parts.getOrNull(1) == "room" && parts.getOrNull(3) == "movie") {
            Movies.drain(s.inputStream, len)
            val m = preset?.takeIf { parts[2] == roomId } ?: return json(404, JSONObject().put("error", "no movie"))
            return json(200, movies.status(m).put("mid", m.mid))
        }

        // POST /api/upload/start?room=&name=&size=  -> { mid, chunk }
        if (method == Method.POST && parts.getOrNull(1) == "upload" && parts.getOrNull(2) == "start") {
            Movies.drain(s.inputStream, len)
            val room = q("room").orEmpty()
            val sess = sessions[cid]
            if (room.isEmpty() || sess == null || sess.first != room || !sess.second.isOpen) {
                return json(403, JSONObject().put("error", "join the room first"))
            }
            val m = movies.start(room, cid, q("name"), q("size")?.toLongOrNull() ?: 0L)
            return json(200, JSONObject().put("mid", m.mid).put("chunk", CHUNK))
        }
        // PUT /api/upload/<mid>?offset=N (body = the bytes)    POST /api/upload/<mid>/done
        if (parts.getOrNull(1) == "upload" && parts.size > 2) {
            val m = movies.get(parts[2])
            if (m == null || m.cid != cid) { Movies.drain(s.inputStream, len); return json(404, JSONObject().put("error", "unknown upload")) }
            if (method == Method.PUT) {
                val received = movies.writeChunk(m, q("offset")?.toLongOrNull() ?: 0L, len, s.inputStream)
                return json(200, JSONObject().put("received", received))
            }
            Movies.drain(s.inputStream, len)
            if (method == Method.POST && parts.getOrNull(3) == "done") { movies.finish(m); return json(200, JSONObject().put("ok", true)) }
            if (method == Method.GET) return json(200, JSONObject().put("received", m.received))
        }
        // GET /api/movie/<mid>/status   GET /api/movie/<mid>/part/<i>   DELETE /api/movie/<mid>
        if (parts.getOrNull(1) == "movie" && parts.size > 2) {
            Movies.drain(s.inputStream, len)
            val m = movies.get(parts[2])
            if (method == Method.DELETE) {
                val sess = sessions[cid]
                if (m != null && sess != null && sess.first == m.room) movies.wipe(m.mid)
                return json(200, JSONObject().put("ok", true))
            }
            if (m == null) return json(404, JSONObject().put("error", "unknown movie"))
            if (parts.getOrNull(3) == "status") return json(200, movies.status(m))
            if (parts.getOrNull(3) == "part") {
                val buf = runCatching { movies.part(m.mid, parts.getOrNull(4)?.toIntOrNull() ?: -1) }
                    .onFailure { Log.w("FarzRoom", "part failed", it) }.getOrNull()
                    ?: return json(404, JSONObject().put("error", "no such part"))
                return newFixedLengthResponse(Response.Status.OK, "video/mp4", ByteArrayInputStream(buf), buf.size.toLong()).apply {
                    addHeader("Cache-Control", "private, max-age=3600")
                    addHeader("Accept-Ranges", "none")
                }
            }
        }
        Movies.drain(s.inputStream, len)
        return json(404, JSONObject().put("error", "not found"))
    }

    // Text and JSON go out gzipped (NanoHTTPD does it); never the movie parts.
    override fun useGzipWhenAccepted(r: Response): Boolean = r.mimeType?.let {
        it.startsWith("text/") || it.contains("json") || it.contains("javascript")
    } ?: false

    companion object {
        private const val MAX_MSG = 512 * 1024
        private const val CHUNK = 24 * 1024 * 1024 // tunnels refuse requests over 100MB
        private val MIME = mapOf(
            "html" to "text/html; charset=utf-8", "js" to "text/javascript; charset=utf-8", "mjs" to "text/javascript; charset=utf-8",
            "json" to "application/json", "css" to "text/css", "png" to "image/png", "jpg" to "image/jpeg", "webp" to "image/webp",
            "svg" to "image/svg+xml", "ico" to "image/x-icon", "txt" to "text/plain; charset=utf-8", "webmanifest" to "application/manifest+json",
        )
    }
}
