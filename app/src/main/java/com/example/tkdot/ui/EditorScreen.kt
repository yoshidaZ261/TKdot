package com.example.tkdot.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.tkdot.editor.CANVAS_SIZES
import com.example.tkdot.editor.EditorTool
import com.example.tkdot.editor.EditorViewModel
import com.example.tkdot.editor.GifEncoder
import com.example.tkdot.editor.PixelDocument
import com.example.tkdot.editor.TRANSPARENT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun EditorScreen(editor: EditorViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbars = remember { SnackbarHostState() }
    var exportSnapshot by remember { mutableStateOf<PixelDocument?>(null) }
    val exportGif = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/gif")) { uri ->
        val snapshot = exportSnapshot ?: editor.document
        exportSnapshot = null
        if (uri != null) scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    requireNotNull(context.contentResolver.openOutputStream(uri, "w")).use { output ->
                        GifEncoder.write(snapshot, output)
                    }
                }
            }
            val message = result.fold(
                onSuccess = { gif ->
                    when {
                        gif.quantized && gif.alphaReduced -> "GIFを保存しました（減色・半透明を変換）"
                        gif.quantized -> "GIFを保存しました（256色に減色）"
                        gif.alphaReduced -> "GIFを保存しました（半透明を変換）"
                        else -> "GIFを保存しました"
                    }
                },
                onFailure = { "GIFの保存に失敗しました" },
            )
            snackbars.showSnackbar(message)
        }
    }

    var zoom by remember(editor.document.size) { mutableIntStateOf(1) }
    var pan by remember(editor.document.size) { mutableStateOf(Offset.Zero) }
    var showGrid by remember { mutableStateOf(false) }
    var customColorDialog by remember { mutableStateOf(false) }
    var clearDialog by remember { mutableStateOf(false) }
    var resizeTo by remember { mutableStateOf<Int?>(null) }

    val changeZoom: (Int) -> Unit = { newZoom ->
        zoom = newZoom.coerceIn(1, 8)
        pan = Offset.Zero
    }
    val copy: () -> Unit = {
        editor.copy()
        val clipboard = editor.clipboard
        if (clipboard != null) {
            scope.launch {
                snackbars.showSnackbar("${clipboard.width}×${clipboard.height} をコピーしました")
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbars) },
    ) { insets ->
        Column(
            modifier = Modifier.fillMaxSize().padding(insets).padding(horizontal = 12.dp),
        ) {
            Header(
                size = editor.document.size,
                onSizeSelected = { target ->
                    if (target < editor.document.size) resizeTo = target else editor.resize(target)
                },
                onExport = {
                    exportSnapshot = editor.document
                    exportGif.launch("TKdot-${editor.document.size}x${editor.document.size}.gif")
                },
            )

            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                if (maxWidth > 600.dp && maxHeight < 600.dp) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            CanvasWorkspace(editor, zoom, pan, { pan = it }, showGrid, Modifier.weight(1f))
                            CanvasStatus(editor, zoom, changeZoom, showGrid) { showGrid = !showGrid }
                        }
                        Column(
                            Modifier.weight(0.85f).fillMaxHeight().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            EditActions(editor, copy, { clearDialog = true })
                            ToolBar(editor)
                            Palette(editor) { customColorDialog = true }
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        EditActions(editor, copy, { clearDialog = true })
                        CanvasWorkspace(
                            editor, zoom, pan, { pan = it }, showGrid,
                            Modifier.weight(1f).fillMaxWidth(),
                        )
                        CanvasStatus(editor, zoom, changeZoom, showGrid) { showGrid = !showGrid }
                        ToolBar(editor)
                        Palette(editor) { customColorDialog = true }
                    }
                }
            }
        }
    }

    if (customColorDialog) {
        CustomColorDialog(
            color = editor.color,
            onDismiss = { customColorDialog = false },
            onConfirm = {
                editor.chooseColor(it, rememberInPalette = true)
                customColorDialog = false
            },
        )
    }

    if (clearDialog) {
        AlertDialog(
            onDismissRequest = { clearDialog = false },
            title = { Text("キャンバスを消去しますか？") },
            text = { Text("元に戻す操作で復元できます。") },
            confirmButton = {
                TextButton(onClick = { editor.clear(); clearDialog = false }) { Text("消去") }
            },
            dismissButton = {
                TextButton(onClick = { clearDialog = false }) { Text("キャンセル") }
            },
        )
    }

    resizeTo?.let { target ->
        AlertDialog(
            onDismissRequest = { resizeTo = null },
            title = { Text("${target}×${target} に縮小しますか？") },
            text = { Text("左上の絵はそのまま残り、範囲外のドットは切り取られます。元に戻す操作で復元できます。") },
            confirmButton = {
                TextButton(onClick = { editor.resize(target); resizeTo = null }) { Text("縮小") }
            },
            dismissButton = {
                TextButton(onClick = { resizeTo = null }) { Text("キャンセル") }
            },
        )
    }
}

