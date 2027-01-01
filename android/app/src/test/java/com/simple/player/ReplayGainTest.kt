package com.simple.player

import org.junit.Assert.assertEquals
import org.junit.Test

class ReplayGainTest {
    private val tags = mapOf("REPLAYGAIN_TRACK_GAIN" to "-6.00 dB", "replaygain_album_gain" to "+4 dB")

    @Test fun modes() {
        assertEquals(-6f, replayDb(tags, "track"), 0.001f)
        assertEquals(4f, replayDb(tags, "album"), 0.001f)
        assertEquals(-6f, replayDb(mapOf("replaygain_track_gain" to "-6 dB"), "album"), 0.001f)
        assertEquals(0f, replayDb(emptyMap(), "track"), 0f)
        assertEquals(0f, replayDb(mapOf("replaygain_track_gain" to "bad"), "track"), 0f)
        assertEquals(-6f, replayDb(mapOf("R128_TRACK_GAIN" to "-2816"), "track"), 0.001f)
    }

    @Test fun downAndUp() {
        assertEquals(0.501f, replayVolume(-6f), 0.001f)
        assertEquals(0, replayBoost(-6f))
        assertEquals(1f, replayVolume(4f), 0f)
        assertEquals(400, replayBoost(4f))
    }
}
