package com.simple.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.compose.runtime.mutableIntStateOf
import java.io.File
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** one song to save; [name] is the file name inside Music/Plainsong */
class Wanted(val url: String, val name: String)

/** saves any number of songs, a few at a time, with one notification for all of them */
class DownloadService : Service() {
    private val pool = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var lastStart = 0

    override fun onBind(intent: Intent?) = null

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        if (intent?.action == "cancel") { finish(); return START_NOT_STICKY }
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("download", tr("Download"), NotificationManager.IMPORTANCE_LOW))
        if (Build.VERSION.SDK_INT >= 29) startForeground(8, note(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else startForeground(8, note())
        if (wake == null) wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "plainsong:download").apply { acquire() }
        if (wifi == null) wifi = applicationContext.getSystemService(WifiManager::class.java).createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "plainsong:download").apply { acquire() }
        val jobs = pending.toList()
        pending.clear()
        total.intValue += jobs.size
        jobs.forEach { job ->
            pool.execute {
                val ok = runCatching { save(job) }.recoverCatching { save(job) }
                    .onFailure { Diag.log("download failed: ${it.javaClass.simpleName} ${it.message}") }.isSuccess
                main.post {
                    if (pool.isShutdown) return@post
                    if (ok) done.intValue++ else failed.intValue++
                    if (done.intValue + failed.intValue >= total.intValue) finish()
                    else getSystemService(NotificationManager::class.java).notify(8, note())
                }
            }
        }
        if (total.intValue == 0) finish()
        return START_NOT_STICKY
    }

    private fun note(): Notification {
        val cancel = PendingIntent.getService(this, 2, Intent(this, DownloadService::class.java).setAction("cancel"), PendingIntent.FLAG_IMMUTABLE)
        val at = done.intValue + failed.intValue
        return Notification.Builder(this, "download").setSmallIcon(android.R.drawable.stat_sys_download).setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .setContentTitle(tr("Downloading %s of %s", at, total.intValue)).setProgress(total.intValue, at, false)
            .addAction(Notification.Action.Builder(null, tr("Cancel"), cancel).build()).build()
    }

    /** streams one song to disk; a song that is already there is skipped */
    private fun save(job: Wanted) {
        val folder = Environment.DIRECTORY_MUSIC + "/Plainsong/"
        if (Build.VERSION.SDK_INT >= 29) {
            val audio = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val there = contentResolver.query(audio, arrayOf("_id"), "_display_name = ? AND relative_path = ?", arrayOf(job.name, folder), null)
                ?.use { it.count > 0 } == true
            if (there) return
            val ext = job.name.substringAfterLast('.').lowercase()
            val item = contentResolver.insert(audio, ContentValues().apply {
                put("_display_name", job.name)
                put("relative_path", folder)
                put("mime_type", MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "audio/$ext")
                put("is_pending", 1)
            }) ?: error("Could not create the file")
            try {
                contentResolver.openOutputStream(item)!!.use { fetch(job.url, it) }
                contentResolver.update(item, ContentValues().apply { put("is_pending", 0) }, null, null)
            } catch (e: Throwable) {
                contentResolver.delete(item, null, null)
                throw e
            }
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Plainsong").apply { mkdirs() }
            val file = File(dir, job.name)
            if (file.exists()) return
            val part = File(dir, job.name + ".part")
            try {
                part.outputStream().use { fetch(job.url, it) }
                check(part.renameTo(file))
                MediaScannerConnection.scanFile(this, arrayOf(file.path), null, null)
            } finally {
                part.delete()
            }
        }
    }

    private fun fetch(url: String, out: OutputStream) {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 20000
        try {
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            val got = c.inputStream.use { input ->
                val buffer = ByteArray(64 * 1024)
                var sum = 0L
                while (true) {
                    if (pool.isShutdown) error("cancelled")
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    sum += n
                }
                sum
            }
            check(c.contentLengthLong < 0 || got == c.contentLengthLong) { "cut off" }
        } finally {
            c.disconnect()
        }
    }

    private fun finish() {
        if (total.intValue > 0) Toast.makeText(this, tr("%s saved to Music/Plainsong, %s failed", done.intValue, failed.intValue), Toast.LENGTH_LONG).show()
        pool.shutdownNow()
        total.intValue = 0
        done.intValue = 0
        failed.intValue = 0
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(lastStart)
    }

    // Android 15 limits how long this kind of service may run
    override fun onTimeout(startId: Int, fgsType: Int) = finish()

    override fun onDestroy() {
        pool.shutdownNow()
        wake?.release()
        wifi?.release()
    }

    companion object {
        val pending = mutableListOf<Wanted>()
        val total = mutableIntStateOf(0)
        val done = mutableIntStateOf(0)
        val failed = mutableIntStateOf(0)
    }
}
