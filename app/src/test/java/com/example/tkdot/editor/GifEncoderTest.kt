package com.example.tkdot.editor

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GifEncoderTest {
    @Test fun staticGifPreservesCanvasSizesAndTransparentPixels() {
        for (size in CANVAS_SIZES) {
            val pixels = MutableList(size * size) { TRANSPARENT }
            pixels[0] = 0xFF000000.toInt() // Opaque black must not become transparent.
            pixels[1] = 0xFFFFFFFF.toInt()
            pixels[pixels.lastIndex] = 0xFFEF5666.toInt()
            val (bytes, result) = encode(PixelDocument(size, pixels))
            assertEquals("GIF89a", bytes.copyOfRange(0, 6).toString(Charsets.US_ASCII))
            assertEquals(0x3B, bytes.last().toInt())
            assertFalse(result.quantized)
            assertFalse(result.alphaReduced)

            val reader = ImageIO.getImageReadersByFormatName("gif").next()
            try {
                ImageIO.createImageInputStream(ByteArrayInputStream(bytes)).use { stream ->
                    reader.input = stream
                    assertEquals(1, reader.getNumImages(true))
                    val image = reader.read(0)
                    assertEquals(size, image.width)
                    assertEquals(size, image.height)
                    pixels.forEachIndexed { i, expected ->
                        val actual = image.getRGB(i % size, i / size)
                        if (expected == TRANSPARENT) {
                            assertEquals(0, actual ushr 24)
                        } else {
                            assertEquals(expected, actual)
                        }
                    }
                }
            } finally {
                reader.dispose()
            }
        }
    }

    @Test fun preservesAll256ColorsWhenNoTransparencyIsNeeded() {
        val pixels = List(256) { i -> 0xFF000000.toInt() or (i shl 16) or i }
        val (bytes, result) = encode(PixelDocument(16, pixels))
        val image = ImageIO.read(ByteArrayInputStream(bytes))
        assertFalse(result.quantized)
        pixels.forEachIndexed { i, expected ->
            assertEquals(expected, image.getRGB(i % 16, i / 16))
        }
    }

    @Test fun preserves255ColorsAlongsideTransparency() {
        val pixels = List(256) { i -> if (i == 0) TRANSPARENT else 0xFF000000.toInt() or (i shl 8) or i }
        val (bytes, result) = encode(PixelDocument(16, pixels))
        val image = ImageIO.read(ByteArrayInputStream(bytes))
        assertFalse(result.quantized)
        assertEquals(0, image.getRGB(0, 0) ushr 24)
        pixels.drop(1).forEachIndexed { index, expected ->
            val i = index + 1
            assertEquals(expected, image.getRGB(i % 16, i / 16))
        }
    }

    @Test fun excessiveColorsAreReducedButTransparencyRemains() {
        val pixels = List(32 * 32) { i ->
            if (i == 0) TRANSPARENT else 0xFF000000.toInt() or (i * 4093 and 0xFFFFFF)
        }
        val (bytes, result) = encode(PixelDocument(32, pixels))
        assertTrue(result.quantized)
        val image = ImageIO.read(ByteArrayInputStream(bytes))
        assertEquals(0, image.getRGB(0, 0) ushr 24)
        val colors = image.getRGB(0, 0, 32, 32, null, 0, 32)
        assertTrue(colors.drop(1).all { it ushr 24 == 255 })
        assertTrue(colors.toSet().size <= 256)
    }

    @Test fun partialAlphaConvertsAt128AndIsReported() {
        val pixels = MutableList(64) { TRANSPARENT }
        pixels[0] = 0x7FFF0000
        pixels[1] = 0x80FF0000.toInt()
        val (bytes, result) = encode(PixelDocument(8, pixels))
        val image = ImageIO.read(ByteArrayInputStream(bytes))
        assertTrue(result.alphaReduced)
        assertEquals(0, image.getRGB(0, 0) ushr 24)
        assertEquals(0xFFFF0000.toInt(), image.getRGB(1, 0))
    }

    @Test fun fullyTransparentAndSingleColorImagesDecode() {
        val blank = PixelDocument.blank(64)
        val solid = PixelDocument(64, List(4096) { 0xFF73DFC1.toInt() })
        for (document in listOf(blank, solid)) {
            val (bytes, result) = encode(document)
            assertFalse(result.quantized)
            val image = ImageIO.read(ByteArrayInputStream(bytes))
            val pixels = image.getRGB(0, 0, 64, 64, null, 0, 64)
            assertTrue(pixels.all { argb ->
                if (document == blank) argb ushr 24 == 0 else argb == 0xFF73DFC1.toInt()
            })
        }
    }

    private fun encode(document: PixelDocument): Pair<ByteArray, GifEncoder.Result> {
        val output = ByteArrayOutputStream()
        val result = GifEncoder.write(document, output)
        return output.toByteArray() to result
    }
}
