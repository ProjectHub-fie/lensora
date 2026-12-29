package com.lensora.app.data.reports

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import android.content.Intent
import com.lensora.app.core.common.PrivacyLog
import com.lensora.app.domain.detection.DeviceCapabilities
import com.lensora.app.domain.detection.ScanSession
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Generates a local, fully offline PDF report with LENSORA branding using the
 * Android PdfDocument API. Reports are never uploaded anywhere.
 */
@Singleton
class PdfReportGenerator @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context
) {
    private val pageWidth = 595
    private val pageHeight = 842
    private val margin = 48f
    private val contentWidth = pageWidth - margin * 2
    private val lineHeight = 22f
    private val teal = Color.rgb(38, 198, 168)
    private val navy = Color.rgb(10, 24, 35)
    private val gray = Color.rgb(90, 105, 115)

    fun generate(session: ScanSession, caps: DeviceCapabilities, outDir: File = File(context.filesDir, "reports")): File {
        outDir.mkdirs()
        val content = ReportContentBuilder.build(session, caps)
        val doc = PdfDocument()
        var page = doc.startPage(newPageInfo())
        var canvas = page.canvas
        var y = drawHeader(canvas, content)

        for (section in content.sections) {
            y = drawSection(canvas, section, y)
            if (y > pageHeight - 120) {
                doc.finishPage(page)
                page = doc.startPage(newPageInfo())
                canvas = page.canvas
                y = margin
            }
        }
        doc.finishPage(page)

        val file = File(outDir, "LENSORA_report_${session.id.take(8)}.pdf")
        try {
            FileOutputStream(file).use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
        PrivacyLog.i("PDF report written (${file.length()} bytes)")
        return file
    }

    private fun newPageInfo() = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, 1).create()

    private fun drawHeader(canvas: Canvas, content: ReportContent): Float {
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = navy
            textSize = 26f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        }
        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = gray
            textSize = 11f
        }
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = teal; strokeWidth = 2f }
        canvas.drawRect(Rect(0, 0, 10, 80), Paint().apply { color = teal })
        canvas.drawText("LENSORA", margin, 44f, titlePaint)
        var y = 74f
        canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
        y += 30f
        canvas.drawText(content.title, margin, y, titlePaint)
        y += 24f
        for (m in content.metaLines) {
            canvas.drawText(m, margin, y, metaPaint)
            y += 20f
        }
        y += 14f
        return y
    }

    private fun drawSection(canvas: Canvas, section: PdfSection, y0: Float): Float {
        var y = y0
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = navy
            textSize = 16f
            typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = navy
            textSize = 12f
        }
        y += 18f
        canvas.drawText(section.title, margin, y, titlePaint)
        y += 22f
        for (line in section.lines) {
            for (wrapped in wrap(line, textPaint, contentWidth)) {
                canvas.drawText(wrapped, margin, y, textPaint)
                y += lineHeight
            }
        }
        y += 6f
        return y
    }

    private fun wrap(text: String, paint: Paint, maxWidth: Float): List<String> {
        if (text.isEmpty()) return listOf(" ")
        val words = text.split(" ")
        val lines = ArrayList<String>()
        val current = StringBuilder()
        for (word in words) {
            val test = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(test) > maxWidth && current.isNotEmpty()) {
                lines.add(current.toString())
                current.setLength(0)
                current.append(word)
            } else {
                if (current.isEmpty()) current.append(word) else { current.append(' '); current.append(word) }
            }
        }
        if (current.isNotEmpty()) lines.add(current.toString())
        return lines
    }

    fun shareIntent(file: File): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(intent, "Share LENSORA report")
    }
}
