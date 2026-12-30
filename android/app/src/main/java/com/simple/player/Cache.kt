package com.simple.player

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File

/** one song as stored in the library cache */
data class Row(val id: Long, val title: String, val artist: String, val album: String, val path: String, val duration: Long, val added: Long)

private const val MAGIC = 0x504C4331

/** [stamp] describes what the rows were made from: settings and the state of Android's media index */
fun writeCache(file: File, stamp: String, rows: List<Row>) {
    val temp = File(file.path + ".tmp")
    DataOutputStream(temp.outputStream().buffered()).use { out ->
        out.writeInt(MAGIC)
        out.writeUTF(stamp)
        out.writeInt(rows.size)
        rows.forEach {
            out.writeLong(it.id)
            listOf(it.title, it.artist, it.album, it.path).forEach { s -> out.writeUTF(s.take(8000)) }
            out.writeLong(it.duration)
            out.writeLong(it.added)
        }
    }
    check(temp.renameTo(file) || (file.delete() && temp.renameTo(file))) { "Could not save the library cache" }
}

/** null when there is no usable cache */
fun readCache(file: File): Pair<String, List<Row>>? = runCatching {
    DataInputStream(file.inputStream().buffered()).use { input ->
        check(input.readInt() == MAGIC)
        val stamp = input.readUTF()
        val count = input.readInt()
        check(count in 0..1_000_000)
        stamp to List(count) {
            Row(input.readLong(), input.readUTF(), input.readUTF(), input.readUTF(), input.readUTF(), input.readLong(), input.readLong())
        }
    }
}.getOrNull()