@Composable
private fun Header(size: Int, onSizeSelected: (Int) -> Unit, onExport: () -> Unit) {
    var showSizeMenu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "TKdot",
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.ExtraBold,
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        Box {
            OutlinedButton(onClick = { showSizeMenu = true }) { Text("${size}×${size} ▾") }
            DropdownMenu(expanded = showSizeMenu, onDismissRequest = { showSizeMenu = false }) {
                CANVAS_SIZES.forEach { option ->
                    DropdownMenuItem(
                        text = { Text("${option}×${option}" + if (option == size) " ✓" else "") },
                        onClick = {
                            showSizeMenu = false
                            if (option != size) onSizeSelected(option)
                        },
                    )
                }
            }
        }
        Button(onClick = onExport) { Text("GIF保存") }
    }
}

@Composable
private fun EditActions(editor: EditorViewModel, onCopy: () -> Unit, onClear: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val padding = PaddingValues(horizontal = 2.dp, vertical = 8.dp)
        OutlinedButton(
            onClick = editor::undo, enabled = editor.canUndo,
            modifier = Modifier.weight(1f), contentPadding = padding,
        ) { Text("↶ 戻す", maxLines = 1) }
        OutlinedButton(
            onClick = editor::redo, enabled = editor.canRedo,
            modifier = Modifier.weight(1f), contentPadding = padding,
        ) { Text("↷ 進む", maxLines = 1) }
        OutlinedButton(
            onClick = onCopy, modifier = Modifier.weight(1f), contentPadding = padding,
        ) { Text("コピー", maxLines = 1) }
        OutlinedButton(
            enabled = editor.clipboard != null,
            onClick = { editor.chooseTool(EditorTool.PASTE) },
            modifier = Modifier.weight(1f), contentPadding = padding,
        ) { Text("貼付", maxLines = 1) }
        TextButton(
            onClick = onClear, modifier = Modifier.weight(0.8f), contentPadding = padding,
        ) { Text("消去", maxLines = 1) }
    }
}

@Composable
private fun CanvasWorkspace(
    editor: EditorViewModel,
    zoom: Int,
    pan: Offset,
    onPan: (Offset) -> Unit,
    showGrid: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .padding(vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF0C1118))
            .border(1.dp, Color(0xFF314453), RoundedCornerShape(12.dp))
            .clipToBounds(),
    ) {
        PixelCanvas(editor, zoom, pan, onPan, showGrid, Modifier.fillMaxSize())
    }
}

