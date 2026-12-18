package dev.dotsuite.ghostboard

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.WindowManager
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
        setContentView(scanner)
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

    companion object {
        internal const val EXTRA_CODE = "reminder_qr"
        internal const val RESULT_CAMERA_UNAVAILABLE = Activity.RESULT_FIRST_USER
        internal fun reminderDecoder() = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE))
    }
}
