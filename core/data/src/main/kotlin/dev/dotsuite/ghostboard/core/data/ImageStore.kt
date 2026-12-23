package dev.dotsuite.ghostboard.core.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.AtomicFile
import dev.dotsuite.ghostboard.core.clipboard.ImageFormats
import dev.dotsuite.ghostboard.core.crypto.AuthenticationFailedException
import dev.dotsuite.ghostboard.core.crypto.SealedBox
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** A saved image, as shown while unlocked. [thumbnail] is a small WebP picture of it. */
class SavedImage internal constructor(
    val id: String,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val pinned: Boolean,
    val createdAtMs: Long,
    val thumbnail: ByteArray,
    internal val digest: String,
) {
    internal fun withPinned(pinned: Boolean) =
        SavedImage(id, mimeType, width, height, pinned, createdAtMs, thumbnail, digest)
}

/** Whether [LockManager.storeImage] kept an image, and if not, why. */
enum class ImageResult { SAVED, ALREADY_SAVED, NOT_AN_IMAGE, TOO_LARGE, NOT_READY }

/** An image checked and ready to store: its type, size and a thumbnail. */
internal class PreparedImage(
    val bytes: ByteArray,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val thumbnail: ByteArray,
    val digest: String,
) {
    companion object {
        private const val THUMBNAIL_PX = 256
        private const val THUMBNAIL_QUALITY = 80

        /** @return null unless [bytes] are an image Android can decode. */
        fun from(bytes: ByteArray): PreparedImage? {
            val mimeType = ImageFormats.sniff(bytes) ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val width = bounds.outWidth
            val height = bounds.outHeight
            if (width <= 0 || height <= 0) return null
            // Decodes at a fraction of the size, so a huge picture never fills the memory.
            var sample = 1
            while (maxOf(width, height) / (sample * 2) >= THUMBNAIL_PX) sample *= 2
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return null
            val scale = THUMBNAIL_PX.toFloat() / maxOf(decoded.width, decoded.height)
            val thumbnail = if (scale < 1f) {
                Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true)
                    .also { decoded.recycle() }
            } else {
                decoded
            }
            val out = ByteArrayOutputStream()
            thumbnail.compress(webp(), THUMBNAIL_QUALITY, out)
            thumbnail.recycle()
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            return PreparedImage(bytes, mimeType, width, height, out.toByteArray(), digest)
        }

        @Suppress("DEPRECATION")
        private fun webp(): Bitmap.CompressFormat =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
    }
}

/**
 * Saved images as files. Each image and its thumbnail are sealed to the capture public key,
 * like the capture queue, so an image can be saved while locked but read only once unlocked,
 * and the files are useless to anyone who copies them. A pin is an empty marker file, so
 * pinning and making room work while locked too.
 *
 * Files are `<id>.img` (the image), `<id>.meta` (its details and thumbnail, written last, so
 * an image without one was never finished) and `<id>.pin`. An id starts with the time saved.
 */
internal class ImageStore(context: Context) {
    private val directory = File(context.noBackupFilesDir, DIRECTORY)

    class Entry(val id: String, val pinned: Boolean)

    @Synchronized
    fun add(image: PreparedImage, publicKey: ByteArray, nowMs: Long): String {
        directory.mkdirs()
        val id = "%016d-%s".format(nowMs, UUID.randomUUID())
        write(file(id, IMAGE), SealedBox.seal(publicKey, image.bytes))
        write(file(id, META), SealedBox.seal(publicKey, encodeMeta(image)))
        makeRoom()
        return id
    }

    /** Newest first. Unfinished images left by a crash are removed. */
    @Synchronized
    fun entries(): List<Entry> {
        val names = directory.list()?.toSet() ?: return emptyList()
        val ids = names.filter { it.endsWith(".$META") }.map { it.removeSuffix(".$META") }.toSet()
        names.filter { it.endsWith(".$IMAGE") && it.removeSuffix(".$IMAGE") !in ids }.forEach { File(directory, it).delete() }
        return ids.sortedDescending().map { Entry(it, "$it.$PIN" in names) }
    }

    fun readMeta(id: String): ByteArray = file(id, META).readBytes()

    fun readImage(id: String): ByteArray = file(id, IMAGE).readBytes()

    @Synchronized
    fun setPinned(id: String, pinned: Boolean) {
        if (!file(id, META).exists()) return
        if (pinned) file(id, PIN).createNewFile() else file(id, PIN).delete()
        if (!pinned) makeRoom()
    }

    @Synchronized
    fun delete(id: String) {
        listOf(META, IMAGE, PIN).forEach { file(id, it).delete() }
    }

    @Synchronized
    fun clear() {
        directory.deleteRecursively()
    }

    /** Removes the oldest unpinned images until there are few enough, small enough in all. */
    private fun makeRoom() {
        val unpinned = entries().filterNot { it.pinned }.reversed().toMutableList()
        var bytes = unpinned.sumOf { file(it.id, IMAGE).length() }
        while (unpinned.isNotEmpty() && (unpinned.size > MAX_UNPINNED || bytes > MAX_UNPINNED_BYTES)) {
            val oldest = unpinned.removeAt(0)
            bytes -= file(oldest.id, IMAGE).length()
            delete(oldest.id)
        }
    }

    private fun file(id: String, kind: String) = File(directory, "$id.$kind")

    private fun write(target: File, bytes: ByteArray) {
        val file = AtomicFile(target)
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (error: IOException) {
            file.failWrite(stream)
            throw error
        }
    }

