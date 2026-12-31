package com.example.tkdot.editor

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

const val TRANSPARENT = 0
val CANVAS_SIZES = listOf(8, 16, 32, 64)

data class Cell(val x: Int, val y: Int)

data class CellRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    init {
        require(left <= right && top <= bottom)
    }
    val width: Int get() = right - left + 1
    val height: Int get() = bottom - top + 1

    fun within(size: Int) = left >= 0 && top >= 0 && right < size && bottom < size

    companion object {
        fun between(a: Cell, b: Cell) = CellRect(
            min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y)
        )
    }
}

/** Each pixel is a standard ARGB Int. A zero value represents transparency. */
data class PixelDocument(val size: Int, val pixels: List<Int>) {
    init {
        require(size in CANVAS_SIZES && pixels.size == size * size)
    }

    fun contains(cell: Cell) = cell.x in 0 until size && cell.y in 0 until size
    operator fun get(cell: Cell) = pixels[cell.y * size + cell.x]

    companion object {
        fun blank(size: Int = 16) = PixelDocument(size, List(size * size) { TRANSPARENT })
    }
}

data class PixelClipboard(val width: Int, val height: Int, val pixels: List<Int>) {
    init {
        require(width > 0 && height > 0 && pixels.size == width * height)
    }
}

/**
 * Android-independent editing engine. Each completed gesture, fill, resize or paste
 * is one history item. Snapshots are never mutated in place.
 */
class PixelEditor(initial: PixelDocument = PixelDocument.blank(), private val historyLimit: Int = 100) {
    init {
        require(historyLimit > 0)
    }
    var document: PixelDocument = initial
        private set
    var clipboard: PixelClipboard? = null
        private set
    private val undoStack = ArrayDeque<PixelDocument>()
    private val redoStack = ArrayDeque<PixelDocument>()
    private var strokeStart: PixelDocument? = null

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun beginStroke() {
        if (strokeStart == null) strokeStart = document
    }

    fun drawLine(from: Cell, to: Cell, argb: Int) {
        if (!document.contains(from) || !document.contains(to)) return
        beginStroke()
        val updated = document.pixels.toMutableList()
        // Integer Bresenham line so fast pointer motion cannot leave holes.
        var x = from.x
        var y = from.y
        val dx = abs(to.x - x)
        val dy = -abs(to.y - y)
        val sx = if (x < to.x) 1 else -1
        val sy = if (y < to.y) 1 else -1
        var error = dx + dy
        while (true) {
            updated[y * document.size + x] = argb
            if (x == to.x && y == to.y) break
            val twice = error * 2
            if (twice >= dy) {
                error += dy
                x += sx
            }
            if (twice <= dx) {
                error += dx
                y += sy
            }
        }
        if (updated != document.pixels) document = document.copy(pixels = updated)
    }

    fun endStroke() {
        val previous = strokeStart ?: return
        strokeStart = null
        if (previous != document) record(previous)
    }

    fun undo() {
        endStroke()
        if (!canUndo) return
        redoStack.addLast(document)
        document = undoStack.removeLast()
    }

    fun redo() {
        endStroke()
        if (!canRedo) return
        pushUndo(document)
        document = redoStack.removeLast()
    }

    fun clear() = applyDocument(PixelDocument.blank(document.size))

    /** Preserve the overlapping top-left area; cropped contents can be restored with Undo. */
    fun resize(size: Int) {
        require(size in CANVAS_SIZES)
        if (size == document.size) return
        val overlap = min(size, document.size)
        val updated = MutableList(size * size) { TRANSPARENT }
        for (y in 0 until overlap) {
            for (x in 0 until overlap) updated[y * size + x] = document[Cell(x, y)]
        }
        applyDocument(PixelDocument(size, updated))
    }

    fun copy(rect: CellRect? = null) {
        val area = rect ?: CellRect(0, 0, document.size - 1, document.size - 1)
        if (!area.within(document.size)) return
        clipboard = PixelClipboard(area.width, area.height, List(area.width * area.height) { index ->
            document[Cell(area.left + index % area.width, area.top + index / area.width)]
        })
    }

    /** The tapped cell is the top-left; pixels outside the canvas are clipped. */
    fun paste(at: Cell) {
        val clip = clipboard ?: return
        if (!document.contains(at)) return
        val updated = document.pixels.toMutableList()
        for (y in 0 until min(clip.height, document.size - at.y)) {
            for (x in 0 until min(clip.width, document.size - at.x)) {
                updated[(at.y + y) * document.size + at.x + x] = clip.pixels[y * clip.width + x]
            }
        }
        applyDocument(document.copy(pixels = updated))
    }

    fun fill(start: Cell, argb: Int) {
        if (!document.contains(start)) return
        val target = document[start]
        if (target == argb) return
        val updated = document.pixels.toMutableList()
        val pending = ArrayDeque<Cell>()
        fun enqueue(cell: Cell) {
            if (!document.contains(cell)) return
            val index = cell.y * document.size + cell.x
            if (updated[index] != target) return
            updated[index] = argb
            pending.addLast(cell)
        }
        enqueue(start)
        while (pending.isNotEmpty()) {
            val cell = pending.removeFirst()
            enqueue(Cell(cell.x - 1, cell.y))
            enqueue(Cell(cell.x + 1, cell.y))
            enqueue(Cell(cell.x, cell.y - 1))
            enqueue(Cell(cell.x, cell.y + 1))
        }
        applyDocument(document.copy(pixels = updated))
    }

    private fun applyDocument(next: PixelDocument) {
        endStroke()
        if (next == document) return
        record(document)
        document = next
    }

    private fun record(previous: PixelDocument) {
        pushUndo(previous)
        redoStack.clear()
    }

    private fun pushUndo(previous: PixelDocument) {
        undoStack.addLast(previous)
        if (undoStack.size > historyLimit) undoStack.removeFirst()
    }
}
