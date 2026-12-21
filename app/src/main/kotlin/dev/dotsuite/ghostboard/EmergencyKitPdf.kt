package dev.dotsuite.ghostboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.core.graphics.createBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import dev.dotsuite.ghostboard.core.crypto.GuardianShard
import java.io.IOException
import java.time.LocalDate

/**
 * Generates an ink-friendly, printable A4 Emergency Recovery Sheet PDF containing the Recovery
 * Key in numbered monospace groups and a high-error-correction `DGBK1:` QR code.
 */
internal object EmergencyKitPdf {
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 44f
    private const val QR_SIZE_PX = 320

    fun writeToUri(context: Context, uri: Uri, groups: List<String>, qrPayload: String): Boolean {
        val document = PdfDocument()
        val qrBitmap = generateQrBitmap(qrPayload)
        try {
            val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create()
            val page = document.startPage(pageInfo)
            drawPage(page.canvas, groups, qrBitmap)
            document.finishPage(page)

            val stream = context.contentResolver.openOutputStream(uri, "wt") ?: return false
            stream.use { document.writeTo(it) }
            return true
        } catch (_: IOException) {
            return false
        } catch (_: SecurityException) {
            return false
        } finally {
            qrBitmap.recycle()
            document.close()
        }
    }

    /** Generates a 3-page A4 PDF — one independent Guardian Shard per page (2-of-3 Shamir Split). */
    fun writeGuardianShardsPdf(context: Context, uri: Uri, shards: List<GuardianShard>): Boolean {
        val document = PdfDocument()
        val bitmaps = shards.map { generateQrBitmap(it.payload) }
        try {
            shards.forEachIndexed { idx, shard ->
                val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, idx + 1).create()
                val page = document.startPage(pageInfo)
                drawShardPage(page.canvas, shard, bitmaps[idx])
                document.finishPage(page)
            }
            val stream = context.contentResolver.openOutputStream(uri, "wt") ?: return false
            stream.use { document.writeTo(it) }
            return true
        } catch (_: IOException) {
            return false
        } catch (_: SecurityException) {
            return false
        } finally {
            bitmaps.forEach { it.recycle() }
            document.close()
        }
    }

    private fun drawShardPage(canvas: Canvas, shard: GuardianShard, qrBitmap: Bitmap) {
        val bgPaint = Paint().apply { color = 0xFFFFFFFF.toInt() }
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), PAGE_HEIGHT.toFloat(), bgPaint)

        val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0E1418.toInt() }
        canvas.drawRoundRect(RectF(MARGIN, MARGIN, PAGE_WIDTH - MARGIN, MARGIN + 88f), 12f, 12f, bannerPaint)

        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF00E63B.toInt()
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 20f
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFD0D8DE.toInt()
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 12f
        }
        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF8C97A0.toInt()
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textSize = 10f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("DotGhostBoard", MARGIN + 20f, MARGIN + 36f, brandPaint)
        canvas.drawText(
            "GUARDIAN SHARD #${shard.index} OF ${shard.total}  (ANY ${shard.threshold} REQUIRED)",
            MARGIN + 20f,
            MARGIN + 62f,
            subtitlePaint,
        )
        canvas.drawText("Created ${LocalDate.now()}", PAGE_WIDTH - MARGIN - 20f, MARGIN + 36f, datePaint)

        var y = MARGIN + 108f
        val infoFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEDF8F0.toInt() }
        val infoStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1F7A3F.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 1.4f
        }
        val infoRect = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 66f)
        canvas.drawRoundRect(infoRect, 8f, 8f, infoFill)
        canvas.drawRoundRect(infoRect, 8f, 8f, infoStroke)

        val infoTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF0B4D22.toInt()
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 11.5f
        }
        val infoBody = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF183823.toInt()
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textSize = 10.5f
        }
        canvas.drawText("SHAMIR'S SECRET SHARING (GF(256) · 2-OF-3 THRESHOLD)", MARGIN + 16f, y + 22f, infoTitle)
        canvas.drawText("This single shard reveals ZERO information on its own. Store each of the 3 pages", MARGIN + 16f, y + 40f, infoBody)
        canvas.drawText("in a separate safe location (e.g. Wallet, Home Safe, Trusted Guardian / USB).", MARGIN + 16f, y + 55f, infoBody)

        y += 94f
        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF11161A.toInt()
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 13f
        }
        canvas.drawText("SHARD #${shard.index} CODE", MARGIN, y, sectionPaint)

        y += 16f
        val boxFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF4F7F8.toInt() }
        val boxStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFCBD4DA.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        val codeRect = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 72f)
        canvas.drawRoundRect(codeRect, 8f, 8f, boxFill)
        canvas.drawRoundRect(codeRect, 8f, 8f, boxStroke)

        val codePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF0B0D0E.toInt()
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 13f
        }
        val groups = shard.code.split('-')
        val line1 = "DGBS1:${shard.index}: " + groups.take(5).joinToString("-")
        val line2 = "         " + groups.drop(5).joinToString("-")
        canvas.drawText(line1, MARGIN + 16f, y + 28f, codePaint)
        canvas.drawText(line2, MARGIN + 16f, y + 52f, codePaint)

        y += 100f
        canvas.drawText("SCAN THIS GUARDIAN SHARD QR", MARGIN, y, sectionPaint)
        y += 16f
        val qrDrawSize = 200f
        val qrFrame = RectF(MARGIN, y, MARGIN + qrDrawSize + 16f, y + qrDrawSize + 16f)
        canvas.drawRoundRect(qrFrame, 8f, 8f, boxFill)
        canvas.drawRoundRect(qrFrame, 8f, 8f, boxStroke)
        canvas.drawBitmap(qrBitmap, null, RectF(MARGIN + 8f, y + 8f, MARGIN + 8f + qrDrawSize, y + 8f + qrDrawSize), null)

        val stepsX = MARGIN + qrDrawSize + 34f
        val stepTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF0E1418.toInt()
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 12f
        }
        val stepBody = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF2B353C.toInt()
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textSize = 10.5f
        }
        var sy = y + 22f
        canvas.drawText("How to recover with 2 shards:", stepsX, sy, stepTitle)
        sy += 20f
        canvas.drawText("1. Open DotGhostBoard → Restore from", stepsX, sy, stepBody)
        sy += 16f
        canvas.drawText("   .vault backup (or Forgot password).", stepsX, sy, stepBody)
        sy += 18f
        canvas.drawText("2. Tap \"Use 2-of-3 Guardian Shards\".", stepsX, sy, stepBody)
        sy += 18f
        canvas.drawText("3. Scan ANY TWO of your 3 shard QRs.", stepsX, sy, stepBody)
        sy += 18f
        canvas.drawText("4. Your Recovery Key is reconstructed", stepsX, sy, stepBody)
        sy += 16f
        canvas.drawText("   locally in memory to unlock your Vault.", stepsX, sy, stepBody)

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF68737C.toInt()
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textSize = 9.5f
        }
        canvas.drawText("DotGhostBoard Offline · Page ${shard.index}/${shard.total} · Keep pages separated", MARGIN, PAGE_HEIGHT - 32f, footerPaint)
    }

    private fun drawPage(canvas: Canvas, groups: List<String>, qrBitmap: Bitmap) {
        val bgPaint = Paint().apply { color = 0xFFFFFFFF.toInt() }
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), PAGE_HEIGHT.toFloat(), bgPaint)

        // Header banner
        val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0E1418.toInt() }
        canvas.drawRoundRect(RectF(MARGIN, MARGIN, PAGE_WIDTH - MARGIN, MARGIN + 84f), 12f, 12f, bannerPaint)

        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF00E63B.toInt()
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 20f
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFD0D8DE.toInt()
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textSize = 11.5f
        }
        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF8C97A0.toInt()
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textSize = 10f
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText("DotGhostBoard", MARGIN + 20f, MARGIN + 36f, brandPaint)
        canvas.drawText("EMERGENCY RECOVERY SHEET · OFFLINE VAULT", MARGIN + 20f, MARGIN + 60f, subtitlePaint)
        canvas.drawText("Created ${LocalDate.now()}", PAGE_WIDTH - MARGIN - 20f, MARGIN + 36f, datePaint)

        // Warning callout
        var y = MARGIN + 104f
        val warnFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFF7E8.toInt() }
        val warnStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFD9820B.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
        val warnRect = RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 66f)
        canvas.drawRoundRect(warnRect, 8f, 8f, warnFill)
        canvas.drawRoundRect(warnRect, 8f, 8f, warnStroke)

        val warnTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF8A4B00.toInt()
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 11.5f
        }
        val warnBody = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF4A3310.toInt()
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textSize = 10.5f
        }
        canvas.drawText("KEEP THIS SHEET SECRET & OFFLINE", MARGIN + 16f, y + 22f, warnTitle)
        canvas.drawText("Store this paper in a safe place (or on an offline USB drive) alongside your .vault backup.", MARGIN + 16f, y + 40f, warnBody)
        canvas.drawText("Anyone with this key + your .vault file can decrypt your Vault.", MARGIN + 16f, y + 55f, warnBody)

        // Section: Recovery Key Grid
        y += 92f
        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF11161A.toInt()
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 13f
        }
        canvas.drawText("1. RECOVERY KEY (9 GROUPS)", MARGIN, y, sectionPaint)

        y += 16f
        val boxFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF4F7F8.toInt() }
        val boxStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFCBD4DA.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        val idxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF68737C.toInt()
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textSize = 9.5f
        }
        val groupPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF0B0D0E.toInt()
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 16f
        }

        val cols = 3
        val gap = 12f
        val cellW = (PAGE_WIDTH - MARGIN * 2 - gap * (cols - 1)) / cols
        val cellH = 44f
        groups.forEachIndexed { index, group ->
            val row = index / cols
            val col = index % cols
            val left = MARGIN + col * (cellW + gap)
            val top = y + row * (cellH + 10f)
            val rect = RectF(left, top, left + cellW, top + cellH)
            canvas.drawRoundRect(rect, 6f, 6f, boxFill)
            canvas.drawRoundRect(rect, 6f, 6f, boxStroke)
            canvas.drawText("#${index + 1}", left + 10f, top + 16f, idxPaint)
            canvas.drawText(group, left + 10f, top + 34f, groupPaint)
        }

        // Section: QR Code + Recovery Instructions side-by-side
        y += 3 * (cellH + 10f) + 28f
        canvas.drawText("2. SCAN TO RECOVER (QR CODE)", MARGIN, y, sectionPaint)

        y += 16f
        val qrDrawSize = 180f
        val qrFrame = RectF(MARGIN, y, MARGIN + qrDrawSize + 16f, y + qrDrawSize + 16f)
        canvas.drawRoundRect(qrFrame, 8f, 8f, boxFill)
        canvas.drawRoundRect(qrFrame, 8f, 8f, boxStroke)
        canvas.drawBitmap(qrBitmap, null, RectF(MARGIN + 8f, y + 8f, MARGIN + 8f + qrDrawSize, y + 8f + qrDrawSize), null)

        val stepsX = MARGIN + qrDrawSize + 34f
        val stepTitle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF0E1418.toInt()
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textSize = 12f
        }
        val stepBody = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF2B353C.toInt()
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textSize = 10.5f
        }
        var sy = y + 18f
        canvas.drawText("Forgot password (same phone):", stepsX, sy, stepTitle)
        sy += 18f
        canvas.drawText("1. Tap \"Forgot your password?\" on Lock screen.", stepsX, sy, stepBody)
        sy += 16f
        canvas.drawText("2. Tap \"Scan Recovery QR\" and scan this code.", stepsX, sy, stepBody)
        sy += 16f
        canvas.drawText("3. Choose a new master password.", stepsX, sy, stepBody)

        sy += 28f
        canvas.drawText("Lost / stolen / new phone:", stepsX, sy, stepTitle)
        sy += 18f
        canvas.drawText("1. Install DotGhostBoard on your new phone.", stepsX, sy, stepBody)
        sy += 16f
        canvas.drawText("2. Tap \"Restore from .vault backup\".", stepsX, sy, stepBody)
        sy += 16f
        canvas.drawText("3. Select your .vault file from USB or laptop.", stepsX, sy, stepBody)
        sy += 16f
        canvas.drawText("4. Scan this QR (or enter password) to restore", stepsX, sy, stepBody)
        sy += 15f
        canvas.drawText("   all secrets and pinned clipboard items.", stepsX, sy, stepBody)

        // Footer
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF68737C.toInt()
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textSize = 9.5f
        }
        canvas.drawText("DotGhostBoard Offline · Zero network permissions · dotsuite.dev", MARGIN, PAGE_HEIGHT - 32f, footerPaint)
    }

    private fun generateQrBitmap(payload: String): Bitmap {
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.H,
            EncodeHintType.MARGIN to 1,
        )
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, QR_SIZE_PX, QR_SIZE_PX, hints)
        val bitmap = createBitmap(QR_SIZE_PX, QR_SIZE_PX)
        val pixels = IntArray(QR_SIZE_PX * QR_SIZE_PX)
        for (y in 0 until QR_SIZE_PX) {
            val rowOffset = y * QR_SIZE_PX
            for (x in 0 until QR_SIZE_PX) {
                pixels[rowOffset + x] = if (matrix.get(x, y)) 0xFF0B0D0E.toInt() else 0xFFFFFFFF.toInt()
            }
        }
        bitmap.setPixels(pixels, 0, QR_SIZE_PX, 0, 0, QR_SIZE_PX, QR_SIZE_PX)
        return bitmap
    }
}
