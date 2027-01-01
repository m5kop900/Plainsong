package com.simple.player

import org.junit.Assert.assertEquals
import org.junit.Test

class QueuesTest {
    @Test fun switchingKeepsBoth() {
        val first = SavedQueue("Queue 1", listOf("1", "2", "3"), 1, 500)
        val (all, next) = switchQueue(emptyList(), first, "Queue 2")
        assertEquals(SavedQueue("Queue 2"), next)
        val (back, again) = switchQueue(all, next.copy(ids = listOf("9")), "Queue 1")
        assertEquals(first, again)
        assertEquals(listOf("Queue 1", "Queue 2"), back.map { it.name })
        assertEquals(back, decodeQueues(encodeQueues(back)))
        assertEquals("Queue 3", freeQueueName(back.map { it.name }))
    }

    @Test fun hostSongsAndOldQueues() {
        val song = "http://192.168.1.5:47800/api/track/0?key=a%2Cb"
        val q = listOf(SavedQueue("q", listOf("7", song), 1, 10, mapOf(song to ("Title" to "Artist"))))
        assertEquals(q, decodeQueues(encodeQueues(q)))
        assertEquals(listOf("7", "8"), decodeQueues("""[{"name":"q","ids":[7,8],"index":0,"position":0}]""")[0].ids)
    }

    @Test fun missingSongs() {
        val q = SavedQueue("q", listOf("1", "2", "3", "4"), 2, 900)
        assertEquals(SavedQueue("q", listOf("2", "3", "4"), 1, 900), surviving(q) { it != "1" })
        assertEquals(SavedQueue("q", listOf("1", "2", "4"), 2, 0), surviving(q) { it != "3" })
        assertEquals(SavedQueue("q"), surviving(q) { false })
    }
}