@Composable
private fun CanvasStatus(
    editor: EditorViewModel,
    zoom: Int,
    onZoom: (Int) -> Unit,
    showGrid: Boolean,
    onGrid: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = { onZoom(zoom - 1) }, enabled = zoom > 1) { Text("−") }
            Text("${zoom}×", fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { onZoom(zoom + 1) }, enabled = zoom < 8) { Text("＋") }
            TextButton(onClick = { onZoom(1) }) { Text("全体") }
            FilterChip(selected = showGrid, onClick = onGrid, label = { Text("グリッド") })
        }
        val selection = editor.selection
        val description = when (editor.tool) {
            EditorTool.SELECT -> if (selection == null) "ドラッグして範囲選択" else "${selection.width}×${selection.height} を選択中"
            EditorTool.PASTE -> "貼り付け先の左上をタップ"
            EditorTool.PAN -> "ドラッグしてキャンバスを移動"
            EditorTool.PICK -> "ドットをタップして色を取得"
            EditorTool.FILL -> "同じ色でつながる領域をタップ"
            EditorTool.PEN -> "タップまたはドラッグで描画"
            EditorTool.ERASER -> "タップまたはドラッグで消去"
        }
        Text(
            description,
            modifier = Modifier.padding(start = 6.dp, bottom = 2.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ToolBar(editor: EditorViewModel) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(
            EditorTool.PEN, EditorTool.ERASER, EditorTool.SELECT, EditorTool.PAN,
            EditorTool.FILL, EditorTool.PICK, EditorTool.PASTE,
        ).forEach { tool ->
            FilterChip(
                selected = editor.tool == tool,
                onClick = { editor.chooseTool(tool) },
                enabled = tool != EditorTool.PASTE || editor.clipboard != null,
                label = { Text(tool.label) },
            )
        }
    }
}

private fun colorHex(color: Int): String {
    val hex = color.toUInt().toString(16).uppercase().padStart(8, '0')
    return "#" + if (hex.startsWith("FF")) hex.substring(2) else hex
}

@Composable
private fun Palette(editor: EditorViewModel, onCustom: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp, top = 4.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("パレット", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(colorHex(editor.color), style = MaterialTheme.typography.labelMedium)
            TextButton(onClick = onCustom) { Text("＋ 色を追加") }
        }
        // Two stagger-free rows; horizontal scrolling keeps every swatch touch-sized.
        val colors = listOf(TRANSPARENT) + editor.palette
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            colors.chunked(2).forEach { pair ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    pair.forEach { argb ->
                        Swatch(argb, editor.color == argb) { editor.chooseColor(argb) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Swatch(argb: Int, active: Boolean, onSelect: () -> Unit) {
    val shape = RoundedCornerShape(7.dp)
    val outline = if (active) MaterialTheme.colorScheme.primary else Color(0xFF3B4B57)
    Box(
        modifier = Modifier.size(48.dp)
            .clip(shape)
            .border(if (active) 3.dp else 1.dp, outline, shape)
            .clickable(onClick = onSelect)
            .semantics {
                contentDescription = if (argb == TRANSPARENT) "透明色" else colorHex(argb)
                selected = active
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val tile = size.width / 4
            for (x in 0..3) for (y in 0..3) {
                drawRect(
                    if ((x + y) % 2 == 0) Color(0xFFD7DFE3) else Color(0xFFABB9C0),
                    Offset(x * tile, y * tile),
                    Size(tile + 0.5f, tile + 0.5f),
                )
            }
            if (argb != TRANSPARENT) drawRect(Color(argb))
        }
        if (active) {
            Text("✓", fontWeight = FontWeight.Bold, color = Color.White,
                modifier = Modifier.background(Color(0xAA111820), RoundedCornerShape(4.dp)).padding(horizontal = 3.dp))
        }
    }
}

@Composable
private fun CustomColorDialog(color: Int, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    var input by remember { mutableStateOf(colorHex(color)) }
    val raw = input.trim().removePrefix("#")
    val value = raw.takeIf { (it.length == 6 || it.length == 8) && it.all { c -> c in "0123456789abcdefABCDEF" } }
        ?.toLongOrNull(16)?.let {
        if (raw.length == 6) (it or 0xFF000000L).toInt() else it.toInt()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("カラーを追加") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("HEX (#RRGGBB / #AARRGGBB)") },
                    singleLine = true,
                    isError = value == null,
                )
                if (value != null) {
                    Swatch(value, false) {}
                    Text("色のプレビュー", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(enabled = value != null, onClick = { value?.let(onConfirm) }) { Text("追加") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("キャンセル") } },
    )
}
