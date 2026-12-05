package com.stonx.swipeclean.room

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.stonx.swipeclean.MainActivity
import com.stonx.swipeclean.Native
import kotlin.concurrent.thread

sealed interface LinkState {
    data object Off : LinkState
    data object Starting : LinkState
    data class Ready(val url: String) : LinkState
    data class Failed(val message: String) : LinkState
}

/** What the room screen shows. Written on the main thread. */
object Room {
    var running by mutableStateOf(false)
        internal set
    var port by mutableStateOf(0)
        internal set
    var link by mutableStateOf<LinkState>(LinkState.Off)
        internal set
    var roomId by mutableStateOf("")
        internal set
    internal var ownerKey = ""
    /** The movie being prepared: null before start, then 0..1, or an error. */
    var moviePct by mutableStateOf<Double?>(null)
        internal set
    var movieError by mutableStateOf<String?>(null)
        internal set
    var movieName by mutableStateOf("")
        internal set
    /** Who is in the cinema now, and how many it holds. */
    var people by mutableStateOf(0)
        internal set
    var maxPeople by mutableStateOf(0)
        internal set

    val movieReady get() = moviePct == 1.0
    /** The link friends open. */
    val shareUrl get() = (link as? LinkState.Ready)?.let { "${it.url}/r/$roomId" }
    /** The link the owner opens inside Farz (sets their name and makes them the owner). */
    fun ownerUrl(name: String) = if (running && port > 0) "http://localhost:$port/owner/$roomId?k=$ownerKey&n=" + Uri.encode(name) else null

    fun start(ctx: Context, moviePath: String) {
        ContextCompat.startForegroundService(
            ctx, Intent(ctx, RoomService::class.java).putExtra(RoomService.EXTRA_MOVIE, moviePath),
        )
    }

    /** How many people this phone can serve at once (each one streams the movie from it). */
    fun capacity(ctx: Context): Int {
        val mem = android.app.ActivityManager.MemoryInfo()
        (ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(mem)
        val gb = mem.totalMem / (1024.0 * 1024 * 1024)
        val cores = Runtime.getRuntime().availableProcessors()
        return when {
            gb >= 7.5 && cores >= 8 -> 8
            gb >= 5.5 -> 6
            gb >= 3.5 -> 4
            else -> 3
        }
    }

    fun stop(ctx: Context) {
        ctx.startService(Intent(ctx, RoomService::class.java).setAction(RoomService.ACTION_STOP))
    }

    /** Ask for a new public link (the old one stops working). */
    fun newLink(ctx: Context) {
        ctx.startService(Intent(ctx, RoomService::class.java).setAction(RoomService.ACTION_RELINK))
    }
}

/**
 * Keeps the room alive while the phone is the server: the web server, the public link
 * (a Cloudflare quick tunnel) and locks so the screen can turn off without dropping viewers.
 */
class RoomService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var server: RoomServer? = null
    private var tunnel: Process? = null
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        ServiceCompat.startForeground(this, NOTE_ID, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        when (intent?.action) {
            ACTION_STOP -> { shutdown(); return START_NOT_STICKY }
            ACTION_RELINK -> { if (server != null) startTunnel(); return START_NOT_STICKY }
        }
        if (server == null) startRoom(intent?.getStringExtra(EXTRA_MOVIE))
        return START_NOT_STICKY
    }

