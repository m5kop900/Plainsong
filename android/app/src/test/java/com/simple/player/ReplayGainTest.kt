package com.simple.player

import org.junit.Assert.assertEquals
import org.junit.Test

class ReplayGainTest {
    private val tags = mapOf("REPLAYGAIN_TRACK_GAIN" to "-6.00 dB", "replaygain_album_gain" to "-20 dB")

    @Test fun modes() {
        assertEquals(1f, replayVolume(tags, "off"), 0f)
        assertEquals(0.501f, replayVolume(tags, "track"), 0.001f)
        assertEquals(0.1f, replayVolume(tags, "album"), 0.001f)
    }

    @Test fun fallbacks() {
        assertEquals(0.501f, replayVolume(mapOf("replaygain_track_gain" to "-6 dB"), "album"), 0.001f)
        assertEquals(1f, replayVolume(emptyMap(), "track"), 0f)
        assertEquals(1f, replayVolume(mapOf("replaygain_track_gain" to "+4 dB"), "track"), 0f)
        assertEquals(1f, replayVolume(mapOf("replaygain_track_gain" to "bad"), "track"), 0f)
        assertEquals(0.501f, replayVolume(mapOf("R128_TRACK_GAIN" to "-2816"), "track"), 0.001f)
    }
}
