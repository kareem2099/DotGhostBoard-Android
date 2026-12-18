package dev.dotsuite.ghostboard

import android.app.Activity
import android.app.Instrumentation
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.View
import android.view.WindowManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.dotsuite.ghostboard.core.data.LockManager
import dev.dotsuite.ghostboard.core.data.LockState
import java.io.File
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Drives the real screens on a device. Biometric prompts need a person, so they're not here. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AppFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<Context>() as GhostApplication

    @Before
    fun resetAndRecreate() {
        app.readClipboardOnFocus = false
        app.settings.notificationAsked = true
        // Test-only: lets the flow run on a phone that is locked, without unlocking it.
        InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand("input keyevent KEYCODE_WAKEUP").close()
        compose.activity.runOnUiThread {
            compose.activity.setShowWhenLocked(true)
            compose.activity.setTurnScreenOn(true)
            compose.activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        // The activity has started by now, so clear everything and show the fresh state.
        app.lockManager.lock()
        app.capture.forgetOffer()
        LockManager.wipeForTest(app)
        app.lockManager.reload()
        waitForTag("new_password")
    }

    @Test
    fun setupAddLockUnlockEditDelete() {
        shot("01_setup")
        createVaultAndConfirmKit()
        waitForTag("empty")
        shot("03_empty_vault")

        addSecret("Example account", "first-secret-value")
        waitForTag("secret_value")
        shot("05_detail")
        assertSecretHidden()
        compose.onNodeWithTag("secret_value").performClick()
        assertText("secret_value", "first-secret-value")

        // Changing the secret keeps the old value in history, and it survives locking.
        compose.onNodeWithTag("edit").performScrollTo().performClick()
        waitForTag("edit_secret")
        compose.onNodeWithTag("edit_secret").performTextClearance()
        compose.onNodeWithTag("edit_secret").performTextInput("second-secret-value")
        compose.onNodeWithTag("save").performScrollTo().performClick()
        waitForTag("secret_value")
        compose.onNodeWithTag("back").performClick()
        waitForTag("record")
        shot("06_list")

        compose.onNodeWithTag("lock").performClick()
        waitForTag("unlock_password")
        shot("07_unlock")
        assertEquals(LockState.LOCKED, app.lockManager.state.value)
        assertEquals(null, app.lockManager.repository.value)

        compose.onNodeWithTag("unlock_password").performTextInput("wrong-password-value")
        compose.onNodeWithTag("unlock_submit").performClick()
        compose.waitUntil(TIMEOUT_MS) { hasTextNode("Wrong password.") }
        assertEquals(LockState.LOCKED, app.lockManager.state.value)

        compose.onNodeWithTag("unlock_password").performTextClearance()
        compose.onNodeWithTag("unlock_password").performTextInput(PASSWORD)
        compose.onNodeWithTag("unlock_submit").performClick()
        waitForTag("tab_vault")
        compose.onNodeWithTag("tab_vault").performClick()
        waitForTag("record")
        val record = app.lockManager.repository.value!!.records.value.single()
        assertEquals("second-secret-value", record.secret)
        assertEquals(listOf("first-secret-value"), record.history)

        compose.onNodeWithTag("record").performClick()
        waitForTag("delete")
        compose.onNodeWithTag("delete").performScrollTo().performClick()
        waitForTag("delete_confirm")
        compose.onNodeWithTag("delete_confirm").performClick()
        waitForTag("empty")
        assertEquals(0, app.lockManager.repository.value!!.records.value.size)
    }

    @Test
    fun recoveryKitMustBeProvenAndRestoresAccess() {
        enterNewPassword()
        waitForTag("kit_key")
        val key = textOf("kit_key")
        val groups = key.split(Regex("\\s+"))
        compose.onNodeWithTag("kit_written").performClick()
        waitForTag("kit_check_input")

        compose.onNodeWithTag("kit_check_input").performTextInput("!!!!")
        compose.onNodeWithTag("kit_confirm").performClick()
        compose.waitUntil(TIMEOUT_MS) { hasTextNode("That doesn't match. Check what you wrote down.") }
        assertEquals(LockState.RECOVERY_KIT_REQUIRED, app.lockManager.state.value)

        val index = groupIndexFromScreen()
        compose.onNodeWithTag("kit_check_input").performTextClearance()
        compose.onNodeWithTag("kit_check_input").performTextInput(groups[index])
        compose.onNodeWithTag("kit_confirm").performClick()
        waitForTag("history_empty")

        compose.onNodeWithTag("lock").performClick()
        waitForTag("forgot_password")
        compose.onNodeWithTag("forgot_password").performClick()
        waitForTag("recovery_input")
        compose.onNodeWithTag("recovery_input").performTextInput(groups.joinToString("-"))
        compose.onNodeWithTag("recovery_submit").performClick()

        waitForTag("new_password")
        compose.onNodeWithTag("new_password").performTextInput(NEW_PASSWORD)
        compose.onNodeWithTag("confirm_password").performTextInput(NEW_PASSWORD)
        compose.onNodeWithTag("submit_password").performScrollTo().performClick()
        waitForTag("kit_key")
        assertEquals("A used kit must be replaced", LockState.RECOVERY_KIT_REQUIRED, app.lockManager.state.value)
    }

    @Test
    fun setupRejectsShortAndMismatchedPasswords() {
        compose.onNodeWithTag("new_password").performTextInput("short")
        compose.onNodeWithTag("confirm_password").performTextInput("short")
        compose.onNodeWithTag("submit_password").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("new_password").performTextClearance()
        compose.onNodeWithTag("new_password").performTextInput(PASSWORD)
        compose.onNodeWithTag("submit_password").performScrollTo().assertIsNotEnabled()
        assertEquals(LockState.NOT_SET_UP, app.lockManager.state.value)
    }

    @Test
    fun generatorFillsTheSecretField() {
        createVaultAndConfirmKit()
        waitForTag("add")
        compose.onNodeWithTag("add").performClick()
        waitForTag("edit_title")
        compose.onNodeWithTag("edit_title").performTextInput("Generated")
        compose.onNodeWithTag("toggle_generator").performScrollTo().performClick()
        waitForTag("generate")
        shot("04_editor")
        compose.onNodeWithTag("generate").performScrollTo().performClick()
        compose.onNodeWithTag("save").performScrollTo().performClick()
        waitForTag("secret_value")
        assertEquals(20, app.lockManager.repository.value!!.records.value.single().secret.length)
    }

    @Test
    fun historyPinsSendsToVaultAndClears() {
        createVaultAndConfirmKit()
        val history = app.lockManager.history.value!!
        runBlocking {
            history.add("keep this clip")
            history.add("send-me-to-the-vault")
        }
        compose.onNodeWithTag("tab_history").performClick()
        waitForTag("clip")

        // The newest clip is first, so this sends "send-me-to-the-vault".
        compose.onAllNodesWithTag("clip_vault")[0].performClick()
        waitForTag("edit_title")
        compose.onNodeWithTag("edit_title").performTextInput("From clipboard")
        compose.onNodeWithTag("save").performScrollTo().performClick()
        waitForTag("secret_value")
        val vault = app.lockManager.repository.value!!
        assertEquals("send-me-to-the-vault", vault.records.value.single().secret)
        compose.waitUntil(TIMEOUT_MS) { history.items.value.size == 1 }

        compose.onNodeWithTag("back").performClick()
        waitForTag("tab_history")
        compose.onNodeWithTag("tab_history").performClick()
        waitForTag("clip_pin")
        compose.onNodeWithTag("clip_pin").performClick()
        compose.waitUntil(TIMEOUT_MS) { history.items.value.single().pinned }
        compose.onNodeWithTag("clip_pin").performClick()
        compose.waitUntil(TIMEOUT_MS) { !history.items.value.single().pinned }

        compose.onNodeWithTag("clear_history").performClick()
        waitForTag("clear_history_confirm")
        compose.onNodeWithTag("clear_history_confirm").performClick()
        compose.waitUntil(TIMEOUT_MS) { history.items.value.isEmpty() }
    }

    @Test
    fun secretsOnTheClipboardAreAskedAboutAndNotSavedUntilAccepted() {
        createVaultAndConfirmKit()
        val history = app.lockManager.history.value!!
        val vault = app.lockManager.repository.value!!

        app.capture.clipSeen("P@ssw0rd#Example9", false, "the clipboard")
        waitForTag("offer_decline")
        assertEquals(0, history.items.value.size)
        compose.onNodeWithTag("offer_decline").performClick()
        compose.waitUntil(TIMEOUT_MS) { app.capture.offer.value == null }
        assertEquals(0, history.items.value.size)
        assertEquals(0, vault.records.value.size)

        app.capture.clipSeen("Second#Secret!Value9", false, "the clipboard")
        waitForTag("offer_save")
        compose.onNodeWithTag("offer_save").performClick()
        compose.waitUntil(TIMEOUT_MS) { vault.records.value.size == 1 }
        assertEquals("Second#Secret!Value9", vault.records.value.single().secret)
        assertEquals(0, history.items.value.size)
    }

    @Test
    fun hiddenKeyboardMeansANotificationThatNeverShowsTheSecret() {
        val notifications = app.getSystemService(NotificationManager::class.java)
        // Granted by `adb shell pm grant`. Some phones refuse that without a developer option.
        assumeTrue("Needs the notification permission", notifications.areNotificationsEnabled())
        createVaultAndConfirmKit()
        val vault = app.lockManager.repository.value!!

        app.capture.passwordTyped("typed-Secret-Value", "Chrome", "com.android.chrome")
        compose.waitUntil(TIMEOUT_MS) { notifications.activeNotifications.isNotEmpty() }
        val shown = notifications.activeNotifications.single().notification
        assertEquals(Notification.VISIBILITY_SECRET, shown.visibility)
        val extras = shown.extras.keySet().joinToString { "${shown.extras.get(it)}" }
        assertEquals(false, extras.contains("typed-Secret-Value"))
        assertEquals(true, extras.contains("Chrome"))
        assertEquals(0, vault.records.value.size)

        // Opening the keyboard moves the question there, and closing it brings it back.
        app.capture.setKeyboardVisible(true)
        compose.waitUntil(TIMEOUT_MS) { notifications.activeNotifications.isEmpty() }
        app.capture.setKeyboardVisible(false)
        compose.waitUntil(TIMEOUT_MS) { notifications.activeNotifications.isNotEmpty() }

        // The notification's Save button sends this exact broadcast.
        app.sendBroadcast(Intent(app, OfferActionReceiver::class.java).setAction("dev.dotsuite.ghostboard.action.OFFER_ACCEPT"))
        compose.waitUntil(TIMEOUT_MS) { vault.records.value.size == 1 }
        assertEquals("typed-Secret-Value", vault.records.value.single().secret)
        compose.waitUntil(TIMEOUT_MS) { notifications.activeNotifications.isEmpty() }
    }

    /** Answers the system file picker with a real file, so the whole backup path runs. */
    @Test
    fun backupExportsAndImportsThroughFilePicker() {
        val file = File(checkNotNull(app.getExternalFilesDir("backup")), "flow-test.vault").apply { delete() }
        val picker = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action != Intent.ACTION_CREATE_DOCUMENT && intent.action != Intent.ACTION_OPEN_DOCUMENT) return null
                return Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(Uri.fromFile(file)))
            }
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.addMonitor(picker)
        try {
            createVaultAndConfirmKit()
            addSecret("Backup account", "backup-secret-value")
            waitForTag("secret_value")
            compose.onNodeWithTag("back").performClick()
            waitForTag("settings")
            compose.onNodeWithTag("settings").performClick()

            waitForTag("export")
            compose.onNodeWithTag("export").performScrollTo().performClick()
            waitForTag("export_passphrase")
            compose.onNodeWithTag("export_passphrase").performTextInput(PASSWORD)
            compose.onNodeWithTag("export_confirm").performTextInput(PASSWORD)
            compose.onNodeWithTag("export_submit").performClick()
            waitForTag("backup_message")
            assertEquals("Backup saved.", textOf("backup_message"))
            assertEquals("DGBV", file.readBytes().copyOfRange(0, 4).toString(Charsets.US_ASCII))

            val repository = app.lockManager.repository.value!!
            runBlocking { repository.delete(repository.records.value.single().id) }
            assertEquals(0, repository.records.value.size)

            compose.onNodeWithTag("import").performScrollTo().performClick()
            waitForTag("import_passphrase")
            compose.onNodeWithTag("import_passphrase").performTextInput("wrong-passphrase-value")
            compose.onNodeWithTag("import_submit").performClick()
            compose.waitUntil(TIMEOUT_MS) { hasTextNode("Wrong passphrase, or the file has been changed.") }
            assertEquals(0, repository.records.value.size)

            compose.onNodeWithTag("import").performScrollTo().performClick()
            waitForTag("import_passphrase")
            compose.onNodeWithTag("import_passphrase").performTextInput(PASSWORD)
            compose.onNodeWithTag("import_submit").performClick()
            compose.waitUntil(TIMEOUT_MS) { repository.records.value.isNotEmpty() }
            assertEquals("backup-secret-value", repository.records.value.single().secret)
        } finally {
            instrumentation.removeMonitor(picker)
        }
    }

    /** Design review only: captures Settings and the Arabic layout when shots are requested. */
    @Test
    fun settingsAndArabicLayout() {
        createVaultAndConfirmKit()
        compose.onNodeWithTag("settings").performClick()
        waitForTag("biometric_switch")
        shot("08_settings")
        compose.onNodeWithTag("back").performClick()
        waitForTag("add")
        addSecret("حساب تجريبي", "secret-value")
        waitForTag("secret_value")
        compose.onNodeWithTag("back").performClick()
        waitForTag("record")

        runBlocking {
            val history = app.lockManager.history.value!!
            history.add("https://example.com/docs/getting-started")
            history.add("ssh user@192.168.1.10")
            history.add("def main():\n    print('hello world')\n    return compute(1, 2, 3)\n")
            history.setPinned(history.items.value.last().id, true)
        }
        compose.onNodeWithTag("tab_history").performClick()
        waitForTag("clip")
        shot("07b_history")
        compose.onNodeWithTag("tab_vault").performClick()
        waitForTag("record")
        useLocale("ar", View.LAYOUT_DIRECTION_RTL)
        compose.waitForIdle()
        shot("09_ar_list")
        compose.onNodeWithTag("tab_history").performClick()
        waitForTag("clip")
        shot("09b_ar_history")
        compose.onNodeWithTag("settings").performClick()
        waitForTag("biometric_switch")
        shot("10_ar_settings")
        compose.onNodeWithTag("back").performClick()
        waitForTag("lock")
        compose.onNodeWithTag("lock").performClick()
        waitForTag("unlock_password")
        shot("11_ar_unlock")
        compose.onNodeWithTag("forgot_password").performClick()
        waitForTag("recovery_input")
        shot("12_ar_recovery")
        useLocale("en", View.LAYOUT_DIRECTION_LTR)
    }

    /** Changes language in this process only. The phone's own language setting is untouched. */
    private fun useLocale(tag: String, direction: Int) {
        compose.activity.runOnUiThread {
            val activity = compose.activity
            val configuration = Configuration(activity.resources.configuration)
            configuration.setLocale(Locale.forLanguageTag(tag))
            @Suppress("DEPRECATION")
            activity.resources.updateConfiguration(configuration, activity.resources.displayMetrics)
            activity.window.decorView.layoutDirection = direction
            activity.onConfigurationChanged(configuration)
        }
    }

    private fun createVaultAndConfirmKit() {
        enterNewPassword()
        waitForTag("kit_key")
        shot("02_recovery_kit")
        val groups = textOf("kit_key").split(Regex("\\s+"))
        compose.onNodeWithTag("kit_written").performClick()
        waitForTag("kit_check_input")
        compose.onNodeWithTag("kit_check_input").performTextInput(groups[groupIndexFromScreen()])
        compose.onNodeWithTag("kit_confirm").performClick()
        waitForTag("tab_vault")
        compose.onNodeWithTag("tab_vault").performClick()
        waitForTag("add")
    }

    private fun enterNewPassword() {
        compose.onNodeWithTag("new_password").performTextInput(PASSWORD)
        compose.onNodeWithTag("confirm_password").performTextInput(PASSWORD)
        compose.onNodeWithTag("submit_password").performScrollTo().performClick()
    }

    private fun addSecret(title: String, secret: String) {
        compose.onNodeWithTag("add").performClick()
        waitForTag("edit_title")
        compose.onNodeWithTag("edit_title").performTextInput(title)
        compose.onNodeWithTag("edit_secret").performTextInput(secret)
        compose.onNodeWithTag("save").performScrollTo().performClick()
    }

    /** Reads which group the screen asks for from its "Group N" field label. */
    private fun groupIndexFromScreen(): Int {
        val texts = allTexts()
        val label = texts.firstNotNullOf { Regex("^Group (\\d+)$").find(it) }
        return label.groupValues[1].toInt() - 1
    }

    private fun assertSecretHidden() {
        assertEquals(false, textOf("secret_value").contains("secret"))
    }

    private fun assertText(tag: String, expected: String) = assertEquals(expected, textOf(tag))

    private fun textOf(tag: String): String =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }

    private fun allTexts(): List<String> = compose.onNode(isRoot()).fetchSemanticsNode().let { root ->
        buildList {
            fun visit(node: androidx.compose.ui.semantics.SemanticsNode) {
                node.config.getOrNull(SemanticsProperties.Text)?.forEach { add(it.text) }
                node.children.forEach(::visit)
            }
            visit(root)
        }
    }

    private fun hasTextNode(text: String) = allTexts().contains(text)

    private fun waitForTag(tag: String): SemanticsNodeInteraction {
        try {
            compose.waitUntilAtLeastOneExists(hasTestTag(tag), TIMEOUT_MS)
        } catch (error: ComposeTimeoutException) {
            Log.e(TAG, "Timed out waiting for $tag. Screen: ${allTexts()}")
            throw error
        }
        return compose.onNodeWithTag(tag)
    }

    /** With `-e dgbShots true`, saves a screen image for manual design review. */
    private fun shot(name: String) {
        val arguments: Bundle = InstrumentationRegistry.getArguments()
        if (arguments.getString("dgbShots") != "true") return
        compose.waitForIdle()
        val image = compose.onNode(isRoot()).captureToImage()
        val bitmap = android.graphics.Bitmap.createBitmap(image.width, image.height, android.graphics.Bitmap.Config.ARGB_8888)
        val pixels = IntArray(image.width * image.height)
        image.readPixels(pixels)
        bitmap.setPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
        val directory = checkNotNull(app.getExternalFilesDir("shots"))
        File(directory, "$name.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        Log.i(TAG, "Saved $name")
    }

    private companion object {
        const val TAG = "DGB_FLOW"
        const val TIMEOUT_MS = 15_000L
        const val PASSWORD = "correct-horse-battery"
        const val NEW_PASSWORD = "another-long-password"
    }
}
