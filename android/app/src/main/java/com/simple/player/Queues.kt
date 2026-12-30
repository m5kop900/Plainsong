package com.simple.player

import org.json.JSONArray
import org.json.JSONObject

/** a queue that is not playing right now; the active one lives in the player */
data class SavedQueue(val name: String, val ids: List<Long> = emptyList(), val index: Int = 0, val position: Long = 0)

fun encodeQueues(queues: List<SavedQueue>): String = JSONArray().apply {
    queues.forEach { put(JSONObject().put("name", it.name).put("ids", JSONArray(it.ids)).put("index", it.index).put("position", it.position)) }
}.toString()

fun decodeQueues(text: String): List<SavedQueue> = runCatching {
    val all = JSONArray(text)
    List(all.length()) { i ->
        val q = all.getJSONObject(i)
        val ids = q.getJSONArray("ids")
        SavedQueue(q.getString("name"), List(ids.length()) { ids.getLong(it) }, q.getInt("index"), q.getLong("position"))
    }
}.getOrDefault(emptyList())

/** puts [now] away and takes out the queue called [to] */
fun switchQueue(all: List<SavedQueue>, now: SavedQueue, to: String): Pair<List<SavedQueue>, SavedQueue> {
    val kept = if (all.any { it.name == now.name }) all.map { if (it.name == now.name) now else it } else all + now
    val next = kept.firstOrNull { it.name == to } ?: SavedQueue(to)
    return (if (next in kept) kept else kept + next) to next
}

fun freeQueueName(taken: Collection<String>): String = generateSequence(1) { it + 1 }.map { "Queue $it" }.first { it !in taken }

/** drops songs that are gone, keeping the place on the same song (or the next one left) */
fun surviving(queue: SavedQueue, exists: (Long) -> Boolean): SavedQueue {
    val ids = queue.ids.filter(exists)
    val index = queue.ids.take(queue.index).count(exists).coerceAtMost(maxOf(0, ids.lastIndex))
    val same = queue.ids.getOrNull(queue.index)?.let(exists) == true
    return queue.copy(ids = ids, index = index, position = if (same) queue.position else 0)
}
