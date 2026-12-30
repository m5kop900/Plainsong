package com.simple.player

import org.junit.Assert.assertEquals
import org.junit.Test

class EqTest {
    @Test fun presetsFitAnyBandCount() {
        val bass = eqPresets.first { it.first == "Bass" }.second
        assertEquals(listOf(600, 400, 0, 0, 0), presetLevels(bass, listOf(60, 230, 910, 3600, 14000), -1500, 1500))
        assertEquals(listOf(600, 0), presetLevels(bass, listOf(20, 20000), -1500, 1500))
        assertEquals(listOf(300), presetLevels(bass, listOf(31), -300, 300))
    }
}
