package com.kidguard.app.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.kidguard.app.ui.theme.VaultThemeExtras
import kotlin.math.hypot

@Composable
fun PatternPad(
    isError: Boolean = false,
    enabled: Boolean = true,
    onPatternCompleted: (List<Int>) -> Unit,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val semantic = VaultThemeExtras.semanticColors
    val selectedNodes = remember { mutableStateListOf<Int>() }
    var currentTouch by remember { mutableStateOf<Offset?>(null) }

    val activeColor = if (isError) semantic.dangerRed else MaterialTheme.colorScheme.primary
    val idleDotColor = MaterialTheme.colorScheme.onSurfaceVariant

    Canvas(
        modifier = modifier
            .size(256.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput

                fun nodeCenter(index: Int, width: Float, height: Float): Offset {
                    val col = index % 3
                    val row = index / 3
                    val cellW = width / 3f
                    val cellH = height / 3f
                    return Offset(cellW * col + cellW / 2f, cellH * row + cellH / 2f)
                }

                fun hitTestNode(point: Offset, width: Float, height: Float): Int? {
                    val hitRadius = (width / 6f) * 0.65f
                    for (idx in 0..8) {
                        val center = nodeCenter(idx, width, height)
                        if (hypot(point.x - center.x, point.y - center.y) <= hitRadius) {
                            return idx
                        }
                    }
                    return null
                }

                detectDragGestures(
                    onDragStart = { offset ->
                        selectedNodes.clear()
                        currentTouch = offset
                        val hit = hitTestNode(offset, size.width.toFloat(), size.height.toFloat())
                        if (hit != null) {
                            selectedNodes.add(hit)
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val pos = change.position
                        currentTouch = pos
                        val hit = hitTestNode(pos, size.width.toFloat(), size.height.toFloat())
                        if (hit != null && !selectedNodes.contains(hit)) {
                            selectedNodes.add(hit)
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        }
                    },
                    onDragEnd = {
                        currentTouch = null
                        if (selectedNodes.isNotEmpty()) {
                            val snapshot = selectedNodes.toList()
                            selectedNodes.clear()
                            onPatternCompleted(snapshot)
                        }
                    },
                    onDragCancel = {
                        currentTouch = null
                        selectedNodes.clear()
                    }
                )
            }
    ) {
        val cellW = size.width / 3f
        val cellH = size.height / 3f
        fun centerOf(index: Int): Offset {
            val col = index % 3
            val row = index / 3
            return Offset(cellW * col + cellW / 2f, cellH * row + cellH / 2f)
        }

        for (i in 0 until selectedNodes.size - 1) {
            drawLine(
                color = activeColor,
                start = centerOf(selectedNodes[i]),
                end = centerOf(selectedNodes[i + 1]),
                strokeWidth = 10f,
                cap = StrokeCap.Round
            )
        }

        val touch = currentTouch
        if (touch != null && selectedNodes.isNotEmpty()) {
            drawLine(
                color = activeColor.copy(alpha = 0.58f),
                start = centerOf(selectedNodes.last()),
                end = touch,
                strokeWidth = 8f,
                cap = StrokeCap.Round
            )
        }

        for (idx in 0..8) {
            val isSelected = selectedNodes.contains(idx)
            val center = centerOf(idx)
            if (isSelected) {
                drawCircle(
                    color = activeColor.copy(alpha = 0.22f),
                    radius = 28.dp.toPx(),
                    center = center
                )
            }
            drawCircle(
                color = if (isSelected) activeColor else idleDotColor,
                radius = if (isSelected) 10.dp.toPx() else 7.dp.toPx(),
                center = center
            )
        }
    }
}
