package com.simple.player

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** songs are saved by file path, so a backup still works after a reinstall or on another phone */
fun exportData(c: Context, uri: Uri) {
    val p = prefs(c)
    val paths = loadTracks(c, true).associate { it.id to it.path }
    val settings = listOf("anim", "zero", "headset", "silence", "hideShort", "theme", "speed", "sort", "homeSort", "view", "playlistOrder", "eqOn", "eqPreset", "eqBands", "eqPreamp", "eqBass", "lang", "rgOn", "replayGain")
        .mapNotNull { k -> p.all[k]?.let { k to it } }.toMap()
    val json = backupJson(decodePlaylists(p.getString("playlists", "{}")!!), p.getStringSet("fav", emptySet())!!, settings, paths)
    c.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toString(2).toByteArray()) }
}

/** adds to what is already there; playlists with the same name are replaced */
fun importData(c: Context, uri: Uri) {
    val p = prefs(c)
    val json = JSONObject(c.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
    val ids = loadTracks(c, true).associate { it.path to it.id }
    val lists = JSONObject(p.getString("playlists", "{}")!!)
    val saved = json.getJSONObject("playlists")
    saved.keys().forEach { lists.put(it, JSONArray(idsFor(saved.getJSONArray(it), ids))) }
    val edit = p.edit().putString("playlists", lists.toString())
        .putStringSet("fav", p.getStringSet("fav", emptySet())!! + idsFor(json.getJSONArray("favorites"), ids).map { it.toString() })
    val settings = json.getJSONObject("settings")
    settings.keys().forEach { k ->
        when {
            k == "speed" -> edit.putFloat(k, settings.getDouble(k).toFloat())
            k == "eqPreamp" || k == "eqBass" -> edit.putInt(k, settings.getInt(k))
            settings.get(k) is Boolean -> edit.putBoolean(k, settings.getBoolean(k))
            else -> edit.putString(k, settings.getString(k))
        }
    }
    edit.apply()
}
