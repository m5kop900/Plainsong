package com.simple.player

import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val stamp = Regex("""\[(\d+):(\d+(?:\.\d+)?)]""")

/** (time in ms, line); time is -1 for lyrics without timestamps */
private fun parse(text: String): List<Pair<Long, String>> {
    val timed = text.lines().flatMap { line ->
        val words = line.replace(stamp, "").trim()
        stamp.findAll(line).map { m -> (m.groupValues[1].toLong() * 60000 + (m.groupValues[2].toDouble() * 1000).toLong()) to words }.toList()
    }.sortedBy { it.first }
    return timed.ifEmpty { text.lines().filter { it.isNotBlank() && !it.startsWith("[") }.map { -1L to it } }
}

@Composable
fun LyricsView(track: Track, position: Long, modifier: Modifier, seek: (Long) -> Unit) {
    val context = LocalContext.current
    val lines by produceState<List<Pair<Long, String>>?>(null, track.id) {
        value = null
        value = withContext(Dispatchers.IO) {
            runCatching {
                val tree = Uri.parse(prefs(context).getString("tree", "")!!)
                val file = DocumentsContract.buildDocumentUriUsingTree(tree, track.path.substringBeforeLast('.') + ".lrc")
                context.contentResolver.openInputStream(file)!!.bufferedReader().use { parse(it.readText()) }
            }.getOrDefault(emptyList())
        }
    }
    val list = lines ?: return Box(modifier)
    if (list.isEmpty()) {
        Text("No lyrics found. Choose your music folder in Settings and put a .lrc file with the same name next to the song.",
            modifier.padding(16.dp), textAlign = TextAlign.Center)
        return
    }
    val state = rememberLazyListState()
    val now = list.indexOfLast { it.first in 0..position }
    LaunchedEffect(now) { if (now >= 0) state.animateScrollToItem(maxOf(now - 2, 0)) }
    LazyColumn(modifier, state) {
        itemsIndexed(list) { i, (time, words) ->
            Text(words, Modifier.fillMaxWidth().clickable(enabled = time >= 0) { seek(time) }.padding(8.dp),
                fontSize = 22.sp, lineHeight = 30.sp, textAlign = TextAlign.Center,
                color = if (time < 0 || i == now) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
