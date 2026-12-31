package com.example.tkdot.editor

import java.io.ByteArrayOutputStream
import java.io.OutputStream

/**
 * Writes a single-frame GIF89a without Android or external dependencies.
 * GIF stores at most 256 palette entries and supports only binary transparency.
 * The exact RGB values are kept whenever the image fits in the available palette.
 */
object GifEncoder {
    data class Result(val quantized: Boolean, val alphaReduced: Boolean)

    fun write(document: PixelDocument, output: OutputStream): Result {
        val hasTransparency = document.pixels.any { alpha(it) < 128 }
        val alphaReduced = document.pixels.any { alpha(it) in 1..254 }
        val counts = linkedMapOf<Int, Int>()
        document.pixels.forEach { argb ->
            if (alpha(argb) >= 128) {
                val rgb = argb and 0xFFFFFF
                counts[rgb] = (counts[rgb] ?: 0) + 1
            }
        }
        // Reserve palette index 0 for transparency when needed.
        val firstOpaque = if (hasTransparency) 1 else 0
        val maxOpaque = 256 - firstOpaque
        val quantized = counts.size > maxOpaque
        val opaqueColors = if (quantized) {
            counts.entries.sortedByDescending { it.value }.take(maxOpaque).map { it.key }
        } else {
            counts.keys.toList()
        }
        val palette = (if (hasTransparency) listOf(0) else emptyList()) + opaqueColors
        val indicesByRgb = opaqueColors.withIndex().associate { (index, rgb) -> rgb to index + firstOpaque }
        val approximated = mutableMapOf<Int, Int>()
        val indices = IntArray(document.pixels.size) { index ->
            val argb = document.pixels[index]
            if (alpha(argb) < 128) {
                0
            } else {
                val rgb = argb and 0xFFFFFF
                indicesByRgb[rgb] ?: approximated.getOrPut(rgb) {
                    opaqueColors.indices.minBy { colorDistance(rgb, opaqueColors[it]) } + firstOpaque
                }
            }
        }

        // The global color table is padded to a power of two (2–256 entries).
        var tableBits = 1
        while ((1 shl tableBits) < palette.size) tableBits++
        val tableSize = 1 shl tableBits
        output.write("GIF89a".toByteArray(Charsets.US_ASCII))
        output.littleEndian(document.size)
        output.littleEndian(document.size)
        output.write(0x80 or 0x70 or (tableBits - 1))
        output.write(0) // Background color index.
        output.write(0) // Pixel aspect ratio unspecified.
        repeat(tableSize) { index ->
            val rgb = palette.getOrElse(index) { 0 }
            output.write((rgb shr 16) and 0xFF)
            output.write((rgb shr 8) and 0xFF)
            output.write(rgb and 0xFF)
        }

        if (hasTransparency) {
            output.write(byteArrayOf(0x21, 0xF9.toByte(), 4, 1, 0, 0, 0, 0))
        }

        // Image descriptor: one full-size, non-interlaced image at (0, 0).
        output.write(0x2C)
        output.littleEndian(0)
        output.littleEndian(0)
        output.littleEndian(document.size)
        output.littleEndian(document.size)
        output.write(0)
        val minimumCodeSize = maxOf(2, tableBits)
        output.write(minimumCodeSize)
        val compressed = encodeLzw(indices, minimumCodeSize)
        var offset = 0
        while (offset < compressed.size) {
            val length = minOf(255, compressed.size - offset)
            output.write(length)
            output.write(compressed, offset, length)
            offset += length
        }
        output.write(0) // End of image data sub-blocks.
        output.write(0x3B) // GIF trailer.
        return Result(quantized, alphaReduced)
    }

    /**
     * GIF LZW permits frequent Clear codes. Emit literal indices in short runs,
     * resetting the dictionary before a code-width change. For a maximum 64×64
     * canvas this is compact enough and avoids variable-width encoder complexity.
     */
    private fun encodeLzw(indices: IntArray, minimumCodeSize: Int): ByteArray {
        val clear = 1 shl minimumCodeSize
        val end = clear + 1
        val codeWidth = minimumCodeSize + 1
        val maxRun = clear - 2
        val bytes = ByteArrayOutputStream()
        var bits = 0
        var bitCount = 0
        fun code(value: Int) {
            bits = bits or (value shl bitCount)
            bitCount += codeWidth
            while (bitCount >= 8) {
                bytes.write(bits and 0xFF)
                bits = bits ushr 8
                bitCount -= 8
            }
        }
        var offset = 0
        while (offset < indices.size) {
            code(clear)
            val limit = minOf(offset + maxRun, indices.size)
            while (offset < limit) code(indices[offset++])
        }
        code(end)
        if (bitCount > 0) bytes.write(bits and 0xFF)
        return bytes.toByteArray()
    }

    private fun alpha(argb: Int) = argb ushr 24

    private fun colorDistance(a: Int, b: Int): Int {
        val r = ((a shr 16) and 255) - ((b shr 16) and 255)
        val g = ((a shr 8) and 255) - ((b shr 8) and 255)
        val bl = (a and 255) - (b and 255)
        return r * r + g * g + bl * bl
    }

    private fun OutputStream.littleEndian(value: Int) {
        write(value and 0xFF)
        write((value shr 8) and 0xFF)
    }
}