    private fun startRoom(moviePath: String?) {
        val rnd = java.security.SecureRandom()
        val alphabet = "abcdefghjkmnpqrstuvwxyz23456789"
        val id = (1..6).map { alphabet[rnd.nextInt(alphabet.length)] }.joinToString("")
        val key = (1..24).map { alphabet[rnd.nextInt(alphabet.length)] }.joinToString("")
        val cap = Room.capacity(this)
        val srv = (3000..3020).firstNotNullOfOrNull { p ->
            runCatching { RoomServer(applicationContext, p, id, key, cap, onClosed = { main.post { if (server != null) shutdown() } }).also { it.start(0, false) } }.getOrNull()
        }
        if (srv == null) {
            main.post { Room.link = LinkState.Failed("ما قدرت أشغّل السيرفر") }
            shutdown()
            return
        }
        server = srv
        wake = (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "farz:room").apply { acquire(12 * 3600_000L) }
        @Suppress("DEPRECATION")
        wifi = (applicationContext.getSystemService(WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "farz:room").apply { acquire() }
        main.post {
            Room.port = srv.listeningPort
            Room.roomId = id
            Room.ownerKey = key
            Room.maxPeople = cap
            Room.people = 0
            Room.running = true
            Room.moviePct = null
            Room.movieError = null
            update()
        }
        moviePath?.let { path -> startMovie(srv, java.io.File(path)) }
        thread(name = "room-count") {
            while (server === srv) {
                val n = srv.peopleCount
                main.post { if (Room.people != n) Room.people = n }
                Thread.sleep(2000)
            }
        }
        startTunnel()
    }

    /** Prepares the picked movie and reports its progress to the screen. */
    private fun startMovie(srv: RoomServer, file: java.io.File) {
        thread(name = "room-movie") {
            val m = runCatching { srv.movies.startLocal(srv.roomId, file) }.getOrElse { e ->
                main.post { Room.movieError = e.message ?: "تعذر فتح الفيلم" }
                return@thread
            }
            srv.preset = m
            main.post { Room.movieName = m.name; Room.moviePct = 0.0 }
            while (server === srv) {
                val pct = if (m.status == "ready") 1.0 else if (m.stage == "convert") m.pct.coerceAtMost(0.99) else 0.0
                val err = m.error
                main.post { Room.moviePct = pct; Room.movieError = err }
                if (m.status == "ready" || m.status == "error") break
                Thread.sleep(500)
            }
        }
    }

    private fun startTunnel() {
        tunnel?.destroy()
        tunnel = null
        val port = server?.listeningPort ?: return
        main.post { Room.link = LinkState.Starting; update() }
        thread(name = "room-tunnel") {
            try {
                val p = Native.process(
                    applicationContext, "cloudflared",
                    listOf("tunnel", "--no-autoupdate", "--url", "http://localhost:$port"),
                ).redirectErrorStream(true).start()
                tunnel = p
                val re = Regex("""https://[a-z0-9-]+\.trycloudflare\.com""")
                var found = false
                var tail = ""
                p.inputStream.bufferedReader().forEachLine { line ->
                    tail = (tail + "\n" + line).takeLast(600)
                    if (!found) re.find(line)?.let {
                        found = true
                        val url = it.value
                        // cloudflared prints the address before it exists in DNS; a phone that looks it up too
                        // early remembers "no such site" for a while. So wait until it really resolves.
                        thread(name = "room-dns") {
                            waitForDns(url.removePrefix("https://"))
                            if (tunnel === p) {
                                server?.publicUrl = url
                                main.post { Room.link = LinkState.Ready(url); update() }
                            }
                        }
                    }
                }
                val code = p.waitFor()
                if (tunnel === p) {
                    Log.w("FarzRoom", "tunnel exited $code: $tail")
                    main.post { Room.link = LinkState.Failed("الرابط وقف، اضغط \"رابط جديد\""); update() }
                }
            } catch (e: Exception) {
                Log.w("FarzRoom", "tunnel failed", e)
                main.post { Room.link = LinkState.Failed(e.message ?: "تعذر إنشاء الرابط"); update() }
            }
        }
    }

    /** Asks Cloudflare's DNS directly (not the phone's resolver, so nothing wrong gets cached). */
    private fun waitForDns(host: String) {
        val end = System.currentTimeMillis() + 90_000
        Thread.sleep(3000)
        while (System.currentTimeMillis() < end) {
            val ok = runCatching {
                val c = java.net.URL("https://1.1.1.1/dns-query?name=$host&type=A").openConnection() as java.net.HttpURLConnection
                c.setRequestProperty("Accept", "application/dns-json")
                c.connectTimeout = 5000; c.readTimeout = 5000
                val body = c.inputStream.bufferedReader().use { it.readText() }
                org.json.JSONObject(body).optJSONArray("Answer")?.length() ?: 0
            }.getOrDefault(0) > 0
            if (ok) { Thread.sleep(2000); return }
            Thread.sleep(2000)
        }
    }

    private fun shutdown() {
        val t = tunnel
        tunnel = null // set first, so the tunnel thread doesn't report this as a failure
        val s = server
        server = null
        thread {
            // the same goodbye as closing from inside: everyone sees "the cinema is closed".
            // The link has to stay up for that message to reach friends, so it goes down after.
            s?.let { runCatching { it.sayClosed() }; Thread.sleep(800) }
            t?.destroy()
            s?.stop() // also deletes the movie
        }
        wake?.takeIf { it.isHeld }?.release()
        wifi?.takeIf { it.isHeld }?.release()
        main.post {
            Room.running = false
            Room.link = LinkState.Off
            Room.port = 0
            Room.moviePct = null
            Room.movieError = null
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (server != null) shutdown()
        super.onDestroy()
    }

    private fun update() {
        if (server == null) return
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTE_ID, note()) }
    }

    private fun ensureChannel() {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "السينما", NotificationManager.IMPORTANCE_LOW))
    }

    private fun note(): Notification {
        val open = PendingIntent.getActivity(
            this, 3,
            Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_ROOM).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 4, Intent(this, RoomService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val text = when (val l = Room.link) {
            is LinkState.Ready -> (Room.shareUrl ?: l.url).removePrefix("https://")
            is LinkState.Failed -> l.message
            else -> "جاري تجهيز الرابط…"
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("السينما شغالة")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إيقاف السينما", stop)
            .build()
    }

    companion object {
        const val ACTION_STOP = "com.stonx.swipeclean.ROOM_STOP"
        const val EXTRA_MOVIE = "movie"
        const val ACTION_RELINK = "com.stonx.swipeclean.ROOM_RELINK"
        private const val CHANNEL = "room"
        private const val NOTE_ID = 8101
    }
}
