package com.simple.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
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
    // by position, so that a song queued twice is marked only once
    var playing by remember(player) { mutableIntStateOf(player.currentMediaItemIndex) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onTimelineChanged(timeline: Timeline, reason: Int) { version++ }
            override fun onEvents(player: Player, events: Player.Events) { playing = player.currentMediaItemIndex }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    val items = remember(player, version) { (0 until player.mediaItemCount).map { player.getMediaItemAt(it) } }
    val ids = items.map { it.mediaId }
    val rows = remember(version) { ids.mapIndexed { i, id -> i to id }.toMutableStateList() }
    // the same key the player uses: a host's song goes by its address, not by its id
    val byId = remember(tracks) { tracks.associateBy { it.item().mediaId } }
    val height = with(LocalDensity.current) { 60.dp.toPx() }
    var dragged by remember { mutableStateOf<Int?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }

    // opens with the playing song in view, two rows of context above it
    val list = remember(player) { LazyListState((player.currentMediaItemIndex - 2).coerceAtLeast(0)) }

    LazyColumn(modifier, state = list) {
        items(rows, key = { it.first }) { row ->
            val track = byId[row.second]
            // what the item itself carries still names a host's song after disconnecting
            val carried = items.getOrNull(row.first)?.mediaMetadata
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
                    .then(if (row.first == playing) Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        .border(1.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)) else Modifier)
                    .clickable { player.seekTo(rows.indexOf(row), 0); player.prepare(); player.play() },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(handle.size(if (row.first == playing) 46.dp else 52.dp), Alignment.Center) { Icon(Icons.Outlined.DragHandle, tr("Drag to reorder")) }
                Column(Modifier.weight(1f)) {
                    Text(track?.title ?: carried?.title?.toString() ?: "?", maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (row.first == playing) FontWeight.SemiBold else FontWeight.Normal)
                    Text(track?.artist ?: carried?.artist?.toString() ?: "", maxLines = 1, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
