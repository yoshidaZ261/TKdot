package com.example.tkdot.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PixelEditorTest {
    private val red = 0xFFFF0000.toInt()
    private val blue = 0xFF0000FF.toInt()

    @Test fun supportedCanvasSizesStartTransparent() {
        CANVAS_SIZES.forEach { size ->
            val image = PixelDocument.blank(size)
            assertEquals(size * size, image.pixels.size)
            assertTrue(image.pixels.all { it == TRANSPARENT })
        }
    }

    @Test fun entireStrokeIsOneUndoItemAndHasNoGaps() {
        val editor = PixelEditor(PixelDocument.blank(8))
        editor.drawLine(Cell(0, 0), Cell(4, 4), red)
        editor.drawLine(Cell(4, 4), Cell(7, 7), red)
        editor.endStroke()
        assertTrue((0..7).all { editor.document[Cell(it, it)] == red })
        editor.undo()
        assertTrue(editor.document.pixels.all { it == TRANSPARENT })
        assertFalse(editor.canUndo)
        editor.redo()
        assertEquals(red, editor.document[Cell(7, 7)])
    }

    @Test fun noopStrokeDoesNotDiscardRedo() {
        val editor = PixelEditor()
        editor.drawLine(Cell(1, 1), Cell(1, 1), red)
        editor.endStroke()
        editor.undo()
        editor.drawLine(Cell(1, 1), Cell(1, 1), TRANSPARENT)
        editor.endStroke()
        assertTrue(editor.canRedo)
        editor.redo()
        assertEquals(red, editor.document[Cell(1, 1)])
    }

    @Test fun newEditClearsRedoAndEraserIsUndoable() {
        val editor = PixelEditor()
        editor.drawLine(Cell(2, 2), Cell(2, 2), red)
        editor.endStroke()
        editor.drawLine(Cell(2, 2), Cell(2, 2), TRANSPARENT)
        editor.endStroke()
        editor.undo()
        assertEquals(red, editor.document[Cell(2, 2)])
        editor.drawLine(Cell(3, 3), Cell(3, 3), blue)
        editor.endStroke()
        assertFalse(editor.canRedo)
    }

    @Test fun cropAndEnlargePreserveOverlapAndUndoRestoresCroppedPixels() {
        val editor = PixelEditor(PixelDocument.blank(16))
        editor.drawLine(Cell(1, 1), Cell(1, 1), red)
        editor.drawLine(Cell(15, 15), Cell(15, 15), blue)
        editor.endStroke()
        editor.resize(8)
        assertEquals(8, editor.document.size)
        assertEquals(red, editor.document[Cell(1, 1)])
        editor.undo()
        assertEquals(16, editor.document.size)
        assertEquals(blue, editor.document[Cell(15, 15)])
        editor.resize(64)
        assertEquals(blue, editor.document[Cell(15, 15)])
        assertEquals(TRANSPARENT, editor.document[Cell(63, 63)])
    }

    @Test fun selectionCopiesAStableSnapshotIncludingTransparencyAndPasteCanBeUndone() {
        val editor = PixelEditor(PixelDocument.blank(8))
        editor.drawLine(Cell(1, 1), Cell(1, 1), red)
        editor.drawLine(Cell(5, 4), Cell(5, 4), blue)
        editor.endStroke()
        editor.copy(CellRect.between(Cell(2, 1), Cell(1, 1)))
        assertEquals(listOf(red, TRANSPARENT), editor.clipboard?.pixels)
        editor.drawLine(Cell(1, 1), Cell(1, 1), blue)
        editor.endStroke()
        editor.paste(Cell(4, 4))
        assertEquals(red, editor.document[Cell(4, 4)])
        assertEquals(TRANSPARENT, editor.document[Cell(5, 4)])
        editor.undo()
        assertEquals(blue, editor.document[Cell(5, 4)])
    }

    @Test fun pasteClipsAtCanvasEdgesAndWholeCanvasCopyWorksAcrossSizes() {
        val editor = PixelEditor(PixelDocument.blank(8))
        editor.drawLine(Cell(0, 0), Cell(7, 0), red)
        editor.endStroke()
        editor.copy()
        assertEquals(8, editor.clipboard?.width)
        editor.resize(16)
        editor.paste(Cell(15, 15))
        assertEquals(red, editor.document[Cell(15, 15)])
    }

    @Test fun fillRespectsFourConnectedBoundaries() {
        val editor = PixelEditor(PixelDocument.blank(8))
        editor.drawLine(Cell(3, 0), Cell(3, 7), blue)
        editor.endStroke()
        editor.fill(Cell(0, 0), red)
        assertEquals(red, editor.document[Cell(2, 7)])
        assertEquals(blue, editor.document[Cell(3, 4)])
        assertEquals(TRANSPARENT, editor.document[Cell(4, 4)])
        editor.undo()
        assertEquals(TRANSPARENT, editor.document[Cell(2, 7)])
        assertEquals(blue, editor.document[Cell(3, 4)])
    }

    @Test fun historyIsBoundedAndClearIsUndoable() {
        val editor = PixelEditor(PixelDocument.blank(8), historyLimit = 2)
        repeat(3) { x ->
            editor.drawLine(Cell(x, 0), Cell(x, 0), red)
            editor.endStroke()
        }
        editor.clear()
        editor.undo()
        assertEquals(red, editor.document[Cell(2, 0)])
        editor.undo()
        assertFalse(editor.canUndo)
        assertEquals(red, editor.document[Cell(1, 0)])
    }

    @Test fun localCodecRoundTripsAndRejectsCorruption() {
        val editor = PixelEditor(PixelDocument.blank(64))
        editor.drawLine(Cell(1, 2), Cell(1, 2), 0x80402010.toInt())
        editor.endStroke()
        assertEquals(editor.document, DocumentCodec.decode(DocumentCodec.encode(editor.document)))
        assertNotNull(DocumentCodec.decode(DocumentCodec.encode(PixelDocument.blank(8))))
        assertNull(DocumentCodec.decode("1:8:invalid"))
        assertNull(DocumentCodec.decode("2:8:"))
        assertNull(DocumentCodec.decode(null))
    }
}
