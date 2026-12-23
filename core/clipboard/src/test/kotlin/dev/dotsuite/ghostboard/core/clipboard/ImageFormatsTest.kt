package dev.dotsuite.ghostboard.core.clipboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageFormatsTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
    private fun ascii(text: String, padTo: Int = 32) = text.toByteArray(Charsets.US_ASCII).copyOf(padTo)

    @Test
    fun recognisesCommonFormatsByTheirBytes() {
        assertEquals("image/png", ImageFormats.sniff(bytes(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0)))
        assertEquals("image/jpeg", ImageFormats.sniff(bytes(0xFF, 0xD8, 0xFF, 0xE0, 0, 0)))
        assertEquals("image/gif", ImageFormats.sniff(ascii("GIF89a")))
        assertEquals("image/webp", ImageFormats.sniff(ascii("RIFF\u0000\u0000\u0000\u0000WEBPVP8 ")))
        assertEquals("image/bmp", ImageFormats.sniff(ascii("BM")))
        assertEquals("image/heic", ImageFormats.sniff(ascii("\u0000\u0000\u0000\u0018ftypheic")))
        assertEquals("image/heic", ImageFormats.sniff(ascii("\u0000\u0000\u0000\u0018ftypmif1")))
        assertEquals("image/avif", ImageFormats.sniff(ascii("\u0000\u0000\u0000\u0018ftypavif")))
    }

    @Test
    fun rejectsEverythingElse() {
        assertNull(ImageFormats.sniff(ByteArray(0)))
        assertNull(ImageFormats.sniff(bytes(0x89, 0x50)))
        assertNull(ImageFormats.sniff(ascii("%PDF-1.7")))
        assertNull(ImageFormats.sniff(ascii("RIFF\u0000\u0000\u0000\u0000WAVEfmt ")))
        // An MP4 video shares the ftyp box with HEIF but not the brand.
        assertNull(ImageFormats.sniff(ascii("\u0000\u0000\u0000\u0018ftypisom")))
        assertNull(ImageFormats.sniff(ascii("hello, world")))
    }

    @Test
    fun extensionsMatchTheTypes() {
        assertEquals("png", ImageFormats.extension("image/png"))
        assertEquals("jpg", ImageFormats.extension("image/jpeg"))
        assertEquals("gif", ImageFormats.extension("image/gif"))
        assertEquals("webp", ImageFormats.extension("image/webp"))
        assertEquals("heic", ImageFormats.extension("image/heic"))
    }
}
