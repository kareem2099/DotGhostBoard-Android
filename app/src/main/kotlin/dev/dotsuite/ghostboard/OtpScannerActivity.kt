package dev.dotsuite.ghostboard

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.journeyapps.barcodescanner.CameraPreview
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.journeyapps.barcodescanner.camera.CameraSettings
import dev.dotsuite.ghostboard.core.crypto.BridgeException
import dev.dotsuite.ghostboard.core.crypto.Otp
import dev.dotsuite.ghostboard.core.crypto.OtpException
import dev.dotsuite.ghostboard.core.crypto.QrBridge

/**
 * Scans 2FA QR codes: one `otpauth://` link, every code of a Google Authenticator export, or
 * every part of a DotGhostBoard transfer from a computer. Frames are read in memory only, and
 * the scanned text is returned to the app without being decoded further here.
 */
class OtpScannerActivity : Activity() {
    private lateinit var scanner: DecoratedBarcodeView
    private val bridge = QrBridge.Receiver()
    private val bridgeParts = ArrayList<String>()
    private val migration = LinkedHashMap<Int, String>()
    private var migrationSize = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(false)
        scanner = DecoratedBarcodeView(this)
        scanner.decoderFactory = ReminderScannerActivity.reminderDecoder()
        scanner.cameraSettings = CameraSettings().apply { focusMode = CameraSettings.FocusMode.CONTINUOUS }
        scanner.setStatusText(getString(R.string.otp_scanner_hint))
        scanner.barcodeView.addStateListener(object : CameraPreview.StateListener {
            override fun previewSized() {}
            override fun previewStarted() {}
            override fun previewStopped() {}
            override fun cameraClosed() {}
            override fun cameraError(error: Exception) = cameraUnavailable()
        })

        val root = FrameLayout(this).apply {
            setBackgroundColor(0xFF0B0D0E.toInt())
            addView(scanner, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        val closeButton = TextView(this).apply {
            text = "✕"
            contentDescription = getString(R.string.close_scanner)
            setTextColor(0xFFE4E8EB.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(0xCC14181B.toInt())
                cornerRadius = dp(20).toFloat()
                setStroke(dp(1), 0xFF23292E.toInt())
            }
            setOnClickListener { finish() }
        }
        root.addView(
            closeButton,
            FrameLayout.LayoutParams(dp(42), dp(42), Gravity.TOP or Gravity.START).apply { setMargins(dp(16), dp(16), dp(16), dp(16)) },
        )
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            (closeButton.layoutParams as FrameLayout.LayoutParams).topMargin = top + dp(12)
            closeButton.requestLayout()
            insets
        }
        setContentView(root)
        scanner.decodeContinuous { result -> if (!isFinishing) onScanned(result.text) }
    }

    private fun onScanned(text: String) {
        val trimmed = text.trim()
        when {
            QrBridge.looksLikePart(trimmed) -> try {
                if (bridge.add(trimmed)) {
                    bridgeParts += trimmed
                    if (bridge.complete) {
                        finishWith(bridgeParts)
                    } else {
                        scanner.setStatusText(getString(R.string.otp_scanner_parts, bridge.received, bridge.total))
                    }
                }
            } catch (error: BridgeException) {
                scanner.setStatusText(error.message)
            }
            trimmed.lowercase().startsWith("otpauth-migration://") -> try {
                val batch = Otp.parseMigration(trimmed)
                migrationSize = batch.batchSize.coerceAtLeast(1)
                migration[batch.batchIndex] = trimmed
                if (migration.size >= migrationSize) finishWith(migration.values.toList())
                else scanner.setStatusText(getString(R.string.otp_scanner_parts, migration.size, migrationSize))
            } catch (error: OtpException) {
                scanner.setStatusText(error.message)
            }
            Otp.looksLikeOtpauth(trimmed) -> try {
                Otp.parseOtpauth(trimmed)
                finishWith(listOf(trimmed))
            } catch (error: OtpException) {
                scanner.setStatusText(error.message)
            }
            else -> scanner.setStatusText(getString(R.string.otp_scanner_wrong))
        }
    }

    private fun finishWith(texts: List<String>) {
        scanner.barcodeView.stopDecoding()
        setResult(RESULT_OK, Intent().putStringArrayListExtra(EXTRA_TEXTS, ArrayList(texts)))
        finish()
    }

    override fun onResume() {
        super.onResume()
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) scanner.resume()
        else cameraUnavailable()
    }

    override fun onPause() {
        scanner.pause()
        super.onPause()
    }

    override fun onDestroy() {
        bridge.clear()
        bridgeParts.clear()
        migration.clear()
        super.onDestroy()
    }

    private fun cameraUnavailable() {
        if (isFinishing) return
        setResult(RESULT_CAMERA_UNAVAILABLE)
        finish()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    companion object {
        internal const val EXTRA_TEXTS = "otp_texts"
        internal const val RESULT_CAMERA_UNAVAILABLE = Activity.RESULT_FIRST_USER
    }
}
