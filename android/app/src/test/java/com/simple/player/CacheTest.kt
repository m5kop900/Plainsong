package com.simple.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class CacheTest {
    @Test fun roundTripAndDamage() {
        val file = File.createTempFile("library", ".bin").apply { deleteOnExit() }
        val rows = List(3000) { Row(it.toLong(), "آهنگ $it", "A", "B", "primary:Music/$it.mp3", 1000L + it, 5) }
        writeCache(file, "s1", rows)
        assertEquals("s1" to rows, readCache(file))
        writeCache(file, "s2", emptyList())
        assertEquals("s2" to emptyList<Row>(), readCache(file))
        file.writeBytes(byteArrayOf(1, 2, 3))
        assertNull(readCache(file))
        assertNull(readCache(File("/nonexistent")))
    }
}
