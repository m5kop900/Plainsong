package com.simple.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Replaces a song with its edited copy without ever being without a good copy:
 * the original stays in app storage until the new file has been written and read back.
 * A ".job" note survives a crash, so recover() can put the original back.
 */
object TagSave {
    private fun dir(c: Context) = File(c.noBackupFilesDir, "tagsave").apply { mkdirs() }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private fun hashOf(c: Context, uri: Uri): String {
        val sha = MessageDigest.getInstance("SHA-256")
        c.contentResolver.openInputStream(uri)!!.use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                sha.update(buffer, 0, n)
            }
        }
        return hex(sha.digest())
    }

    private fun copyIn(c: Context, uri: Uri, to: File) {
        FileOutputStream(to).use { out ->
            c.contentResolver.openInputStream(uri)!!.use { it.copyTo(out) }
            out.fd.sync()
        }
    }

    private fun overwrite(c: Context, uri: Uri, from: File, beforeWriting: () -> Unit = {}) {
        // opening first: a missing permission fails here, before anything has changed
        c.contentResolver.openFileDescriptor(uri, "rw")!!.use { target ->
            beforeWriting()
            FileOutputStream(target.fileDescriptor).use { stream ->
                val out = stream.channel
                out.truncate(0)
                out.position(0)
                FileInputStream(from).use { input ->
                    var at = 0L
                    val size = input.channel.size()
                    while (at < size) at += input.channel.transferTo(at, size - at, out).also { check(it > 0) { "Could not write the file" } }
                }
                target.fileDescriptor.sync()
            }
        }
    }

    @Synchronized
    fun save(c: Context, id: Long, uri: Uri, edit: TagEdit) {
        val folder = dir(c)
        val job = File(folder, "$id.job")
        val original = File(folder, "$id.orig")
        val edited = File(folder, "$id.new")
        if (job.exists()) throw TagException("An earlier save of this song was interrupted; restart the app first")
        try {
            val size = c.contentResolver.openFileDescriptor(uri, "r")!!.use { it.statSize }
            if (folder.usableSpace < size * 2 + 20_000_000) throw TagException("Not enough free space to edit safely")
            copyIn(c, uri, original)
            rewriteTags(original, edited, edit)
            val before = hex(fileDigest(original))
            val after = hex(fileDigest(edited))
            try {
                overwrite(c, uri, edited) { job.writeText("$uri\n$before\n$after") }
                if (hashOf(c, uri) != after) throw TagException("The saved file did not read back correctly")
            } catch (e: Throwable) {
                if (job.exists()) {
                    val restored = runCatching { overwrite(c, uri, original); hashOf(c, uri) == before }.getOrDefault(false)
                    if (!restored) throw TagException("Saving failed. The original is kept and will be restored on the next start")
                }
                job.delete()
                throw e
            }
            job.delete()
        } finally {
            edited.delete()
            if (!job.exists()) original.delete()
        }
    }

    /** puts back originals left by an interrupted save; returns the songs still waiting for write access */
    @Synchronized
    fun recover(c: Context): List<Uri> {
        val folder = dir(c)
        val waiting = mutableListOf<Uri>()
        folder.listFiles().orEmpty().filter { it.name.endsWith(".job") }.forEach { job ->
            val original = File(folder, job.name.removeSuffix(".job") + ".orig")
            val lines = job.readLines()
            if (lines.size < 3 || !original.exists()) return@forEach
            val uri = Uri.parse(lines[0])
            // a song removed since then cannot be asked for; its original stays in app storage
            val gone = runCatching { c.contentResolver.query(uri, arrayOf("_id"), null, null, null)?.use { it.count == 0 } == true }.getOrDefault(false)
            if (gone) return@forEach
            val done = runCatching {
                val now = hashOf(c, uri)
                if (now != lines[1] && now != lines[2]) {
                    Diag.log("restoring a song after an interrupted save")
                    overwrite(c, uri, original)
                }
            }
            if (done.isSuccess) { job.delete(); original.delete() } else waiting += uri
        }
        // copies without a note were never written over anything
        folder.listFiles().orEmpty().filter { !it.name.endsWith(".job") && !File(folder, it.name.substringBeforeLast('.') + ".job").exists() }.forEach { it.delete() }
        return waiting
    }

    /** tells Android to read the new tags, and waits for it */
    @Suppress("DEPRECATION")
    fun rescan(c: Context, uris: List<Uri>) {
        val paths = uris.mapNotNull { uri ->
            c.contentResolver.query(uri, arrayOf("_data"), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        }
        if (paths.isEmpty()) return
        val left = CountDownLatch(paths.size)
        MediaScannerConnection.scanFile(c.applicationContext, paths.toTypedArray(), null) { _, _ -> left.countDown() }
        left.await(5L + paths.size / 4, TimeUnit.SECONDS)
    }

    /** a picked image as JPEG or PNG, shrunk if it is very large */
    fun cover(c: Context, uri: Uri): Picture {
        val raw = c.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        val side = maxOf(bounds.outWidth, bounds.outHeight)
        if (side <= 0) throw TagException("That is not a picture")
        if (side <= 1600 && raw.size <= 2_000_000 && (bounds.outMimeType == "image/jpeg" || bounds.outMimeType == "image/png"))
            return Picture(bounds.outMimeType, raw)
        var sample = 1
        while (side / (sample * 2) >= 1600) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw TagException("That picture could not be read")
        val scale = minOf(1f, 1600f / maxOf(bitmap.width, bitmap.height))
        val small = Bitmap.createScaledBitmap(bitmap, maxOf(1, (bitmap.width * scale).toInt()), maxOf(1, (bitmap.height * scale).toInt()), true)
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 90, out)
        return Picture("image/jpeg", out.toByteArray())
    }
}
