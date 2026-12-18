package dev.dotsuite.ghostboard

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.ImageFormat
import com.journeyapps.barcodescanner.SourceData
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReminderDeviceTest {
    private fun readPreviewFrames(rotation: Int): String {
        val image = javaClass.getResourceAsStream("/reminder-qr.png")!!.use { BitmapFactory.decodeStream(it) }
        val width = image.width
        val height = image.height
        val pixels = IntArray(width * height)
        image.getPixels(pixels, 0, width, 0, 0, width, height)
        val data = ByteArray(width * height * 3 / 2) { 127 }
        val decoder = ReminderScannerActivity.reminderDecoder().createDecoder(emptyMap<com.google.zxing.DecodeHintType, Any>())
        fun frame() = SourceData(data, width, height, ImageFormat.NV21, rotation).apply {
            cropRect = Rect(0, 0, height, width)
        }.createSource()
        assertNull(decoder.decode(frame()))
        for (i in pixels.indices) data[i] = (pixels[i] and 255).toByte()
        return decoder.decode(frame())!!.text
    }

    @Test fun livePreviewReadsRotatedFramesAfterEmptyFrame() {
        for (rotation in listOf(90, 270)) {
            assertEquals("DGB1:A0779FED773B33F521B21AB9704610D5:1893499200", readPreviewFrames(rotation))
        }
    }

    @Test fun scanRenewCancelAndDeliverWithoutVault() {
        val c = ApplicationProvider.getApplicationContext<Context>()
        val text = readPreviewFrames(90)
        val (id, deadline) = TokenReminders.parse(text)!!
        assertEquals(1893499200L, deadline)
        assertNull(TokenReminders.parse(text + ":extra"))
        val now = System.currentTimeMillis() / 1000
        val nm = c.getSystemService(NotificationManager::class.java)
        val prefs = c.getSharedPreferences("token_reminders_v1", Context.MODE_PRIVATE)
        try {
            TokenReminders.updateLaptop(c, id, now + 3600)
            assertEquals("${now + 3600}:1", prefs.getString("pc:$id", null))
            TokenReminders.updateLaptop(c, id, now - 20)
            val first = nm.activeNotifications.single { it.id == 24 }
            assertEquals(c.getString(R.string.token_expired), first.notification.extras.getString(Notification.EXTRA_TEXT))
            TokenReminders.check(c)
            assertEquals(first.postTime, nm.activeNotifications.single { it.id == 24 }.postTime)
            TokenReminders.updateLaptop(c, id, now + 3 * TokenReminders.DAY)
            assertEquals(1, TokenReminders.laptop(c).size)
            assertEquals("${now + 3 * TokenReminders.DAY}:0", prefs.getString("pc:$id", null))
            TokenReminders.updateLaptop(c, id, null)
            assertTrue(TokenReminders.laptop(c).isEmpty())
            TokenReminders.updateLocal(c, mapOf("synthetic" to now - 1), true)
            assertTrue(prefs.contains("local:synthetic"))
            TokenReminders.updateLocal(c, emptyMap(), true)
            assertFalse(prefs.contains("local:synthetic"))
        } finally {
            TokenReminders.updateLaptop(c, id, null)
            TokenReminders.updateLocal(c, emptyMap(), true)
        }
    }
}
