package com.simple.player

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class StringsTest {
    private val sources = File("src/main/java/com/simple/player").listFiles()!!.filter { it.name != "Strings.kt" }

    /** every literal passed to tr(), including the two sides of tr(if ...) */
    private fun used(): Set<String> = sources.flatMap { file ->
        val text = file.readText()
        Regex("""\btr\("((?:[^"\\]|\\.)*)"""").findAll(text).map { it.groupValues[1] } +
            Regex("""\btr\(if [^\n]*""").findAll(text).flatMap { call ->
                Regex("\"([A-Z][^\"]*)\"").findAll(call.value.substringBefore("))")).map { it.groupValues[1] }
            }
    }.toSet()

    /** names that are stored in English and translated when shown */
    private val keys = listOf("Default", "Title", "Artist", "Newest", "Longest", "Albums", "Folders", "Home", "Queue", "Settings", "Playlists",
        "Text", "Sync", "Preview", "Album", "Album artist", "Year", "Genre", "Track number", "Lyrics", "Small", "Medium", "Large",
        "Liked songs", "Recently played", "Progress bar", "Cover", "Previous", "Play / pause", "Next", "Shuffle", "Favorite", "Repeat") +
        eqPresets.map { it.first }

    @Test fun everyTextHasPersian() = assertEquals(emptyList<String>(), (used() + keys).filter { it !in persian }.sorted())

    @Test fun placeholdersMatch() {
        val mark = Regex("%[s%]")
        persian.forEach { (english, farsi) -> assertEquals(english, mark.findAll(english).count(), mark.findAll(farsi).count()) }
    }
}
