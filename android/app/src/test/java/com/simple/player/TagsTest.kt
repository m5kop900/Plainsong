package com.simple.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

class TagsTest {
    private val samples = listOf("v23.mp3", "v24.mp3", "bare.mp3", "plain.flac", "tail.m4a", "front.m4a", "bare.m4a")
    private val jpeg = Picture("image/jpeg", byteArrayOf(-1, -40, -1, -32) + ByteArray(5000) { it.toByte() })
    private val png = Picture("image/png", byteArrayOf(-119, 80, 78, 71) + ByteArray(90000) { (it * 7).toByte() })
    private val all = TagEdit(title = "آهنگ تازه", artist = "Sigur Rós", album = "( )", albumArtist = "Band", year = "2002",
        genre = "Post-Rock", track = "3/8", lyrics = "line one\nخط دو", picture = jpeg)

    private fun sample(name: String): File {
        val out = File.createTempFile("src", name.substringAfter('.'))
        out.deleteOnExit()
        out.writeBytes(javaClass.getResourceAsStream("/$name")!!.readBytes())
        return out
    }

    private fun edit(source: File, change: TagEdit): File {
        val out = File.createTempFile("out", "." + source.extension)
        out.deleteOnExit()
        rewriteTags(source, out, change)
        return out
    }

    @Test fun everyFieldRoundTripsAndAudioIsUntouched() = samples.forEach { name ->
        val source = sample(name)
        val before = source.readBytes()
        val out = edit(source, all)
        val t = readTags(out)
        assertEquals(name, all.title, t.title)
        assertEquals(name, all.artist, t.artist)
        assertEquals(name, all.album, t.album)
        assertEquals(name, all.albumArtist, t.albumArtist)
        assertEquals(name, "2002", t.year)
        assertEquals(name, "Post-Rock", t.genre)
        assertEquals(name, "3/8", t.track)
        assertEquals(name, all.lyrics, t.lyrics)
        assertArrayEquals(name, jpeg.data, t.picture!!.data)
        assertArrayEquals(name, audioDigest(source), audioDigest(out))
        assertArrayEquals("$name source changed", before, source.readBytes())
    }

    @Test fun untouchedFieldsSurvive() = samples.filterNot { it.startsWith("bare") }.forEach { name ->
        val t = readTags(edit(sample(name), TagEdit(title = "New")))
        assertEquals(name, "New", t.title)
        assertEquals(name, "Someone", t.artist)
        assertEquals(name, "First", t.album)
    }

    @Test fun editingTwiceRemovesAndReplaces() = samples.forEach { name ->
        val once = edit(sample(name), all)
        val twice = edit(once, TagEdit(artist = "", lyrics = "", track = "", picture = png))
        val t = readTags(twice)
        assertEquals(name, "", t.artist)
        assertEquals(name, "", t.lyrics)
        assertEquals(name, "", t.track)
        assertEquals(name, all.title, t.title)
        assertArrayEquals(name, png.data, t.picture!!.data)
        val bare = readTags(edit(twice, TagEdit(removePicture = true)))
        assertNull(name, bare.picture)
        assertArrayEquals(name, audioDigest(once), audioDigest(twice))
    }

    @Test fun damagedFilesAreRefusedAndNothingIsLeftBehind() {
        listOf("v23.mp3", "plain.flac", "front.m4a").forEach { name ->
            val source = sample(name)
            source.writeBytes(source.readBytes().copyOf(60))
            val out = File.createTempFile("out", ".bin")
            assertThrows(Exception::class.java) { rewriteTags(source, out, all) }
            assertFalse(out.exists())
        }
        val other = File.createTempFile("wav", ".wav").apply { writeBytes(ByteArray(100) { 1 }); deleteOnExit() }
        assertThrows(TagException::class.java) { writeTags(other, File.createTempFile("dst", ".wav"), all) }
        assertThrows(TagException::class.java) { writeTags(sample("tail.m4a"), File.createTempFile("dst", ".m4a"), TagEdit(track = "A1")) }
    }

    @Test fun oldId3v22IsConverted() {
        fun frame(id: String, text: String) = id.toByteArray() + byteArrayOf(0, 0, (text.length + 1).toByte(), 0) + text.toByteArray()
        val frames = frame("TT2", "Ancient") + frame("TP1", "Someone")
        val audio = sample("bare.mp3").readBytes()
        val source = File.createTempFile("v22", ".mp3").apply { deleteOnExit() }
        source.writeBytes("ID3".toByteArray() + byteArrayOf(2, 0, 0, 0, 0, 0, frames.size.toByte()) + frames + audio)
        val t = readTags(edit(source, TagEdit(album = "Now")))
        assertEquals("Ancient", t.title)
        assertEquals("Someone", t.artist)
        assertEquals("Now", t.album)
        assertNotNull(t)
    }
}
