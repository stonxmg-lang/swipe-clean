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

    val localUrl get() = "http://localhost:$port"

    fun start(ctx: Context) {
        ContextCompat.startForegroundService(ctx, Intent(ctx, RoomService::class.java))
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
        if (server == null) startRoom()
        return START_NOT_STICKY
    }

    private fun startRoom() {
        val srv = (3000..3020).firstNotNullOfOrNull { p ->
            runCatching { RoomServer(applicationContext, p).also { it.start(0, false) } }.getOrNull()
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
            Room.running = true
            update()
        }
        startTunnel()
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
                        main.post { Room.link = LinkState.Ready(it.value); update() }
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

    private fun shutdown() {
        val t = tunnel
        tunnel = null
        t?.destroy()
        val s = server
        server = null
        thread { s?.stop() } // also deletes the movie
        wake?.takeIf { it.isHeld }?.release()
        wifi?.takeIf { it.isHeld }?.release()
        main.post {
            Room.running = false
            Room.link = LinkState.Off
            Room.port = 0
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
            .createNotificationChannel(NotificationChannel(CHANNEL, "غرفة المشاهدة", NotificationManager.IMPORTANCE_LOW))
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
            is LinkState.Ready -> l.url.removePrefix("https://")
            is LinkState.Failed -> l.message
            else -> "جاري تجهيز الرابط…"
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("غرفة المشاهدة شغالة")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "إيقاف الغرفة", stop)
            .build()
    }

    companion object {
        const val ACTION_STOP = "com.stonx.swipeclean.ROOM_STOP"
        const val ACTION_RELINK = "com.stonx.swipeclean.ROOM_RELINK"
        private const val CHANNEL = "room"
        private const val NOTE_ID = 8101
    }
}
