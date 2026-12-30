package com.simple.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun LyricsView(track: Track, position: Long, modifier: Modifier, seek: (Long) -> Unit) {
    val context = LocalContext.current
    val lines by produceState<List<LrcLine>?>(null, track.id, Editors.lyricsVersion) {
        value = null
        value = withContext(Dispatchers.IO) {
            parseLrc(LrcFiles.read(context, track.path).orEmpty()).lines
        }
    }
    val list = lines ?: return Box(modifier)
    if (list.isEmpty()) {
        Column(modifier.padding(16.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Text("No lyrics found. Choose your music folder in Settings and put a .lrc file with the same name next to the song.",
                textAlign = TextAlign.Center)
            OutlinedButton({ Editors.lyrics = track }, Modifier.padding(top = 16.dp)) { Text("Make lyrics") }
        }
        return
    }
    val state = rememberLazyListState()
    val now = lineAt(list, position)
    LaunchedEffect(now) { if (now >= 0) state.animateScrollToItem(maxOf(now - 2, 0)) }
    Column(modifier) {
    LazyColumn(Modifier.weight(1f), state) {
        itemsIndexed(list) { i, (time, words) ->
            Text(words, Modifier.fillMaxWidth().clickable(enabled = time >= 0) { seek(time) }.padding(8.dp),
                fontSize = 22.sp, lineHeight = 30.sp, textAlign = TextAlign.Center,
                color = if (time < 0 || i == now) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    TextButton({ Editors.lyrics = track }, Modifier.align(Alignment.CenterHorizontally)) { Text("Edit lyrics") }
    }
}
