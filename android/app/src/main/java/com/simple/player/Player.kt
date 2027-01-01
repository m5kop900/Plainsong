package com.simple.player

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player

private val Title = FontFamily(Font(R.font.serif))

private fun clock(ms: Long) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)

/** the full screen player; playback state comes in as values so that every change redraws it */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    track: Track, player: Player, position: Long, length: Long, playing: Boolean, shuffle: Boolean, repeat: Int,
    liked: Boolean, lyrics: Boolean, like: () -> Unit, toggleLyrics: () -> Unit, addToPlaylist: () -> Unit,
    seeked: () -> Unit, close: () -> Unit, modifier: Modifier
) {
    val colors = MaterialTheme.colorScheme
    val end = length.coerceAtLeast(1)
    // while the finger is down the bar follows it; the player seeks once, on release
    var dragged by remember(track.id) { mutableStateOf<Float?>(null) }
    val at = (dragged ?: position.toFloat()).coerceIn(0f, end.toFloat())

    Column(modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(close) { Icon(Icons.Outlined.KeyboardArrowDown, tr("Close")) }
            Text(track.album, Modifier.weight(1f), fontSize = 13.sp, color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (track.id >= 0) IconButton({ Editors.tags = listOf(track) }) { Icon(Icons.Outlined.Edit, tr("Edit info")) }
            IconButton(addToPlaylist) { Icon(Icons.Outlined.PlaylistAdd, tr("Add to playlist")) }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            if (lyrics) LyricsView(track, position, Modifier.fillMaxSize()) { player.seekTo(it) }
            else Cover(track, Modifier.aspectRatio(1f).clip(RoundedCornerShape(20.dp)), 1024)
        }
        Row(Modifier.fillMaxWidth().padding(top = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(track.title, fontFamily = Title, fontSize = 28.sp, lineHeight = 32.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(track.artist, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(like) { Icon(if (liked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder, tr("Favorite")) }
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column {
        Slider(
            value = at,
            onValueChange = { dragged = it },
            onValueChangeFinished = { dragged?.let { player.seekTo(it.toLong()) }; dragged = null; seeked() },
            valueRange = 0f..end.toFloat(),
            modifier = Modifier.padding(top = 12.dp),
            thumb = { Box(Modifier.size(14.dp).background(colors.onBackground, CircleShape)) },
            track = {
                Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(colors.outlineVariant)) {
                    Box(Modifier.fillMaxWidth(at / end).fillMaxHeight().background(colors.onBackground))
                }
            }
        )
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(clock(at.toLong()), fontSize = 12.sp, color = colors.onSurfaceVariant)
            Text(clock(length.coerceAtLeast(0)), fontSize = 12.sp, color = colors.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Control(Icons.Outlined.Shuffle, tr("Shuffle"), shuffle) { player.shuffleModeEnabled = !shuffle }
            Control(Icons.Outlined.SkipPrevious, tr("Previous"), size = 36) { player.seekToPrevious() }
            FilledIconButton({ if (playing) player.pause() else { player.prepare(); player.play() } }, Modifier.size(72.dp)) {
                Icon(if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow, tr("Play or pause"), Modifier.size(36.dp))
            }
            Control(Icons.Outlined.SkipNext, tr("Next"), size = 36) { player.seekToNext() }
            Control(if (repeat == Player.REPEAT_MODE_ONE) Icons.Outlined.RepeatOne else Icons.Outlined.Repeat, tr("Repeat"), repeat != Player.REPEAT_MODE_OFF) {
                player.repeatMode = when (repeat) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
            }
        }
        }
        }
        VolumeBar()
        Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp).horizontalScroll(rememberScrollState()),
            Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            FilterChip(lyrics, toggleLyrics, { Text(tr("Lyrics")) },
                leadingIcon = { Icon(Icons.Outlined.Lyrics, null, Modifier.size(18.dp)) }, shape = CircleShape)
            SoundChips()
        }
    }
}

@Composable
private fun Control(icon: ImageVector, label: String, on: Boolean = true, size: Int = 24, click: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onBackground
    IconButton(click) { Icon(icon, label, Modifier.size(size.dp), tint = if (on) ink else ink.copy(alpha = 0.4f)) }
}
