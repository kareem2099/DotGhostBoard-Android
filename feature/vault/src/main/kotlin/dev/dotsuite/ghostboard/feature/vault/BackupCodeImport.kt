package dev.dotsuite.ghostboard.feature.vault

import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.dotsuite.ghostboard.core.ui.GhostColors
import dev.dotsuite.ghostboard.core.ui.GhostIcons
import dev.dotsuite.ghostboard.core.ui.GhostOutlinedButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer

internal object BackupCodes {
    private const val LIMIT = 64 * 1024
    private val columns = Regex("""\t+| {2,}| +(?=[0-9]{1,3}[.)] )""")
    private val prefix = Regex("""^(?:[0-9]{1,3}[.)]|[-*•])\s*""")
    private val pattern = Regex("""(?:[0-9]{4} [0-9]{4}|[A-Za-z0-9]{6,32}|[A-Za-z0-9]{2,8}(?:-[A-Za-z0-9]{2,8}){1,5})""")
    private val date = Regex("""[0-9]{4}-[0-9]{1,2}-[0-9]{1,2}""")

    private val heading = Regex(
        """(?:(?:2fa[-_ ]?)?(?:backup|recovery|emergency|authentication|security)[-_ ]?codes?|codes|account|instructions|username|password)""",
        RegexOption.IGNORE_CASE,
    )

    fun read(stream: InputStream): List<String> {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            require(output.size() + count <= LIMIT)
            output.write(buffer, 0, count)
        }
        val bytes = output.toByteArray()
        val utf16 = bytes.size >= 2 && (
            (bytes[0] == 0xfe.toByte() && bytes[1] == 0xff.toByte()) ||
                (bytes[0] == 0xff.toByte() && bytes[1] == 0xfe.toByte())
            )
        val charset = if (utf16) Charsets.UTF_16 else Charsets.UTF_8
        val text = charset.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        require('\u0000' !in text)
        return text.lineSequence()
            .flatMap { columns.split(it.trim()).asSequence() }
            .map { it.trim().replaceFirst(prefix, "") }
            .filter { pattern.matches(it) && !date.matches(it) && !heading.matches(it) }
            .distinct().toList()
    }
}

@Composable
internal fun BackupCodeImport(enabled: Boolean, onReview: (List<String>) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val review by rememberUpdatedState(onReview)
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val contract = remember {
        object : ActivityResultContracts.OpenDocument() {
            override fun createIntent(context: Context, input: Array<String>): Intent =
                super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
        }
    }
    val picker = rememberLauncherForActivityResult(contract) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val codes = withContext(Dispatchers.IO) {
                try {
                    if (uri.scheme == "content") {
                        context.contentResolver.openInputStream(uri)?.use(BackupCodes::read)
                    } else null
                } catch (_: IOException) {
                    null
                } catch (_: IllegalArgumentException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            }
            error = codes.isNullOrEmpty()
            if (!codes.isNullOrEmpty()) review(codes)
            busy = false
        }
    }
    GhostOutlinedButton(
        enabled = enabled && !busy,
        onClick = {
            error = false
            picker.launch(arrayOf("text/plain"))
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Icon(GhostIcons.Note, contentDescription = null, tint = GhostColors.GreenSoft, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.import_backup_codes))
    }
    if (error) {
        Text(
            stringResource(R.string.backup_codes_read_error),
            color = GhostColors.Danger,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
