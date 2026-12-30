package com.simple.player

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** adds a draggable thumb to a long list; [label] names the item at the top while dragging */
@Composable
fun FastScroll(state: LazyListState, modifier: Modifier, label: (Int) -> String? = { null }, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    var height by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    var y by remember { mutableFloatStateOf(0f) }
    val total by remember(state) { derivedStateOf { state.layoutInfo.totalItemsCount } }
    val visible by remember(state) { derivedStateOf { state.layoutInfo.visibleItemsInfo.size } }
    val thumb = with(LocalDensity.current) { 48.dp.toPx() }

    Box(modifier.onSizeChanged { height = it.height }) {
        content()
        val travel = height - thumb
        // short lists do not need it
        if (travel > 0 && total > visible * 3) {
            val last = maxOf(1, total - visible)
            val at = if (dragging) y else (state.firstVisibleItemIndex.toFloat() / last).coerceIn(0f, 1f) * travel
            Box(Modifier.align(Alignment.TopEnd).offset { IntOffset(0, at.roundToInt()) }.size(24.dp, 48.dp)
                .pointerInput(state, last, travel) {
                    detectVerticalDragGestures(
                        onDragStart = {
                            y = (state.firstVisibleItemIndex.toFloat() / last).coerceIn(0f, 1f) * travel
                            dragging = true
                        },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false }
                    ) { change, amount ->
                        change.consume()
                        y = (y + amount).coerceIn(0f, travel)
                        scope.launch { state.scrollToItem((y / travel * last).roundToInt()) }
                    }
                }, Alignment.Center) {
                Box(Modifier.size(6.dp, 40.dp).background(MaterialTheme.colorScheme.onBackground.copy(alpha = if (dragging) 1f else 0.35f), CircleShape))
            }
            val name = if (dragging) label(state.firstVisibleItemIndex) else null
            if (name != null) Box(Modifier.align(Alignment.Center).size(72.dp)
                .background(MaterialTheme.colorScheme.onBackground, CircleShape), Alignment.Center) {
                Text(name, color = MaterialTheme.colorScheme.background, fontSize = 32.sp)
            }
        }
    }
}

fun initial(name: String?): String? = name?.trim()?.firstOrNull()?.uppercase()
