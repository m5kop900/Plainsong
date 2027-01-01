package com.simple.player

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ClearAll
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player

/** switch between several queues; each keeps its own song and position */
@Composable
fun QueueBar(player: Player, tracks: List<Track>) {
    val p = prefs(LocalContext.current)
    var all by remember { mutableStateOf(decodeQueues(p.getString("queues", "[]")!!)) }
    var active by remember { mutableStateOf(p.getString("queueName", "Queue 1")!!) }
    var deleting by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    val byId = remember(tracks) { tracks.associateBy { it.id.toString() } }
    val names = all.map { it.name }.let { if (active in it) it else listOf(active) + it }

    fun store(queues: List<SavedQueue>, name: String) {
        all = queues
        active = name
        p.edit().putString("queues", encodeQueues(queues)).putString("queueName", name).apply()
    }
    fun now(): SavedQueue {
        val items = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }
        return SavedQueue(active, items.map { it.mediaId }, player.currentMediaItemIndex, player.currentPosition, remoteNames(items))
    }
    fun load(queue: SavedQueue) {
        // a host's songs are kept even while disconnected
        val q = surviving(queue) { isRemote(it) || it in byId }
        if (q.ids.isEmpty()) player.clearMediaItems()
        else {
            player.setMediaItems(q.ids.map { byId[it]?.item() ?: savedItem(it, q.remote) }, q.index, q.position)
            player.prepare()
        }
    }
    fun open(name: String) {
        // without the library every song would look deleted
        if (name == active || tracks.isEmpty()) return
        val (queues, next) = switchQueue(all, now(), name)
        store(queues, name)
        load(next)
    }
    fun delete() {
        val rest = all.filter { it.name != active }
        val next = rest.firstOrNull() ?: SavedQueue("Queue 1")
        store(rest, next.name)
        load(next)
    }

    if (deleting) AlertDialog({ deleting = false }, title = { Text(tr("Delete %s?", queueLabel(active))) },
        confirmButton = { TextButton({ deleting = false; delete() }) { Text(tr("Delete")) } },
        dismissButton = { TextButton({ deleting = false }) { Text(tr("Cancel")) } })

    if (clearing) AlertDialog({ clearing = false }, title = { Text(tr("Clear queue")) },
        confirmButton = { TextButton({ clearing = false; player.clearMediaItems() }) { Text(tr("Clear")) } },
        dismissButton = { TextButton({ clearing = false }) { Text(tr("Cancel")) } })

    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            names.forEach { name -> FilterChip(name == active, { open(name) }, { Text(queueLabel(name)) }) }
        }
        Btn(Icons.Outlined.ClearAll, tr("Clear queue"), true) { clearing = true }
        Btn(Icons.Outlined.Add, tr("New queue"), true) { open(freeQueueName(names)) }
        Btn(Icons.Outlined.Delete, tr("Delete queue"), names.size > 1) { if (names.size > 1 && tracks.isNotEmpty()) deleting = true }
    }
}


/** automatic names are shown in the chosen language */
private fun queueLabel(name: String) = Regex("Queue (\\d+)").matchEntire(name)?.let { tr("Queue %s", it.groupValues[1]) } ?: name
