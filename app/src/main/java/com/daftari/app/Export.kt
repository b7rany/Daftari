package com.daftari.app

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import androidx.core.content.FileProvider
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

/** تصدير كشف العميل: Word و صورة و ملف نصي (ملف PDF في PdfExport) */
object StatementExport {

    private const val DOCX_MIME = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

    /** المجلد المسموح به في file_paths.xml */
    private fun newFile(context: Context, customer: Customer, ext: String): File {
        val dir = File(context.cacheDir, "pdf").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        return File(dir, "Daftari-${customer.id}-${System.currentTimeMillis()}.$ext")
    }

    fun share(context: Context, file: File) {
        val mime = when (file.extension) {
            "docx" -> DOCX_MIME
            "png" -> "image/png"
            "txt" -> "text/plain"
            else -> "application/pdf"
        }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startSafely(context, Intent.createChooser(send, context.getString(R.string.share_statement)))
    }

    /** إيصال PDF مستقل للعملية، مع إبقاء سجل الحساب كما هو. */
    fun receipt(context: Context, customer: Customer, entry: LedgerEntry, currencyId: Long): File {
        val dir = File(context.cacheDir, "pdf").apply { mkdirs() }
        val file = File(dir, "Daftari-receipt-${entry.id}-${System.currentTimeMillis()}.pdf")
        val document = PdfDocument()
        try {
            val page = document.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
            val canvas = page.canvas
            val title = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(11, 107, 83)
                textSize = 25f
                textAlign = Paint.Align.CENTER
                typeface = Typeface.DEFAULT_BOLD
            }
            val body = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 17f
                textAlign = Paint.Align.RIGHT
            }
            val muted = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.DKGRAY
                textSize = 12f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(context.getString(R.string.payment_receipt), 297.5f, 90f, title)
            canvas.drawLine(48f, 115f, 547f, 115f, body)
            val rows = listOf(
                context.getString(R.string.customer_name) + ": " + customer.name,
                context.getString(R.string.date) + ": " + formatDateTime(entry.date),
                context.getString(R.string.amount) + ": " + formatAmount(entry.amount) + " " + currencyCode(currencyId),
                context.getString(R.string.options) + ": " + context.getString(if (entry.type > 0) R.string.credit else R.string.debit),
                context.getString(R.string.note) + ": " + entry.note.orEmpty(),
                context.getString(R.string.due_date) + ": " + (entry.dueDate?.let { formatDateTime(it) } ?: "—")
            )
            rows.forEachIndexed { index, value ->
                canvas.drawText(value, 535f, 170f + index * 48f, body)
            }
            canvas.drawLine(48f, 500f, 547f, 500f, body)
            canvas.drawText(context.getString(R.string.sent_from_app), 297.5f, 530f, muted)
            document.finishPage(page)
            file.outputStream().use { document.writeTo(it) }
            return file
        } finally {
            document.close()
        }
    }

    // ---------- ملف نصي ----------

    fun text(context: Context, customer: Customer, currencyId: Long, entries: List<LedgerEntry>): File {
        val file = newFile(context, customer, "txt")
        file.writeText("\uFEFF" + buildStatementText(context, customer, currencyId, entries), Charsets.UTF_8)
        return file
    }

    // ---------- Word ----------

    fun word(context: Context, customer: Customer, currencyId: Long, entries: List<LedgerEntry>): File {
        val rtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL

        fun para(text: String, size: Int = 10, bold: Boolean = false, color: String = "000000"): String {
            val b = if (bold) "<w:b/><w:bCs/>" else ""
            return "<w:p><w:pPr>" + (if (rtl) "<w:bidi/>" else "") +
                "<w:spacing w:after=\"40\"/><w:jc w:val=\"center\"/></w:pPr>" +
                "<w:r><w:rPr>$b<w:color w:val=\"$color\"/><w:sz w:val=\"${size * 2}\"/>" +
                "<w:szCs w:val=\"${size * 2}\"/>" + (if (rtl) "<w:rtl/>" else "") + "</w:rPr>" +
                "<w:t xml:space=\"preserve\">${escapeXml(text)}</w:t></w:r></w:p>"
        }

        fun cell(width: Int, content: String, fill: String? = null): String =
            "<w:tc><w:tcPr><w:tcW w:w=\"$width\" w:type=\"dxa\"/>" +
                (if (fill != null) "<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"$fill\"/>" else "") +
                "</w:tcPr>$content</w:tc>"

        fun table(widths: List<Int>, borders: Boolean, rows: List<String>): String {
            val line = if (borders) "w:val=\"single\" w:sz=\"4\" w:color=\"BFC9C3\"" else "w:val=\"nil\""
            val sides = listOf("top", "left", "bottom", "right", "insideH", "insideV")
                .joinToString("") { "<w:$it $line/>" }
            return "<w:tbl><w:tblPr>" + (if (rtl) "<w:bidiVisual/>" else "") +
                "<w:tblW w:w=\"${widths.sum()}\" w:type=\"dxa\"/><w:tblBorders>$sides</w:tblBorders></w:tblPr>" +
                "<w:tblGrid>" + widths.joinToString("") { "<w:gridCol w:w=\"$it\"/>" } + "</w:tblGrid>" +
                rows.joinToString("") { "<w:tr>$it</w:tr>" } + "</w:tbl>"
        }

        val brand = "0B6B53"
        val green = "2E7D32"
        val red = "C62828"
        val widths = listOf(1700, 3600, 1550, 1550, 1700)

        val header = table(
            listOf(5050, 5050), false,
            listOf(
                cell(5050, para(AppSettings.userName.value, 13, true)) +
                    cell(5050, para(context.getString(R.string.statement_title, customer.name), 13, true)),
                cell(5050, para(ltr(AppSettings.userPhone.value), 11)) +
                    cell(5050, para(ltr(displayPhone(customer.phone)), 11))
            )
        )

        val rows = mutableListOf(
            listOf(R.string.date, R.string.note, R.string.credit, R.string.debit, R.string.balance)
                .mapIndexed { i, id ->
                    cell(widths[i], para(context.getString(id), 10, true, "FFFFFF"), brand)
                }.joinToString("")
        )
        var running = 0L
        var credit = 0L
        var debit = 0L
        for (e in entries) {
            running += e.amount * e.type
            if (e.type > 0) credit += e.amount else debit += e.amount
            rows.add(
                cell(widths[0], para(formatDate(e.date))) +
                    cell(widths[1], para(e.note.orEmpty())) +
                    cell(widths[2], para(if (e.type > 0) formatAmount(e.amount) else "", color = green)) +
                    cell(widths[3], para(if (e.type < 0) formatAmount(e.amount) else "", color = red)) +
                    cell(widths[4], para(formatAmount(abs(running)), color = if (running >= 0) green else red))
            )
        }
        val total = "D3F1E6"
        rows.add(
            cell(widths[0], para(""), total) +
                cell(widths[1], para(context.getString(R.string.total), bold = true), total) +
                cell(widths[2], para(formatAmount(credit), bold = true, color = green), total) +
                cell(widths[3], para(formatAmount(debit), bold = true, color = red), total) +
                cell(widths[4], para(formatAmount(abs(running)), bold = true), total)
        )

        val body = para(context.getString(R.string.app_name), 22, true, brand) +
            header +
            para(context.getString(currencyLabel(currencyId)), 16, true) +
            para(formatDate(System.currentTimeMillis()), 9, color = "555555") +
            table(widths, true, rows) +
            para(
                context.getString(R.string.balance) + ": " + balanceText(context, running, currencyId),
                12, true
            )

        val ns = "http://schemas.openxmlformats.org"
        val head = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
        val parts = mapOf(
            "[Content_Types].xml" to "$head<Types xmlns=\"$ns/package/2006/content-types\">" +
                "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                "<Override PartName=\"/word/document.xml\" ContentType=\"$DOCX_MIME.main+xml\"/>" +
                "</Types>",
            "_rels/.rels" to "$head<Relationships xmlns=\"$ns/package/2006/relationships\">" +
                "<Relationship Id=\"rId1\" Type=\"$ns/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>" +
                "</Relationships>",
            "word/document.xml" to "$head<w:document xmlns:w=\"$ns/wordprocessingml/2006/main\"><w:body>" +
                body +
                "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/>" +
                "<w:pgMar w:top=\"900\" w:right=\"900\" w:bottom=\"900\" w:left=\"900\" " +
                "w:header=\"400\" w:footer=\"400\" w:gutter=\"0\"/></w:sectPr></w:body></w:document>"
        )

        val file = newFile(context, customer, "docx")
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, xml) in parts) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(xml.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return file
    }

    private fun escapeXml(s: String): String = s
        .filter { it == '\n' || it == '\t' || it >= ' ' }
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    // ---------- صورة ----------

    /** صورة PNG لآخر 100 عملية، وما قبلها يظهر كرصيد سابق */
    fun image(context: Context, customer: Customer, currencyId: Long, entries: List<LedgerEntry>): File {
        val rtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val width = 1080
        val margin = 40f
        val rowH = 60f
        val shown = entries.takeLast(100)
        val older = entries.dropLast(shown.size).sumOf { it.amount * it.type }
        val extra = if (entries.size > shown.size) 1 else 0
        val height = (300 + rowH * (shown.size + extra + 1) + 140).toInt()

        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        val brand = Color.rgb(11, 107, 83)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG)
        val fill = Paint()

        fun draw(text: String, x: Float, y: Float, maxW: Float, size: Float, color: Int) {
            paint.isFakeBoldText = size >= 34f
            paint.textSize = size
            paint.color = color
            paint.textAlign = Paint.Align.CENTER
            val t = TextUtils.ellipsize(text, paint, maxW, TextUtils.TruncateAt.END).toString()
            canvas.drawText(t, x, y, paint)
        }

        val usable = width - margin * 2
        draw(context.getString(R.string.app_name), width / 2f, 70f, usable, 52f, brand)
        val startX = if (rtl) width - margin - usable / 4 else margin + usable / 4
        val endX = width - startX
        val half = usable / 2 - 16f
        draw(AppSettings.userName.value, startX, 130f, half, 34f, Color.BLACK)
        draw(ltr(AppSettings.userPhone.value), startX, 172f, half, 28f, Color.DKGRAY)
        draw(context.getString(R.string.statement_title, customer.name), endX, 130f, half, 34f, Color.BLACK)
        draw(ltr(displayPhone(customer.phone)), endX, 172f, half, 28f, Color.DKGRAY)
        draw(context.getString(currencyLabel(currencyId)), width / 2f, 228f, usable, 42f, Color.BLACK)

        // الأعمدة: التاريخ، الملاحظة، المبلغ، الرصيد
        val widths = floatArrayOf(0.22f, 0.36f, 0.21f, 0.21f)
        var y = 250f
        fun row(cells: List<String>, colors: List<Int>, background: Int?) {
            if (background != null) {
                fill.color = background
                canvas.drawRect(margin, y, width - margin, y + rowH, fill)
            }
            var acc = 0f
            for (i in cells.indices) {
                val w = usable * widths[i]
                val center = margin + acc + w / 2
                draw(cells[i], if (rtl) width - center else center, y + 40f, w - 12f, 28f, colors[i])
                acc += w
            }
            y += rowH
        }

        val black = Color.BLACK
        val green = Color.rgb(46, 125, 50)
        val red = Color.rgb(198, 40, 40)
        row(
            listOf(R.string.date, R.string.note, R.string.amount_column, R.string.balance)
                .map { context.getString(it) },
            List(4) { Color.WHITE }, brand
        )
        var running = older
        if (extra == 1) row(
            listOf("", context.getString(R.string.previous_balance), "", formatAmount(abs(older))),
            listOf(black, black, black, if (older >= 0) green else red), null
        )
        shown.forEachIndexed { i, e ->
            running += e.amount * e.type
            row(
                listOf(
                    formatDate(e.date), e.note.orEmpty(),
                    (if (e.type > 0) "↑ " else "↓ ") + formatAmount(e.amount), formatAmount(abs(running))
                ),
                listOf(black, black, if (e.type > 0) green else red, if (running >= 0) green else red),
                if (i % 2 == 1) Color.rgb(242, 246, 244) else null
            )
        }
        draw(
            context.getString(R.string.balance) + ": " + balanceText(context, running, currencyId),
            width / 2f, y + 70f, usable, 38f, if (running >= 0) green else red
        )

        val file = newFile(context, customer, "png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        return file
    }
}
