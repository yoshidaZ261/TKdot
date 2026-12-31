package com.example.tkdot.editor

/** Compact, versioned local representation. Corrupt or unsupported data is ignored. */
object DocumentCodec {
    fun encode(document: PixelDocument): String = buildString {
        append("1:")
        append(document.size)
        append(':')
        document.pixels.forEach { append(it.toUInt().toString(16).padStart(8, '0')) }
    }

    fun decode(encoded: String?): PixelDocument? = runCatching {
        val parts = requireNotNull(encoded).split(':', limit = 3)
        require(parts.size == 3 && parts[0] == "1")
        val size = parts[1].toInt()
        require(size in CANVAS_SIZES && parts[2].length == size * size * 8)
        val pixels = parts[2].chunked(8).map { it.toUInt(16).toInt() }
        PixelDocument(size, pixels)
    }.getOrNull()
}
