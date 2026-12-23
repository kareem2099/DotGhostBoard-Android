package dev.dotsuite.ghostboard.core.clipboard

/**
 * Recognises the image formats worth keeping from their first bytes, so what's stored is what
 * the file really is, whatever type the app that copied it claimed.
 */
object ImageFormats {
    /** Larger images aren't kept: they would crowd out everything else. */
    const val MAX_IMAGE_BYTES = 10 * 1024 * 1024

    private val HEIF_BRANDS = setOf("heic", "heix", "hevc", "hevx", "heim", "heis", "mif1", "msf1", "avif")

    /** The MIME type of [bytes], or null if they aren't a supported image. */
    fun sniff(bytes: ByteArray): String? = when {
        bytes.startsWith(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> "image/png"
        bytes.startsWith(0xFF, 0xD8, 0xFF) -> "image/jpeg"
        bytes.startsWith('G', 'I', 'F', '8') -> "image/gif"
        bytes.startsWith('R', 'I', 'F', 'F') && bytes.hasAscii(8, "WEBP") -> "image/webp"
        bytes.startsWith('B', 'M') && bytes.size > 26 -> "image/bmp"
        bytes.hasAscii(4, "ftyp") && bytes.size >= 12 -> heif(bytes.ascii(8, 4))
        else -> null
    }

    /** The file extension for a type [sniff] returned. */
    fun extension(mimeType: String): String = when (mimeType) {
        "image/png" -> "png"
        "image/jpeg" -> "jpg"
        "image/gif" -> "gif"
        "image/webp" -> "webp"
        "image/bmp" -> "bmp"
        "image/avif" -> "avif"
        else -> "heic"
    }

    private fun heif(brand: String): String? = when (brand) {
        "avif" -> "image/avif"
        in HEIF_BRANDS -> "image/heic"
        else -> null
    }

    private fun ByteArray.startsWith(vararg prefix: Int): Boolean =
        size >= prefix.size && prefix.indices.all { (this[it].toInt() and 0xFF) == prefix[it] }

    private fun ByteArray.startsWith(vararg prefix: Char): Boolean = startsWith(*prefix.map { it.code }.toIntArray())

    private fun ByteArray.hasAscii(offset: Int, text: String): Boolean =
        size >= offset + text.length && ascii(offset, text.length) == text

    private fun ByteArray.ascii(offset: Int, length: Int): String =
        String(this, offset, length, Charsets.US_ASCII)
}