    companion object {
        const val MAX_UNPINNED = 50
        const val MAX_UNPINNED_BYTES = 150L * 1024 * 1024
        private const val DIRECTORY = "images"
        private const val IMAGE = "img"
        private const val META = "meta"
        private const val PIN = "pin"

        /** `[header length][JSON header][thumbnail]`. */
        fun encodeMeta(image: PreparedImage): ByteArray {
            val header = buildJsonObject {
                put("mime", image.mimeType)
                put("width", image.width)
                put("height", image.height)
                put("digest", image.digest)
            }.toString().toByteArray(Charsets.UTF_8)
            return ByteBuffer.allocate(4 + header.size + image.thumbnail.size)
                .putInt(header.size).put(header).put(image.thumbnail).array()
        }

        fun decodeMeta(id: String, pinned: Boolean, bytes: ByteArray): SavedImage {
            val buffer = ByteBuffer.wrap(bytes)
            val headerSize = buffer.int
            require(headerSize in 0..buffer.remaining()) { "Bad header." }
            val header = ByteArray(headerSize).also { buffer.get(it) }
            val thumbnail = ByteArray(buffer.remaining()).also { buffer.get(it) }
            val root = Json.parseToJsonElement(header.toString(Charsets.UTF_8)).jsonObject
            return SavedImage(
                id = id,
                mimeType = root.getValue("mime").jsonPrimitive.content,
                width = root.getValue("width").jsonPrimitive.int,
                height = root.getValue("height").jsonPrimitive.int,
                pinned = pinned,
                createdAtMs = id.substringBefore('-').toLongOrNull() ?: 0L,
                thumbnail = thumbnail,
                digest = root.getValue("digest").jsonPrimitive.content,
            )
        }
    }
}

/** Saved images for one unlocked session. Holds the key that opens them, until locked. */
class ImageGallery internal constructor(
    private val store: ImageStore,
    private val key: ByteArray,
) {
    private val mutex = Mutex()

    @Volatile
    private var closed = false

    private val _images = MutableStateFlow<List<SavedImage>>(emptyList())

    /** Pinned first, then newest first. */
    val images: StateFlow<List<SavedImage>> = _images.asStateFlow()

    /** Reads every image's details, dropping any that can't be opened and repeats of the same image. */
    internal suspend fun load() = guarded {
        val loaded = mutableListOf<SavedImage>()
        for (entry in store.entries()) {
            val image = readSafely { ImageStore.decodeMeta(entry.id, entry.pinned, SealedBox.open(key, store.readMeta(entry.id))) }
            if (image == null) {
                store.delete(entry.id)
                continue
            }
            // Images saved while locked can repeat one already kept. The newest stays, pinned if either was.
            val earlier = loaded.indexOfFirst { it.digest == image.digest }
            if (earlier >= 0) {
                if (image.pinned && !loaded[earlier].pinned) {
                    store.setPinned(loaded[earlier].id, true)
                    loaded[earlier] = loaded[earlier].withPinned(true)
                }
                store.delete(image.id)
            } else {
                loaded += image
            }
        }
        _images.value = loaded.sortedForDisplay()
    }

    /** @return null only if the gallery was locked meanwhile. An image already kept stays as it is. */
    internal suspend fun add(image: PreparedImage, publicKey: ByteArray, nowMs: Long): ImageResult? {
        var result: ImageResult? = null
        guarded {
            if (_images.value.any { it.digest == image.digest }) {
                result = ImageResult.ALREADY_SAVED
                return@guarded
            }
            val id = store.add(image, publicKey, nowMs)
            val saved = SavedImage(id, image.mimeType, image.width, image.height, false, nowMs, image.thumbnail, image.digest)
            val kept = store.entries().map { it.id }.toSet()
            _images.value = (_images.value + saved).filter { it.id in kept }.sortedForDisplay()
            result = ImageResult.SAVED
        }
        return result
    }

    /** The image itself, or null if it's gone or locked. */
    suspend fun open(id: String): ByteArray? = mutex.withLock {
        if (closed) return null
        withContext(Dispatchers.IO) { readSafely { SealedBox.open(key, store.readImage(id)) } }
    }

    suspend fun setPinned(id: String, pinned: Boolean): Boolean = guarded {
        store.setPinned(id, pinned)
        val kept = store.entries().map { it.id }.toSet()
        _images.value = _images.value.filter { it.id in kept }
            .map { if (it.id == id) it.withPinned(pinned) else it }
            .sortedForDisplay()
    }

    suspend fun delete(id: String): Boolean = guarded {
        store.delete(id)
        _images.value = _images.value.filterNot { it.id == id }
    }

    suspend fun clear(): Boolean = guarded {
        store.clear()
        _images.value = emptyList()
    }

    internal fun close() {
        closed = true
        key.fill(0)
        _images.value = emptyList()
    }

    private fun <T> readSafely(block: () -> T): T? = try {
        block()
    } catch (_: AuthenticationFailedException) {
        null
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: java.nio.BufferUnderflowException) {
        null
    } catch (_: NoSuchElementException) {
        null
    }

    private fun List<SavedImage>.sortedForDisplay() =
        sortedWith(compareByDescending<SavedImage> { it.pinned }.thenByDescending { it.id })

    private suspend fun guarded(block: suspend () -> Unit): Boolean = mutex.withLock {
        if (closed) return false
        withContext(Dispatchers.IO) { block() }
        !closed
    }
}
