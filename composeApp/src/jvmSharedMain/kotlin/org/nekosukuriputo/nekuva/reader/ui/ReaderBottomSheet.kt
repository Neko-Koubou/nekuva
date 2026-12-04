package org.nekosukuriputo.nekuva.reader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.nekosukuriputo.nekuva.core.ui.PlatformBackHandler

/**
 * In-window bottom sheet rendered inside the Reader's own Compose hierarchy (no separate Dialog
 * Window). Keeping it in-window prevents Android from re-showing the status/navigation bars and
 * thrashing WindowInsets while the sheet opens, and isolates inner scrolling from drag-to-dismiss
 * so the sheet never jiggles on high-refresh-rate screens.
 */
@Composable
fun ReaderBottomSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    fullscreen: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    PlatformBackHandler(enabled = visible) { onDismiss() }

    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 112.dp.toPx() }
    val overscrollDeadzonePx = with(density) { 18.dp.toPx() }
    val scope = rememberCoroutineScope()
    val offsetY = remember { Animatable(0f) }
    var overscrollAccum by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(visible) {
        if (visible) {
            overscrollAccum = 0f
            offsetY.snapTo(0f)
        }
    }

    val nestedScrollConnection = remember(dismissThresholdPx, overscrollDeadzonePx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val dy = available.y
                if (dy < 0f && offsetY.value > 0f) {
                    val consumed = dy.coerceAtLeast(-offsetY.value)
                    val newOffset = (offsetY.value + consumed).coerceAtLeast(0f)
                    overscrollAccum = if (newOffset > 0f) overscrollDeadzonePx + newOffset else 0f
                    scope.launch { offsetY.snapTo(newOffset) }
                    return Offset(0f, consumed)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) {
                    overscrollAccum += available.y
                    if (overscrollAccum > overscrollDeadzonePx) {
                        val target = (overscrollAccum - overscrollDeadzonePx).coerceAtLeast(0f)
                        scope.launch { offsetY.snapTo(target) }
                    }
                    return Offset(0f, available.y)
                } else if (available.y < 0f) {
                    overscrollAccum = 0f
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                overscrollAccum = 0f
                if (offsetY.value > 0f) {
                    if (offsetY.value > dismissThresholdPx || available.y > 900f) {
                        onDismiss()
                    } else {
                        offsetY.animateTo(0f, tween(180))
                    }
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.52f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss,
                    ),
            )
        }

        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(tween(220)) { it },
            exit = slideOutVertically(tween(180)) { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 1.dp,
                shadowElevation = 8.dp,
                modifier = Modifier
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .graphicsLayer { translationY = offsetY.value.coerceAtLeast(0f) }
                    .nestedScroll(nestedScrollConnection)
                    // Consume background taps inside the sheet so they never fall through to the scrim/reader.
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .let { if (!fullscreen) it.navigationBarsPadding() else it },
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .pointerInput(dismissThresholdPx) {
                                detectVerticalDragGestures(
                                    onDragEnd = {
                                        scope.launch {
                                            if (offsetY.value > dismissThresholdPx) {
                                                onDismiss()
                                            } else {
                                                offsetY.animateTo(0f, tween(180))
                                            }
                                        }
                                    },
                                    onDragCancel = {
                                        scope.launch { offsetY.animateTo(0f, tween(180)) }
                                    },
                                    onVerticalDrag = { _, dragAmount ->
                                        scope.launch {
                                            offsetY.snapTo((offsetY.value + dragAmount).coerceAtLeast(0f))
                                        }
                                    },
                                )
                            }
                            .padding(top = 14.dp, bottom = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(32.dp)
                                .height(4.dp)
                                .background(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                    shape = CircleShape,
                                ),
                        )
                    }
                    content()
                }
            }
        }
    }
}
