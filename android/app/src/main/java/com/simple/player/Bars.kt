package com.simple.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
