package com.simple.player

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/** songs are saved by file path, so a backup still works after a reinstall or on another phone */
fun exportData(c: Context, uri: Uri) {
    val p = prefs(c)
    val paths = loadTracks(c, true).associate { it.id.toString() to it.path }
    fun named(ids: List<String>) = JSONArray(ids.mapNotNull { paths[it] })
    val lists = JSONObject(p.getString("playlists", "{}")!!)
    val out = JSONObject()
    lists.keys().forEach { n -> val a = lists.getJSONArray(n); out.put(n, named(List(a.length()) { a.getString(it) })) }
    val settings = JSONObject()
    listOf("anim", "zero", "headset", "silence", "hideShort", "theme", "speed", "sort", "homeSort", "view").forEach { k -> p.all[k]?.let { settings.put(k, it) } }
    val json = JSONObject().put("playlists", out).put("favorites", named(p.getStringSet("fav", emptySet())!!.toList())).put("settings", settings)
    c.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(json.toString(2).toByteArray()) }
}

/** adds to what is already there; playlists with the same name are replaced */
fun importData(c: Context, uri: Uri) {
    val p = prefs(c)
    val json = JSONObject(c.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() })
    val ids = loadTracks(c, true).associate { it.path to it.id }
    fun found(a: JSONArray) = List(a.length()) { a.getString(it) }.mapNotNull { ids[it] }
    val lists = JSONObject(p.getString("playlists", "{}")!!)
    val saved = json.getJSONObject("playlists")
    saved.keys().forEach { lists.put(it, JSONArray(found(saved.getJSONArray(it)))) }
    val edit = p.edit().putString("playlists", lists.toString())
        .putStringSet("fav", p.getStringSet("fav", emptySet())!! + found(json.getJSONArray("favorites")).map { it.toString() })
    val settings = json.getJSONObject("settings")
    settings.keys().forEach { k ->
        when {
            k == "speed" -> edit.putFloat(k, settings.getDouble(k).toFloat())
            settings.get(k) is Boolean -> edit.putBoolean(k, settings.getBoolean(k))
            else -> edit.putString(k, settings.getString(k))
        }
    }
    edit.apply()
}
