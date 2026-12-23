package dev.dotsuite.ghostboard.core.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImageStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val directory = File(context.noBackupFilesDir, "images")
    private var now = 1_000_000L
    private lateinit var manager: LockManager

    @Before
    fun setUp() {
        LockManager.wipeForTest(context)
        manager = LockManager(context, clock = { now++ })
    }

    @After
    fun tearDown() {
        manager.lock()
        LockManager.wipeForTest(context)
    }

    /** A real PNG, its pixels marked by [seed] so each one is different. */
    private fun png(seed: Int, width: Int = 40, height: Int = 30): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(seed % 256, (seed * 7) % 256, (seed * 13) % 256))
        bitmap.setPixel(0, 0, Color.rgb(seed / 256 % 256, 1, 2))
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }

    private suspend fun unlocked() {
        manager.setUp(PASSWORD)
        manager.confirmRecoveryKit(manager.newRecoveryKit())
    }

    private fun gallery() = checkNotNull(manager.images.value)

    @Test
    fun imagesAreEncryptedOnDiskAndOpenWhileUnlocked() = runBlocking<Unit> {
        unlocked()
        val image = png(1)
        assertEquals(ImageResult.SAVED, manager.storeImage(image))

        val saved = gallery().images.value.single()
        assertEquals("image/png", saved.mimeType)
        assertEquals(40, saved.width)
        assertEquals(30, saved.height)
        assertTrue(saved.thumbnail.isNotEmpty())
        assertArrayEquals(image, gallery().open(saved.id))

        // No file holds the PNG's bytes or its signature.
        val files = directory.listFiles().orEmpty()
        assertEquals(2, files.size)
        files.forEach { file ->
            val text = file.readBytes().toString(Charsets.ISO_8859_1)
            assertFalse(file.name, text.contains("PNG"))
            assertFalse(file.name, text.contains("image/png"))
        }
    }

    @Test
    fun imagesSavedWhileLockedAppearAfterUnlockWithoutRepeats() = runBlocking<Unit> {
        unlocked()
        manager.lock()
        assertNull(manager.images.value)
        assertEquals(ImageResult.SAVED, manager.storeImage(png(2)))
        assertEquals(ImageResult.SAVED, manager.storeImage(png(3)))
        // Locked, it can't tell this is the same image, so it's stored twice.
        assertEquals(ImageResult.SAVED, manager.storeImage(png(2)))

        assertEquals(UnlockResult.Success, manager.unlockWithPassword(PASSWORD))
        val images = gallery().images.value
        assertEquals(2, images.size)
        assertArrayEquals(png(2), gallery().open(images.first().id))
        // Unlocked, a repeat is noticed and nothing new is stored.
        assertEquals(ImageResult.ALREADY_SAVED, manager.storeImage(png(3)))
        assertEquals(2, gallery().images.value.size)
    }

    @Test
    fun nothingIsSavedBeforeTheFirstUnlockOrIfItIsNotAnImage() = runBlocking<Unit> {
        assertEquals(ImageResult.NOT_READY, manager.storeImage(png(4)))
        unlocked()
        assertEquals(ImageResult.NOT_AN_IMAGE, manager.storeImage("not an image".toByteArray()))
        assertEquals(ImageResult.TOO_LARGE, manager.storeImage(ByteArray(LockManager.MAX_IMAGE_BYTES + 1)))
        assertEquals(0, gallery().images.value.size)
    }

    @Test
    fun pinnedImagesComeFirstAndSurviveTheLimit() = runBlocking<Unit> {
        unlocked()
        manager.storeImage(png(100))
        val first = gallery().images.value.single().id
        assertTrue(gallery().setPinned(first, true))
        repeat(ImageStore.MAX_UNPINNED + 3) { manager.storeImage(png(200 + it)) }

        val images = gallery().images.value
        assertEquals(ImageStore.MAX_UNPINNED + 1, images.size)
        assertEquals(first, images.first().id)
        assertTrue(images.first().pinned)

        // The pin lasts after locking, and unpinning lets the limit apply to it again.
        manager.lock()
        assertEquals(UnlockResult.Success, manager.unlockWithPassword(PASSWORD))
        assertTrue(gallery().images.value.first().pinned)
        assertTrue(gallery().setPinned(first, false))
        assertEquals(ImageStore.MAX_UNPINNED, gallery().images.value.size)
        assertFalse(gallery().images.value.any { it.id == first })
    }

    @Test
    fun deleteAndClearRemoveTheFiles() = runBlocking<Unit> {
        unlocked()
        manager.storeImage(png(5))
        manager.storeImage(png(6))
        assertTrue(gallery().delete(gallery().images.value.first().id))
        assertEquals(1, gallery().images.value.size)
        manager.clearImages()
        assertEquals(0, gallery().images.value.size)
        assertEquals(0, directory.listFiles().orEmpty().size)
    }

    @Test
    fun changedImageFilesAreRemoved() = runBlocking<Unit> {
        unlocked()
        manager.storeImage(png(7))
        manager.lock()
        val meta = directory.listFiles().orEmpty().single { it.name.endsWith(".meta") }
        meta.writeBytes(meta.readBytes().also { it[it.lastIndex] = (it.last() + 1).toByte() })
        assertEquals(UnlockResult.Success, manager.unlockWithPassword(PASSWORD))
        // A changed file can't be opened, so it's removed rather than shown broken.
        assertEquals(0, gallery().images.value.size)
        assertEquals(0, directory.listFiles().orEmpty().size)
    }

    private companion object {
        const val PASSWORD = "correct-horse-battery"
    }
}
