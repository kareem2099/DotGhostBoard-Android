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
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.CameraPreview
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import com.journeyapps.barcodescanner.camera.CameraSettings

/** Reads preview frames in memory while this screen is visible. */
class ReminderScannerActivity : Activity() {
    private lateinit var scanner: DecoratedBarcodeView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) setRecentsScreenshotEnabled(false)
        scanner = DecoratedBarcodeView(this)
        scanner.decoderFactory = reminderDecoder()
        scanner.cameraSettings = CameraSettings().apply {
            focusMode = CameraSettings.FocusMode.CONTINUOUS
        }
        scanner.setStatusText(getString(R.string.point_at_reminder))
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
        val closeParams = FrameLayout.LayoutParams(dp(42), dp(42), Gravity.TOP or Gravity.START).apply {
            setMargins(dp(16), dp(16), dp(16), dp(16))
        }
        root.addView(closeButton, closeParams)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            (closeButton.layoutParams as FrameLayout.LayoutParams).topMargin = top + dp(12)
            closeButton.requestLayout()
            insets
        }
        setContentView(root)

        scanner.decodeContinuous { result ->
            if (isFinishing) return@decodeContinuous
            if (TokenReminders.parse(result.text) == null) {
                scanner.setStatusText(getString(R.string.wrong_reminder_qr))
                return@decodeContinuous
            }
            scanner.barcodeView.stopDecoding()
            setResult(RESULT_OK, Intent().putExtra(EXTRA_CODE, result.text))
            finish()
        }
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

    private fun cameraUnavailable() {
        if (isFinishing) return
        setResult(RESULT_CAMERA_UNAVAILABLE)
        finish()
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics,
    ).toInt()

    companion object {
        internal const val EXTRA_CODE = "reminder_qr"
        internal const val RESULT_CAMERA_UNAVAILABLE = Activity.RESULT_FIRST_USER
        internal fun reminderDecoder() = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE))
    }
}
