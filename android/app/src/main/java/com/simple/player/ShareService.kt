package com.simple.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.util.Size
import androidx.compose.ui.graphics.asAndroidBitmap
import java.io.ByteArrayOutputStream
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.widget.Toast
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface

const val SHARE_PORT = 47800

/** keeps the server alive while the screen is off */
class ShareService : Service() {
    private var server: ShareServer? = null
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?) = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val job = pending
        if (intent?.action == "stop" || job == null) { stopSelf(); return START_NOT_STICKY }
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("share", tr("Sharing"), NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 1, Intent(this, ShareService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, "share").setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setContentTitle(tr("Sharing %s tracks", job.tracks.size)).addAction(Notification.Action.Builder(null, tr("Stop"), stop).build()).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(7, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE) else startForeground(7, note)
        server?.stop()
        val list = JSONArray()
        val byId = job.tracks.associateBy { it.id.toString() }
        job.tracks.forEach { t ->
            list.put(JSONObject().put("id", t.id.toString()).put("title", t.title).put("artist", t.artist).put("album", t.album)
                .put("folder", t.path.substringAfter(':').substringBeforeLast('/', ""))
                .put("ext", t.path.substringAfterLast('.', "mp3").lowercase()).put("duration", t.duration / 1000.0))
        }
        val playlists = JSONArray()
        job.playlists.forEach { (name, ids) -> playlists.put(JSONObject().put("name", name).put("ids", JSONArray(ids.map { it.toString() }.filter { it in byId }))) }
        val info = JSONObject().put("app", "plainsong").put("v", 1).put("name", Build.MODEL).put("auth", job.password.isNotEmpty())
        val share = ShareServer(info.toString(), JSONObject().put("tracks", list).put("playlists", playlists).toString(), job.password, { kind, id -> byId[id]?.let { extra(kind, it) } }) { id ->
            byId[id]?.let { t ->
                runCatching {
                    val size = contentResolver.openFileDescriptor(t.uri, "r")!!.use { it.statSize }
                    Shared(size, contentResolver.getType(t.uri) ?: "audio/mpeg") { contentResolver.openInputStream(t.uri)!! }
                }.getOrNull()
            }
        }
        runCatching { share.start(SHARE_PORT) }.onSuccess {
            server = share
            running.value = true
            if (wake == null) wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "plainsong:share").apply { acquire() }
            if (wifi == null) wifi = applicationContext.getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "plainsong:share").apply { acquire() }
        }.onFailure {
            Toast.makeText(this, tr("Could not share on port %s: %s", SHARE_PORT, it.message), Toast.LENGTH_LONG).show()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    /** a song's picture or lyrics for a connected device; null answers "not found" */
    private fun extra(kind: String, t: Track): Shared? = runCatching {
        val (bytes, mime) = when (kind) {
            "cover" -> {
                val picture = if (Build.VERSION.SDK_INT >= 29 && t.id !in TagJob.edited) contentResolver.loadThumbnail(t.uri, Size(768, 768), null)
                    else embeddedCover(this, t.uri, 768)!!.asAndroidBitmap()
                val out = ByteArrayOutputStream()
                picture.compress(Bitmap.CompressFormat.JPEG, 85, out)
                out.toByteArray() to "image/jpeg"
            }
            "lyrics" -> {
                // the same order as on this phone: the .lrc file, then the tag
                val text = LrcFiles.read(this, t.path) ?: tagsOf(this, t).lyrics
                if (text.isBlank()) return null
                text.toByteArray() to "text/plain; charset=utf-8"
            }
            else -> return null
        }
        Shared(bytes.size.toLong(), mime) { bytes.inputStream() }
    }.getOrNull()

    override fun onDestroy() {
        server?.stop()
        wake?.release()
        wifi?.release()
        running.value = false
    }

    class Job(val tracks: List<Track>, val playlists: Map<String, List<Long>>, val password: String)

    companion object {
        var pending: Job? = null
        val running = mutableStateOf(false)

        fun addresses(): List<String> = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>().map { "${it.hostAddress}:$SHARE_PORT" }
        }.getOrDefault(emptyList())
    }
}
