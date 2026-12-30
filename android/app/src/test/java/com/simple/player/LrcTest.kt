package com.simple.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcTest {
    @Test fun parsesStampsTagsAndRepeats() {
        val lrc = parseLrc("\uFEFF[ar:Someone]\r\n[00:05.50]b\r\n[00:01.00][01:02.345]chorus\r\n\r\n[00:09.00]\r\n")
        assertEquals(listOf("[ar:Someone]"), lrc.head)
        assertEquals(listOf(LrcLine(1000, "chorus"), LrcLine(5500, "b"), LrcLine(9000, ""), LrcLine(62345, "chorus")), lrc.lines)
    }

    @Test fun offsetTagIsApplied() {
        assertEquals(listOf(LrcLine(500, "a")), parseLrc("[offset:+500]\n[00:01.00]a").lines)
        assertEquals(listOf(LrcLine(1500, "a")), parseLrc("[offset:-500]\n[00:01.00]a").lines)
    }

    @Test fun plainAndHalfSyncedKeepTheirOrder() {
        assertEquals(listOf(LrcLine(-1, "one"), LrcLine(-1, "دو [x]")), parseLrc("one\n\nدو [x]").lines)
        assertEquals(listOf(LrcLine(3000, "one"), LrcLine(-1, "two")), parseLrc("[00:03.00]one\ntwo").lines)
    }

    @Test fun formatRoundTrips() {
        val lrc = Lrc(listOf("[ti:x]"), listOf(LrcLine(61230, "a"), LrcLine(-1, "b")))
        assertEquals("[ti:x]\n[01:01.23]a\nb\n", formatLrc(lrc))
        assertEquals(lrc, parseLrc(formatLrc(lrc)))
    }

    @Test fun shiftingAndCurrentLine() {
        val lines = listOf(LrcLine(100, "a"), LrcLine(-1, "b"), LrcLine(900, "c"))
        assertEquals(listOf(LrcLine(0, "a"), LrcLine(-1, "b"), LrcLine(400, "c")), shiftLines(lines, -500))
        assertEquals(-1, lineAt(lines, 50))
        assertEquals(0, lineAt(lines, 500))
        assertEquals(2, lineAt(lines, 5000))
    }

    @Test fun paths() {
        assertEquals("primary:Music/a.b.lrc", lrcPath("primary:Music/a.b.mp3"))
        assertEquals("primary:v1.0/song.lrc", lrcPath("primary:v1.0/song"))
        assertTrue(treeCovers("primary:Music", "primary:Music/a.lrc"))
        assertTrue(treeCovers("primary:", "primary:a.lrc"))
        assertFalse(treeCovers("primary:Music", "primary:Musical/a.lrc"))
    }
}
