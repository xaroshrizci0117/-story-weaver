package com.storyweaver.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.Channel
import kotlin.math.roundToInt

@Composable
internal fun ParagraphScrubber(
    listState: LazyListState, count: Int, modifier: Modifier = Modifier,
    onDragging: (Boolean) -> Unit
) {
    if (count <= 6) return
    val last = count - 1
    val scrollFraction by remember(listState, last) {
        derivedStateOf {
            if (!listState.canScrollForward && listState.canScrollBackward) 1f
            else listState.firstVisibleItemIndex.coerceIn(0, last).toFloat() / last
        }
    }
    val targets = remember(listState, count) { Channel<Int>(Channel.CONFLATED) }
    LaunchedEffect(targets) { for (target in targets) listState.scrollToItem(target) }
    var dragFraction by remember(count) { mutableStateOf<Float?>(null) }
    val updateDragging by rememberUpdatedState(onDragging)
    DisposableEffect(targets) { onDispose { targets.close(); updateDragging(false) } }

    BoxWithConstraints(modifier.fillMaxHeight().padding(vertical = 12.dp)) {
        val thumbHeight = minOf(52.dp, maxHeight)
        val travel = maxHeight - thumbHeight
        val travelPx = with(LocalDensity.current) { travel.toPx() }
        val fraction = dragFraction ?: scrollFraction
        Row(modifier = Modifier.align(Alignment.TopEnd).offset(y = travel * fraction),
            verticalAlignment = Alignment.CenterVertically) {
            dragFraction?.let {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.inverseSurface) {
                    Text("第 ${(it * last).roundToInt() + 1} / $count 段",
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp))
                }
            }
            Box(modifier = Modifier.width(32.dp).height(thumbHeight)
                .pointerInput(targets, travelPx) {
                    detectVerticalDragGestures(
                        onDragStart = { dragFraction = scrollFraction; updateDragging(true) },
                        onDragEnd = { dragFraction = null; updateDragging(false) },
                        onDragCancel = { dragFraction = null; updateDragging(false) }
                    ) { change, dy ->
                        change.consume()
                        if (travelPx > 0f) {
                            val next = ((dragFraction ?: scrollFraction) + dy / travelPx).coerceIn(0f, 1f)
                            dragFraction = next
                            targets.trySend((next * last).roundToInt())
                        }
                    }
                }.padding(end = 3.dp), contentAlignment = Alignment.CenterEnd) {
                Box(Modifier.width(7.dp).fillMaxHeight().background(
                    MaterialTheme.colorScheme.onSurface.copy(alpha = if (dragFraction == null) 0.32f else 0.65f), CircleShape))
            }
        }
    }
}
