package com.simple.player

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTest {
    private val paths = listOf("primary:Music/a.mp3", "primary:Music/Rock/b.mp3", "primary:Music/Rock/Live/c.mp3", "primary:Musical/d.mp3")

    @Test fun parents() {
        assertEquals("primary:Music/", parentOf("primary:Music/Rock/"))
        assertEquals("primary:", parentOf("primary:Music/"))
    }

    @Test fun folderSplit() {
        val (folders, files) = splitFolder(paths, "primary:Music/") { it }
        assertEquals(setOf("Rock"), folders.keys)
        assertEquals(2, folders.getValue("Rock").size)
        assertEquals(listOf("primary:Music/a.mp3"), files)
    }

    @Test fun legacyPaths() {
        assertEquals("external_primary" to "Music/Rock/", legacyLocation("/storage/emulated/0/Music/Rock/b.mp3"))
        assertEquals("1a2b-3c4d" to "Music/", legacyLocation("/storage/1A2B-3C4D/Music/a.mp3"))
    }

    @Test fun chosenFolder() {
        assertTrue(inChosenFolder("", "external_primary", "Music/"))
        assertTrue(inChosenFolder("primary:Music", "external_primary", "Music/Rock/"))
        assertFalse(inChosenFolder("primary:Music", "external_primary", "Musical/"))
        assertTrue(inChosenFolder("1A2B-3C4D:", "1a2b-3c4d", "x/"))
        assertFalse(inChosenFolder("1A2B-3C4D:", "external_primary", "x/"))
    }

    @Test fun playlists() {
        val lists = mapOf("Road" to listOf(3L, 1L), "Empty" to emptyList())
        assertEquals(lists, decodePlaylists(encodePlaylists(lists)))
        assertEquals(listOf(3L, 1L, 2L), addUnique(listOf(3L, 1L), listOf(1L, 2L)))
    }

    @Test fun backupSurvivesNewIds() {
        val json = backupJson(mapOf("Road" to listOf(2L, 9L, 1L)), listOf("1"), mapOf("theme" to "dark"), mapOf(1L to "p:a", 2L to "p:b"))
        val back = JSONObject(json.toString())
        val ids = mapOf("p:a" to 10L, "p:b" to 20L)
        assertEquals(listOf(20L, 10L), idsFor(back.getJSONObject("playlists").getJSONArray("Road"), ids))
        assertEquals(listOf(10L), idsFor(back.getJSONArray("favorites"), ids))
        assertEquals("dark", back.getJSONObject("settings").getString("theme"))
    }
}

class RecentTest {
    @Test fun newestFirstWithoutRepeats() {
        assertEquals(listOf(3L, 1L, 2L), pushRecent(listOf(1L, 2L, 3L), 3))
        assertEquals(listOf(9L, 1L), pushRecent(listOf(1L, 2L), 9, limit = 2))
        assertEquals(listOf(4L, 5L), idList("4,x,5,"))
    }
}

class OrderTest {
    @Test fun orderAndMoves() {
        assertEquals(listOf("b", "a", "new"), ordered(listOf("a", "new", "b"), listOf("b", "gone", "a")))
        assertEquals(listOf(3, 2, 1), moved(listOf(1, 2, 3), listOf(1, 3), 3, -1))
        assertEquals(listOf(1, 2), moved(listOf(1, 2), listOf(1, 2), 1, -1))
    }
}

class WidgetFitTest {
    @Test fun smallWidgetsDropExtras() {
        assertTrue(widgetFits("play", 110, 40))
        assertFalse(widgetFits("cover", 180, 200))
        assertFalse(widgetFits("progress", 300, 100))
        assertTrue(widgetFits("repeat", 0, 0))
    }
}
