package com.simple.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import kotlinx.coroutines.delay

/** how far the playing song has got */
@Composable
fun PlayProgress(player: Player, modifier: Modifier) {
    var part by remember { mutableStateOf(0f) }
    LaunchedEffect(player) {
        while (true) {
            val length = player.duration
            part = if (length > 0) (player.currentPosition.toFloat() / length).coerceIn(0f, 1f) else 0f
            delay(500)
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.outlineVariant)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(part).background(MaterialTheme.colorScheme.onSurface))
    }
}

class Action(val icon: ImageVector, val label: String, val enabled: Boolean = true, val click: () -> Unit)

/** bulk actions that share the width, so nothing scrolls sideways */
@Composable
fun ActionBar(actions: List<Action>) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        actions.forEach { a ->
            Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(a.enabled, onClick = a.click)
                .alpha(if (a.enabled) 1f else 0.4f).padding(2.dp, 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(a.icon, null)
                Text(a.label, fontSize = 11.sp, lineHeight = 14.sp, textAlign = TextAlign.Center, maxLines = 2)
            }
        }
    }
}

/** the sort choices as one segmented strip */
@Composable
fun SortBar(selected: String, pick: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(16.dp, 4.dp).clip(RoundedCornerShape(10.dp)).background(colors.surfaceVariant).padding(3.dp)) {
        listOf("Default", "Title", "Artist", "Newest", "Longest").forEach {
            Text(tr(it), Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                .background(if (selected == it) colors.onSurface else Color.Transparent).clickable { pick(it) }.padding(2.dp, 8.dp),
                color = if (selected == it) colors.surface else colors.onSurfaceVariant,
                fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
