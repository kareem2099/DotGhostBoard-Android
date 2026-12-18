package dev.dotsuite.ghostboard

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.app.NotificationManager
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.dotsuite.ghostboard.core.ui.GhostTheme
import java.text.DateFormat
import java.util.Date

/** This screen can manage a laptop reminder without opening either Vault. */
class ReminderActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            GhostTheme {
                Surface(Modifier.fillMaxSize()) { Reminders() }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        TokenReminders.check(this)
    }

    @Composable private fun Reminders() {
        var input by rememberSaveable { mutableStateOf("") }
        var feedback by rememberSaveable { mutableIntStateOf(0) }
        var entries by remember { mutableStateOf(TokenReminders.laptop(this)) }
        val nm = getSystemService(NotificationManager::class.java)
        var enabled by remember { mutableStateOf(nm.areNotificationsEnabled()) }
        val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            enabled = nm.areNotificationsEnabled()
            TokenReminders.check(this)
        }
        val scanner = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val code = result.data?.getStringExtra(ReminderScannerActivity.EXTRA_CODE)
                if (code != null && TokenReminders.parse(code) != null) {
                    input = code
                    feedback = 0
                }
            } else if (result.resultCode == ReminderScannerActivity.RESULT_CAMERA_UNAVAILABLE) {
                feedback = R.string.camera_unavailable
            }
        }
        val openScanner = { scanner.launch(Intent(this, ReminderScannerActivity::class.java)) }
        val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) openScanner() else feedback = R.string.camera_denied
        }
        Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.reminders), style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = {
                startActivity(Intent(this@ReminderActivity, MainActivity::class.java)
                    .setAction("dev.dotsuite.ghostboard.REVIEW_TOKENS"))
                finish()
            }) { Text(stringResource(R.string.review_local)) }
            if (!enabled) {
                TextButton(onClick = {
                    settings.launch(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName))
                }) { Text(stringResource(R.string.enable_reminders)) }
            }
            Text(stringResource(R.string.laptop_help))
            OutlinedButton(onClick = {
                if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openScanner()
                else cameraPermission.launch(Manifest.permission.CAMERA)
            }) { Text(stringResource(R.string.scan_reminder)) }
            OutlinedTextField(value = input, onValueChange = { input = it.take(100); feedback = 0 },
                label = { Text(stringResource(R.string.reminder_code)) }, singleLine = true)
            val parsed = TokenReminders.parse(input)
            if (parsed != null) Text(DateFormat.getDateTimeInstance().format(Date(parsed.second * 1000)))
            Button(enabled = parsed != null, onClick = {
                parsed?.let { (id, at) -> TokenReminders.updateLaptop(this@ReminderActivity, id, at) }
                entries = TokenReminders.laptop(this@ReminderActivity)
                input = ""
                feedback = R.string.reminder_saved
            }) { Text(stringResource(R.string.save_reminder)) }
            if (feedback != 0) Text(stringResource(feedback))
            for ((id, at) in entries.entries.sortedBy { it.value }) {
                Text(stringResource(R.string.laptop_entry, id.takeLast(6), DateFormat.getDateTimeInstance().format(Date(at * 1000))))
                TextButton(onClick = {
                    TokenReminders.updateLaptop(this@ReminderActivity, id.removePrefix("pc:"), null)
                    entries = TokenReminders.laptop(this@ReminderActivity)
                }) { Text(stringResource(R.string.cancel_reminder)) }
            }
        }
    }
}
