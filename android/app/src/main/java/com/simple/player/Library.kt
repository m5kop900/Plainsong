package com.simple.player

import org.json.JSONArray
import org.json.JSONObject

// Folder, playlist and backup logic with no Android classes, so it can be unit tested.
// A track path looks like "primary:Music/Rock/song.mp3".

/** "primary:Music/Rock/" -> "primary:Music/" */
fun parentOf(dir: String): String {
    val cut = dir.dropLast(1)
    return cut.take(maxOf(cut.lastIndexOf('/'), cut.indexOf(':')) + 1)
}

/** splits everything under [dir] into subfolders (with all they contain) and the files directly in it */
fun <T> splitFolder(items: List<T>, dir: String, path: (T) -> String): Pair<Map<String, List<T>>, List<T>> {
    val (deeper, here) = items.filter { path(it).startsWith(dir) }.partition { '/' in path(it).removePrefix(dir) }
    return deeper.groupBy { path(it).removePrefix(dir).substringBefore('/') } to here
}

/** volume name and relative folder from a full file path, for Android 8 and 9 */
fun legacyLocation(data: String): Pair<String, String> {
    val internal = data.startsWith("/storage/emulated/")
    val rest = data.removePrefix("/storage/")
    val volume = if (internal) "external_primary" else rest.substringBefore('/').lowercase()
    val relative = rest.split('/').drop(if (internal) 2 else 1).dropLast(1).joinToString("") { "$it/" }
    return volume to relative
}

/** [folder] is a document tree id such as "primary:Music"; empty means the whole phone */
fun inChosenFolder(folder: String, volume: String, relative: String): Boolean {
    if (folder.isEmpty()) return true
    val wanted = folder.substringBefore(':').let { if (it == "primary") "external_primary" else it.lowercase() }
    val dir = folder.substringAfter(':')
    return volume == wanted && (dir.isEmpty() || relative.startsWith("$dir/"))
}

/** playlists are kept as {"name": [track ids]} */
fun decodePlaylists(text: String): Map<String, List<Long>> {
    val json = JSONObject(text)
    return json.keys().asSequence().map { it.toString() }.associateWith { name -> json.getJSONArray(name).let { a -> List(a.length()) { a.getLong(it) } } }
}

fun encodePlaylists(lists: Map<String, List<Long>>): String {
    val json = JSONObject()
    lists.forEach { (name, ids) -> json.put(name, JSONArray(ids)) }
    return json.toString()
}

/** [old] followed by the ids it does not have yet */
fun addUnique(old: List<Long>, ids: List<Long>): List<Long> {
    val had = old.toHashSet()
    return old + ids.filter { it !in had }
}

/** backups hold file paths, because ids change after a reinstall or on another phone */
fun backupJson(playlists: Map<String, List<Long>>, favorites: Collection<String>, settings: Map<String, Any>, paths: Map<Long, String>): JSONObject {
    val lists = JSONObject()
    playlists.forEach { (name, ids) -> lists.put(name, JSONArray(ids.mapNotNull { paths[it] })) }
    return JSONObject().put("playlists", lists)
        .put("favorites", JSONArray(favorites.mapNotNull { it.toLongOrNull()?.let(paths::get) }))
        .put("settings", JSONObject(settings))
}

/** ids of the saved paths that exist on this phone, in the saved order */
fun idsFor(saved: JSONArray, ids: Map<String, Long>): List<Long> = List(saved.length()) { saved.getString(it) }.mapNotNull { ids[it] }

/** newest first, without repeats */
fun pushRecent(recent: List<Long>, id: Long, limit: Int = 100): List<Long> = (listOf(id) + recent.filter { it != id }).take(limit)

fun idList(text: String): List<Long> = text.split(",").mapNotNull { it.toLongOrNull() }

/** [names] in the saved order; names that are new keep their place at the end */
fun ordered(names: Collection<String>, order: List<String>): List<String> {
    val had = names.toSet()
    return order.filter { it in had }.distinct() + names.filter { it !in order }
}

/** swaps [item] with its neighbour among the [visible] ones */
fun <T> moved(all: List<T>, visible: List<T>, item: T, by: Int): List<T> {
    val other = visible.getOrNull(visible.indexOf(item) + by) ?: return all
    val a = all.indexOf(item)
    val b = all.indexOf(other)
    if (item !in visible || a < 0 || b < 0) return all
    return all.toMutableList().also { it[a] = other; it[b] = item }
}

/** whether a widget of this size in dp has room for a part; 0 means the launcher did not say */
fun widgetFits(part: String, width: Int, height: Int): Boolean = when (part) {
    "progress" -> height == 0 || height >= 130
    "artist" -> height == 0 || height >= 90
    "cover" -> width == 0 || width >= 220
    "shuffle", "fav", "repeat" -> width == 0 || width >= 250
    else -> true
}
