package com.simple.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.media3.common.Player
import androidx.media3.common.Timeline

/** the queue: tap to play, drag the handle to reorder, x to remove */
@Composable
fun QueueList(player: Player, tracks: List<Track>, current: Track?, modifier: Modifier) {
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(player) {
        val listener = object : Player.Listener { override fun onTimelineChanged(timeline: Timeline, reason: Int) { version++ } }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val ids = remember(player, version) { (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId } }
    val rows = remember(ids) { ids.mapIndexed { i, id -> i to id }.toMutableStateList() }
    val byId = remember(tracks) { tracks.associateBy { it.id.toString() } }
    val height = with(LocalDensity.current) { 60.dp.toPx() }
    var dragged by remember { mutableStateOf<Int?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }

    LazyColumn(modifier) {
        items(rows, key = { it.first }) { row ->
            val track = byId[row.second]
            val held = dragged == row.first
            val handle = Modifier.pointerInput(row, rows) {
                var from = 0
                detectDragGestures(
                    onDragStart = { from = rows.indexOf(row); dragged = row.first; offset = 0f },
                    onDragEnd = {
                        val to = rows.indexOf(row)
                        dragged = null
                        if (to != from) player.moveMediaItem(from, to)
                    },
                    onDragCancel = { dragged = null; rows.sortBy { it.first } }
                ) { change, amount ->
                    change.consume()
                    offset += amount.y
                    val at = rows.indexOf(row)
                    val next = if (offset > height / 2) at + 1 else if (offset < -height / 2) at - 1 else at
                    if (next != at && next in rows.indices) {
                        rows.add(next, rows.removeAt(at))
                        offset -= (next - at) * height
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().height(60.dp).zIndex(if (held) 1f else 0f)
                    .graphicsLayer { translationY = if (held) offset else 0f }
                    .background(if (held) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.background)
                    .clickable { player.seekTo(rows.indexOf(row), 0); player.prepare(); player.play() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(handle.size(52.dp), Alignment.Center) { Icon(Icons.Outlined.DragHandle, tr("Drag to reorder")) }
                Column(Modifier.weight(1f)) {
                    Text(track?.title ?: "?", maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (track?.id == current?.id) FontWeight.Medium else FontWeight.Normal)
                    Text(track?.artist ?: "", maxLines = 1, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Btn(Icons.Outlined.PlaylistPlay, tr("Play next")) {
                    val from = rows.indexOf(row)
                    val now = player.currentMediaItemIndex
                    if (from != now) player.moveMediaItem(from, if (from < now) now else now + 1)
                }
                Btn(Icons.Outlined.Close, tr("Remove")) { player.removeMediaItem(rows.indexOf(row)) }
            }
        }
    }
}
