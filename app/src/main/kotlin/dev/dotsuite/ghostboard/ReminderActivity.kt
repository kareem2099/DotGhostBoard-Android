package dev.dotsuite.ghostboard

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.dotsuite.ghostboard.core.ui.GhostBadge
import dev.dotsuite.ghostboard.core.ui.GhostButton
import dev.dotsuite.ghostboard.core.ui.GhostCard
import dev.dotsuite.ghostboard.core.ui.GhostColors
import dev.dotsuite.ghostboard.core.ui.GhostIcons
import dev.dotsuite.ghostboard.core.ui.GhostNotice
import dev.dotsuite.ghostboard.core.ui.GhostOutlinedButton
import dev.dotsuite.ghostboard.core.ui.GhostSectionHeader
import dev.dotsuite.ghostboard.core.ui.GhostText
import dev.dotsuite.ghostboard.core.ui.GhostTheme
import java.text.DateFormat
import java.util.Date

/** This screen can manage a laptop reminder without opening either Vault. */
class ReminderActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(false)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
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

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Reminders() {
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

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.reminders),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = GhostColors.TopBar,
                        titleContentColor = GhostColors.Text,
                        navigationIconContentColor = GhostColors.Text,
                    ),
                    navigationIcon = {
                        IconButton(onClick = ::finish) {
                            Icon(GhostIcons.ArrowBack, contentDescription = stringResource(R.string.reminders_back))
                        }
                    },
                )
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .padding(padding)
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (!enabled) {
                    GhostCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(16.dp).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            GhostNotice(stringResource(R.string.enable_reminders))
                            GhostOutlinedButton(
                                onClick = {
                                    settings.launch(
                                        Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName),
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(GhostIcons.Bell, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.enable_reminders))
                            }
                        }
                    }
                }

                // Phone Vault tokens card
                GhostCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        GhostSectionHeader(GhostIcons.Token, stringResource(R.string.reminders))
                        GhostOutlinedButton(
                            onClick = {
                                startActivity(
                                    Intent(this@ReminderActivity, MainActivity::class.java)
                                        .setAction("dev.dotsuite.ghostboard.REVIEW_TOKENS"),
                                )
                                finish()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(GhostIcons.Vault, contentDescription = null, tint = GhostColors.Green, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.review_local))
                        }
                    }
                }

                // Laptop QR pairing card
                GhostCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        GhostSectionHeader(GhostIcons.QrCode, stringResource(R.string.scan_reminder))
                        Text(
                            text = stringResource(R.string.laptop_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = GhostColors.Muted,
                        )
                        GhostButton(
                            onClick = {
                                if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openScanner()
                                else cameraPermission.launch(Manifest.permission.CAMERA)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(GhostIcons.QrCode, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.scan_reminder))
                        }
                        OutlinedTextField(
                            value = input,
                            onValueChange = {
                                input = it.take(100)
                                feedback = 0
                            },
                            label = { Text(stringResource(R.string.reminder_code)) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = GhostColors.Field,
                                unfocusedContainerColor = GhostColors.Field,
                                focusedBorderColor = GhostColors.GreenBorder,
                                unfocusedBorderColor = GhostColors.FieldBorder,
                                cursorColor = GhostColors.Green,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        val parsed = TokenReminders.parse(input)
                        if (parsed != null) {
                            GhostBadge(
                                text = DateFormat.getDateTimeInstance().format(Date(parsed.second * 1000)),
                                icon = GhostIcons.Calendar,
                                color = GhostColors.GreenSoft,
                            )
                        }
                        GhostOutlinedButton(
                            enabled = parsed != null,
                            onClick = {
                                parsed?.let { (id, at) -> TokenReminders.updateLaptop(this@ReminderActivity, id, at) }
                                entries = TokenReminders.laptop(this@ReminderActivity)
                                input = ""
                                feedback = R.string.reminder_saved
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(GhostIcons.Check, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.save_reminder))
                        }
                        if (feedback != 0) {
                            Text(
                                text = stringResource(feedback),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (feedback == R.string.reminder_saved) GhostColors.GreenSoft else GhostColors.Warning,
                            )
                        }
                    }
                }

                // Active laptop reminders
                for ((id, at) in entries.entries.sortedBy { it.value }) {
                    GhostCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(14.dp).fillMaxWidth(),
                        ) {
                            Icon(GhostIcons.Bell, contentDescription = null, tint = GhostColors.GreenSoft, modifier = Modifier.size(18.dp))
                            Text(
                                text = stringResource(
                                    R.string.laptop_entry,
                                    id.takeLast(6),
                                    DateFormat.getDateTimeInstance().format(Date(at * 1000)),
                                ),
                                style = GhostText.Item,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(
                                onClick = {
                                    TokenReminders.updateLaptop(this@ReminderActivity, id.removePrefix("pc:"), null)
                                    entries = TokenReminders.laptop(this@ReminderActivity)
                                },
                            ) {
                                Text(stringResource(R.string.cancel_reminder), color = GhostColors.Danger)
                            }
                        }
                    }
                }
            }
        }
    }
}
