package com.example.tkdot.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.example.tkdot.editor.Cell
import com.example.tkdot.editor.EditorTool
import com.example.tkdot.editor.EditorViewModel
import com.example.tkdot.editor.TRANSPARENT
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

private data class Viewport(val origin: Offset, val side: Float, val count: Int) {
    val cellSize get() = side / count

    fun cellAt(point: Offset, clamp: Boolean = false): Cell? {
        val x = floor((point.x - origin.x) / cellSize).toInt()
        val y = floor((point.y - origin.y) / cellSize).toInt()
        if (clamp) return Cell(x.coerceIn(0, count - 1), y.coerceIn(0, count - 1))
        return if (x in 0 until count && y in 0 until count) Cell(x, y) else null
    }

    fun topLeft(cell: Cell) = origin + Offset(cell.x * cellSize, cell.y * cellSize)
}

private fun boardSide(width: Float, height: Float, zoom: Int): Float =
    max(1f, min(width, height) - 12f) * zoom

private fun boundedPan(width: Float, height: Float, zoom: Int, pan: Offset): Offset {
    val side = boardSide(width, height, zoom)
    val xLimit = max(0f, (side - width) / 2)
    val yLimit = max(0f, (side - height) / 2)
    return Offset(pan.x.coerceIn(-xLimit, xLimit), pan.y.coerceIn(-yLimit, yLimit))
}

private fun viewport(width: Float, height: Float, zoom: Int, pan: Offset, count: Int): Viewport {
    val side = boardSide(width, height, zoom)
    val translation = boundedPan(width, height, zoom, pan)
    return Viewport(
        Offset((width - side) / 2, (height - side) / 2) + translation, side, count
    )
}

@Composable
fun PixelCanvas(
    editor: EditorViewModel,
    zoom: Int,
    pan: Offset,
    onPan: (Offset) -> Unit,
    showGrid: Boolean,
    modifier: Modifier = Modifier,
) {
    val document = editor.document
    val tool = editor.tool
    // The pointer coroutine intentionally survives pixel and pan updates during a gesture.
    // Start each gesture with the latest transform via rememberUpdatedState.
    val latestPan = androidx.compose.runtime.rememberUpdatedState(pan)
    val latestOnPan = androidx.compose.runtime.rememberUpdatedState(onPan)

    Canvas(
        modifier = modifier
            .semantics { contentDescription = "${document.size}×${document.size} ドット絵キャンバス" }
            .pointerInput(editor, document.size, tool, zoom) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val width = size.width.toFloat()
                    val height = size.height.toFloat()
                    val startPan = latestPan.value
                    val board = viewport(width, height, zoom, startPan, document.size)
                    val initial = board.cellAt(down.position)
                    var last = initial
                    val painting = tool == EditorTool.PEN || tool == EditorTool.ERASER
                    if (initial == null && tool != EditorTool.PAN) return@awaitEachGesture
                    down.consume()

                    try {
                        if (initial != null) {
                            when (tool) {
                                EditorTool.PEN, EditorTool.ERASER ->
                                    editor.paint(initial, initial, tool == EditorTool.ERASER)
                                EditorTool.SELECT -> editor.select(initial, initial)
                                EditorTool.PASTE -> editor.paste(initial)
                                EditorTool.FILL -> editor.fill(initial)
                                EditorTool.PICK -> editor.pick(initial)
                                EditorTool.PAN -> Unit
                            }
                        }
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (event.changes.count { it.pressed } > 1) break
                            val current = board.cellAt(change.position, clamp = tool == EditorTool.SELECT)
                            when {
                                painting -> {
                                    if (current != null) {
                                        editor.paint(last ?: current, current, tool == EditorTool.ERASER)
                                    }
                                    last = current
                                }
                                tool == EditorTool.SELECT && initial != null && current != null ->
                                    editor.select(initial, current)
                                tool == EditorTool.PAN -> latestOnPan.value(
                                    boundedPan(width, height, zoom, startPan + change.position - down.position)
                                )
                            }
                            change.consume()
                            if (!change.pressed) break
                        }
                    } finally {
                        if (painting) editor.finishStroke()
                    }
                }
            },
    ) {
        val board = viewport(size.width, size.height, zoom, pan, document.size)
        val tile = board.cellSize
        drawRect(Color(0xFF0C1118))
        // Draw only visible cells at high zoom.
        val minX = floor(-board.origin.x / tile).toInt().coerceIn(0, document.size - 1)
        val minY = floor(-board.origin.y / tile).toInt().coerceIn(0, document.size - 1)
        val maxX = floor((size.width - board.origin.x) / tile).toInt().coerceIn(0, document.size - 1)
        val maxY = floor((size.height - board.origin.y) / tile).toInt().coerceIn(0, document.size - 1)
        for (y in minY..maxY) {
            for (x in minX..maxX) {
                val cell = Cell(x, y)
                val topLeft = board.topLeft(cell)
                val argb = document[cell]
                // White is a display background only; transparent pixels stay transparent in the document.
                drawRect(Color.White, topLeft, Size(tile + 0.5f, tile + 0.5f))
                if (argb != TRANSPARENT) {
                    drawRect(Color(argb), topLeft, Size(tile + 0.5f, tile + 0.5f))
                }
            }
        }
        if (showGrid) {
            val gridColor = Color(0x30111820)
            for (i in 0..document.size) {
                val distance = i * tile
                drawLine(
                    gridColor,
                    board.origin + Offset(distance, 0f),
                    board.origin + Offset(distance, board.side),
                    strokeWidth = 1f,
                )
                drawLine(
                    gridColor,
                    board.origin + Offset(0f, distance),
                    board.origin + Offset(board.side, distance),
                    strokeWidth = 1f,
                )
            }
        }
        val selection = editor.selection
        if (selection != null) {
            val topLeft = board.topLeft(Cell(selection.left, selection.top))
            val rectSize = Size(selection.width * tile, selection.height * tile)
            drawRect(Color(0x4073DFC1), topLeft, rectSize)
            drawRect(Color(0xFF0A382C), topLeft, rectSize, style = Stroke(width = 5f))
            drawRect(Color(0xFF73DFC1), topLeft, rectSize, style = Stroke(width = 2f))
        }
    }
}
