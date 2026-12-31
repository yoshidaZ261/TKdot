package com.example.tkdot.editor

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel

enum class EditorTool(val label: String) {
    PEN("ペン"), ERASER("消しゴム"), FILL("塗りつぶし"), PICK("スポイト"),
    SELECT("範囲選択"), PASTE("貼り付け"), PAN("移動"),
}

val DEFAULT_PALETTE = listOf(
    0xFF151B25, 0xFFFFFFFF, 0xFF9DAAB6, 0xFF536579,
    0xFFEF5666, 0xFFFF9C54, 0xFFF8D568, 0xFF9EDB59,
    0xFF40C997, 0xFF47BDD6, 0xFF4B82E3, 0xFF8C70D7,
    0xFFD887D1, 0xFF915D4E, 0xFFF3BFA2, 0xFF305044,
).map { it.toInt() }

class EditorViewModel(application: Application) : AndroidViewModel(application) {
    private val preferences = application.getSharedPreferences("editor", Application.MODE_PRIVATE)
    private val engine = PixelEditor(
        DocumentCodec.decode(preferences.getString("document", null)) ?: PixelDocument.blank()
    )

    var document by mutableStateOf(engine.document)
        private set
    var canUndo by mutableStateOf(engine.canUndo)
        private set
    var canRedo by mutableStateOf(engine.canRedo)
        private set
    var clipboard by mutableStateOf<PixelClipboard?>(null)
        private set
    var selection by mutableStateOf<CellRect?>(null)
        private set
    var tool by mutableStateOf(EditorTool.PEN)
        private set
    var color by mutableStateOf(preferences.getInt("color", DEFAULT_PALETTE.first()))
        private set
    private val customPalette = preferences.getString("custom_palette", "").orEmpty()
        .split(',')
        .mapNotNull { it.toIntOrNull() }
        .distinct()
        .filterNot { it in DEFAULT_PALETTE }
        .takeLast(8)

    var palette by mutableStateOf(DEFAULT_PALETTE + customPalette)
        private set

    fun chooseTool(value: EditorTool) {
        if (value == EditorTool.PASTE && clipboard == null) return
        if (value != EditorTool.SELECT && value != EditorTool.PAN) selection = null
        tool = value
    }

    fun chooseColor(argb: Int, rememberInPalette: Boolean = false) {
        color = argb
        if (rememberInPalette && argb !in palette) {
            palette = DEFAULT_PALETTE + (palette.drop(DEFAULT_PALETTE.size) + argb).takeLast(8)
        }
        preferences.edit()
            .putInt("color", color)
            .putString("custom_palette", palette.drop(DEFAULT_PALETTE.size).joinToString(","))
            .apply()
        tool = EditorTool.PEN
        selection = null
    }

    fun paint(from: Cell, to: Cell, erase: Boolean) {
        engine.drawLine(from, to, if (erase) TRANSPARENT else color)
        publish()
    }

    fun finishStroke() {
        engine.endStroke()
        publish(save = true)
    }

    fun select(start: Cell, end: Cell) {
        selection = CellRect.between(start, end)
    }

    fun copy() {
        engine.copy(selection)
        clipboard = engine.clipboard
    }

    fun paste(cell: Cell) {
        engine.paste(cell)
        publish(save = true)
    }

    fun fill(cell: Cell) {
        engine.fill(cell, color)
        publish(save = true)
    }

    fun pick(cell: Cell) {
        chooseColor(document[cell], rememberInPalette = true)
    }

    fun resize(size: Int) {
        engine.resize(size)
        selection = null
        publish(save = true)
    }

    fun undo() {
        engine.undo()
        selection = null
        publish(save = true)
    }

    fun redo() {
        engine.redo()
        selection = null
        publish(save = true)
    }

    fun clear() {
        engine.clear()
        selection = null
        publish(save = true)
    }

    private fun publish(save: Boolean = false) {
        document = engine.document
        canUndo = engine.canUndo
        canRedo = engine.canRedo
        if (save) {
            preferences.edit().putString("document", DocumentCodec.encode(document)).apply()
        }
    }
}
