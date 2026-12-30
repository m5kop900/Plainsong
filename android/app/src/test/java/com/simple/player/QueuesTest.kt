package com.simple.player

import org.junit.Assert.assertEquals
import org.junit.Test

class QueuesTest {
    @Test fun switchingKeepsBoth() {
        val first = SavedQueue("Queue 1", listOf(1, 2, 3), 1, 500)
        val (all, next) = switchQueue(emptyList(), first, "Queue 2")
        assertEquals(SavedQueue("Queue 2"), next)
        val (back, again) = switchQueue(all, next.copy(ids = listOf(9)), "Queue 1")
        assertEquals(first, again)
        assertEquals(listOf("Queue 1", "Queue 2"), back.map { it.name })
        assertEquals(back, decodeQueues(encodeQueues(back)))
        assertEquals("Queue 3", freeQueueName(back.map { it.name }))
    }

    @Test fun missingSongs() {
        val q = SavedQueue("q", listOf(1, 2, 3, 4), 2, 900)
        assertEquals(SavedQueue("q", listOf(2, 3, 4), 1, 900), surviving(q) { it != 1L })
        assertEquals(SavedQueue("q", listOf(1, 2, 4), 2, 0), surviving(q) { it != 3L })
        assertEquals(SavedQueue("q"), surviving(q) { false })
    }
}
