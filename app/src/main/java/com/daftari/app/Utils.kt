// مالك المشروع: TARIQ ALBAHRANI | الإصدار: 967.1 | البريد: Drb7rani@gmail.com
package com.daftari.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import androidx.annotation.StringRes
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

// ======================= بيانات المصمم =======================

object AppInfo {
    const val DESIGNER_AR = "طارق البحراني"
    const val DESIGNER_EN = "Tariq Al-Bahrani"
    const val TELEGRAM = "https://t.me/mrb7rani"
}

// ======================= العملات =======================

val CURRENCY_IDS = listOf(1L, 2L, 3L)

fun currencyCode(id: Long): String = when (id) {
    1L -> "YER"
    2L -> "SAR"
    else -> "USD"
}

@StringRes
fun currencyLabel(id: Long): Int = when (id) {
    1L -> R.string.currency_yer
    2L -> R.string.currency_sar
    else -> R.string.currency_usd
}

fun currencyFlag(id: Long): String = when (id) {
    1L -> "🇾🇪"
    2L -> "🇸🇦"
    else -> "🇺🇸"
}

@StringRes
fun currencyShortLabel(id: Long): Int = when (id) {
    1L -> R.string.currency_yer_short
    2L -> R.string.currency_sar_short
    else -> R.string.currency_usd_short
}

// ======================= الأرقام والمبالغ =======================

/** يحوّل الأرقام العربية ٠١٢ والفارسية ۰۱۲ إلى 012 */
fun String.toLatinDigits(): String {
    val sb = StringBuilder(length)
    for (c in this) {
        sb.append(
            when (c) {
                in '٠'..'٩' -> '0' + (c - '٠')
                in '۰'..'۹' -> '0' + (c - '۰')
                '٫' -> '.'
                '٬' -> ','
                else -> c
            }
        )
    }
    return sb.toString()
}

/** 125000000 تصبح 1,250,000 ، و 1050 تصبح 10.5 */
fun formatAmount(minor: Long): String =
    DecimalFormat("#,##0.##", DecimalFormatSymbols(Locale.US))
        .format(BigDecimal.valueOf(minor).movePointLeft(2))

/** للعرض داخل حقل التعديل بدون فواصل */
fun amountToInput(minor: Long): String =
    BigDecimal.valueOf(minor).movePointLeft(2).stripTrailingZeros().toPlainString()

/** يقرأ ما كتبه المستخدم ويعيده بالهللة، أو null إذا كان غير صالح */
fun parseAmount(text: String): Long? {
    val clean = text.toLatinDigits().replace(",", "").replace(" ", "").trim()
    val value = clean.toBigDecimalOrNull() ?: return null
    if (value.signum() <= 0) return null
    return try {
        value.setScale(2, RoundingMode.HALF_UP).movePointRight(2).longValueExact()
    } catch (e: ArithmeticException) {
        null
    }
}

/** الرصيد مع نوعه: 12,000 YER (له) */
fun balanceText(context: Context, minor: Long, currencyId: Long): String {
    val label = context.getString(if (minor >= 0) R.string.credit else R.string.debit)
    return formatAmount(abs(minor)) + " " + currencyCode(currencyId) + " (" + label + ")"
}

// ======================= التاريخ =======================

fun formatDateTime(millis: Long): String =
    SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US).format(Date(millis))

/** صيغة ثابتة بأرقام لاتينية في اللغتين: 2026/12/07 */
fun formatDate(millis: Long): String =
    SimpleDateFormat("yyyy/MM/dd", Locale.US).format(Date(millis))

// ======================= الهاتف =======================

/** 0773704090 أو 773704090 تصبح 967773704090 */
fun normalizePhone(raw: String, country: String = AppSettings.countryCode.value): String {
    val d = raw.toLatinDigits().filter { it in '0'..'9' }
    return when {
        d.isEmpty() -> ""
        d.startsWith("00") -> d.drop(2)
        d.startsWith(country) && d.length > 9 -> d
        d.startsWith("0") -> country + d.drop(1)
        d.length <= 9 -> country + d
        else -> d
    }
}

fun displayPhone(phone: String?): String =
    if (phone.isNullOrBlank()) "" else "+" + phone.filter { it in '0'..'9' }

// ======================= فتح التطبيقات =======================

tailrec fun Context.findActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

fun startSafely(context: Context, intent: Intent): Boolean = try {
    if (context.findActivity() == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(intent)
    true
} catch (e: ActivityNotFoundException) {
    false
} catch (e: SecurityException) {
    false
}

fun dial(context: Context, phone: String) {
    val digits = phone.toLatinDigits().filter { it in '0'..'9' }
    if (digits.isNotEmpty()) startSafely(context, Intent(Intent.ACTION_DIAL, Uri.parse("tel:+$digits")))
}

/** يفتح تطبيق الرسائل النصية على رقم العميل */
fun sendSms(context: Context, phone: String) {
    val digits = phone.toLatinDigits().filter { it in '0'..'9' }
    if (digits.isNotEmpty()) startSafely(context, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:+$digits")))
}

fun sendEmail(context: Context, to: String, subject: String) {
    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$to")).apply {
        putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
        putExtra(Intent.EXTRA_SUBJECT, subject)
    }
    startSafely(context, intent)
}

/** يفتح محادثة العميل مباشرة إن وُجد رقمه، وإلا يختار المستخدم جهة الاتصال */
fun openWhatsApp(context: Context, phone: String?, text: String) {
    val digits = phone.orEmpty().toLatinDigits().filter { it in '0'..'9' }
    if (digits.isNotEmpty()) {
        val url = "https://wa.me/$digits" + if (text.isNotBlank()) "?text=" + Uri.encode(text) else ""
        if (startSafely(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))) return
    }
    val toWhatsApp = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
        setPackage("com.whatsapp")
    }
    if (startSafely(context, toWhatsApp)) return
    val any = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    startSafely(context, Intent.createChooser(any, null))
}

// ======================= نص الكشف =======================

fun buildStatementText(
    context: Context,
    customer: Customer,
    currencyId: Long,
    entries: List<LedgerEntry>
): String {
    val sb = StringBuilder()
    sb.appendLine(context.getString(R.string.statement_title, customer.name))
    sb.appendLine(context.getString(currencyLabel(currencyId)))
    sb.appendLine("──────────────")
    if (entries.isEmpty()) sb.appendLine(context.getString(R.string.no_entries))
    var running = 0L
    for (e in entries) {
        running += e.amount * e.type
        sb.append(formatDate(e.date)).append(" | ")
            .append(context.getString(if (e.type > 0) R.string.credit else R.string.debit))
            .append(" ").append(formatAmount(e.amount))
        if (!e.note.isNullOrBlank()) sb.append(" | ").append(e.note)
        sb.appendLine()
    }
    sb.appendLine("──────────────")
    sb.append(context.getString(R.string.balance)).append(": ")
        .appendLine(balanceText(context, running, currencyId))
    sb.append(context.getString(R.string.sent_from_app))
    return sb.toString()
}

// ======================= البصمة وقفل الهاتف =======================

private val AUTHENTICATORS =
    BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

fun canUseBiometric(context: Context): Boolean =
    BiometricManager.from(context).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS

/** البصمة أو الوجه، ومعها رمز/نمط قفل الهاتف كبديل */
fun showBiometric(
    activity: FragmentActivity,
    title: String,
    subtitle: String,
    onSuccess: () -> Unit
) {
    if (!canUseBiometric(activity)) return
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }
        }
    )
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setSubtitle(subtitle)
        .setAllowedAuthenticators(AUTHENTICATORS)
        .build()
    prompt.authenticate(info)
}

/** يبقي رقم الهاتف وعلامة + بالترتيب الصحيح داخل النص العربي */
fun ltr(text: String): String = if (text.isBlank()) "" else "\u2066$text\u2069"

// ======================= كشف PDF =======================

object PdfExport {
    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN = 36f
    private const val ROW_H = 22f

    private fun textPaint(size: Float, color: Int, bold: Boolean = false) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    fun create(context: Context, customer: Customer, currencyId: Long, entries: List<LedgerEntry>): File {
        val rtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val brand = Color.rgb(11, 107, 83)
        val green = Color.rgb(46, 125, 50)
        val red = Color.rgb(198, 40, 40)

        val titlePaint = textPaint(20f, brand, bold = true)
        val subPaint = textPaint(12f, Color.BLACK, bold = true)
        val currencyPaint = textPaint(16f, Color.BLACK, bold = true)
        val infoPaint = textPaint(10f, Color.DKGRAY)
        val headPaint = textPaint(10f, Color.WHITE, bold = true)
        val bodyPaint = textPaint(10f, Color.BLACK)
        val totalPaint = textPaint(10f, Color.BLACK, bold = true)
        val footPaint = textPaint(8f, Color.GRAY)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val linePaint = Paint().apply { color = Color.LTGRAY; strokeWidth = 0.6f }

        val left = MARGIN
        val right = PAGE_W - MARGIN
        val usable = right - left

        // الأعمدة: التاريخ، الملاحظة، له، عليه، الرصيد (تنعكس تلقائياً في العربية)
        val fractions = floatArrayOf(0.16f, 0.36f, 0.16f, 0.16f, 0.16f)
        val colStart = FloatArray(5)
        val colEnd = FloatArray(5)
        var acc = left
        for (i in 0 until 5) {
            val w = usable * fractions[i]
            if (rtl) {
                colEnd[i] = PAGE_W - acc
                colStart[i] = colEnd[i] - w
            } else {
                colStart[i] = acc
                colEnd[i] = acc + w
            }
            acc += w
        }
        val headers = listOf(R.string.date, R.string.note, R.string.credit, R.string.debit, R.string.balance)
            .map { context.getString(it) }

        val doc = PdfDocument()
        var page: PdfDocument.Page? = null
        var pageNo = 0
        var y = 0f

        fun cell(c: Canvas, i: Int, text: String, paint: TextPaint, baseline: Float) {
            val maxW = colEnd[i] - colStart[i] - 6f
            val t = TextUtils.ellipsize(text, paint, maxW, TextUtils.TruncateAt.END).toString()
            paint.textAlign = Paint.Align.CENTER
            c.drawText(t, (colStart[i] + colEnd[i]) / 2f, baseline, paint)
        }

        fun lineAtStart(c: Canvas, text: String, paint: TextPaint, baseline: Float) {
            paint.textAlign = if (rtl) Paint.Align.RIGHT else Paint.Align.LEFT
            c.drawText(text, if (rtl) right else left, baseline, paint)
        }

        fun finishPage() {
            val p = page ?: return
            footPaint.textAlign = Paint.Align.CENTER
            p.canvas.drawText(
                context.getString(R.string.pdf_footer, pageNo), PAGE_W / 2f, PAGE_H - 18f, footPaint
            )
            doc.finishPage(p)
            page = null
        }

        fun newPage(): Canvas {
            finishPage()
            pageNo++
            val p = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create())
            page = p
            val c = p.canvas
            y = MARGIN
            if (pageNo == 1) {
                fun centered(text: String, paint: TextPaint, x: Float, maxW: Float) {
                    paint.textAlign = Paint.Align.CENTER
                    val t = TextUtils.ellipsize(text, paint, maxW, TextUtils.TruncateAt.END).toString()
                    c.drawText(t, x, y, paint)
                }
                val startX = if (rtl) right - usable / 4 else left + usable / 4
                val endX = PAGE_W - startX
                val half = usable / 2 - 8f

                y += 20f
                centered(context.getString(R.string.app_name), titlePaint, PAGE_W / 2f, usable)
                // صاحب الحساب في جهة البداية (اليمين بالعربية)، والعميل في الجهة المقابلة
                y += 26f
                centered(AppSettings.userName.value, subPaint, startX, half)
                centered(context.getString(R.string.statement_title, customer.name), subPaint, endX, half)
                y += 16f
                centered(ltr(AppSettings.userPhone.value), infoPaint, startX, half)
                centered(ltr(displayPhone(customer.phone)), infoPaint, endX, half)
                y += 24f
                centered(context.getString(currencyLabel(currencyId)), currencyPaint, PAGE_W / 2f, usable)
                y += 14f
                centered(formatDate(System.currentTimeMillis()), infoPaint, PAGE_W / 2f, usable)
                y += 10f
            }
            fill.color = brand
            c.drawRect(left, y, right, y + ROW_H, fill)
            headers.forEachIndexed { i, h -> cell(c, i, h, headPaint, y + 15f) }
            y += ROW_H
            return c
        }

        try {
            var canvas = newPage()
            var running = 0L
            var totalCredit = 0L
            var totalDebit = 0L

            if (entries.isEmpty()) {
                bodyPaint.textAlign = Paint.Align.CENTER
                canvas.drawText(context.getString(R.string.no_entries), PAGE_W / 2f, y + 16f, bodyPaint)
                y += ROW_H
            }

            entries.forEachIndexed { index, e ->
                if (y + ROW_H > PAGE_H - 40f) canvas = newPage()
                running += e.amount * e.type
                if (e.type > 0) totalCredit += e.amount else totalDebit += e.amount

                if (index % 2 == 1) {
                    fill.color = Color.rgb(242, 246, 244)
                    canvas.drawRect(left, y, right, y + ROW_H, fill)
                }
                val base = y + 15f
                bodyPaint.color = Color.BLACK
                cell(canvas, 0, formatDate(e.date), bodyPaint, base)
                cell(canvas, 1, e.note.orEmpty(), bodyPaint, base)
                bodyPaint.color = green
                cell(canvas, 2, if (e.type > 0) formatAmount(e.amount) else "", bodyPaint, base)
                bodyPaint.color = red
                cell(canvas, 3, if (e.type < 0) formatAmount(e.amount) else "", bodyPaint, base)
                bodyPaint.color = if (running >= 0) green else red
                cell(canvas, 4, formatAmount(abs(running)), bodyPaint, base)
                canvas.drawLine(left, y + ROW_H, right, y + ROW_H, linePaint)
                y += ROW_H
            }

            // صف الإجمالي
            if (y + ROW_H * 3 > PAGE_H - 40f) canvas = newPage()
            fill.color = Color.rgb(211, 241, 230)
            canvas.drawRect(left, y, right, y + ROW_H, fill)
            val base = y + 15f
            totalPaint.color = Color.BLACK
            cell(canvas, 1, context.getString(R.string.total), totalPaint, base)
            totalPaint.color = green
            cell(canvas, 2, formatAmount(totalCredit), totalPaint, base)
            totalPaint.color = red
            cell(canvas, 3, formatAmount(totalDebit), totalPaint, base)
            totalPaint.color = if (running >= 0) green else red
            cell(canvas, 4, formatAmount(abs(running)), totalPaint, base)
            y += ROW_H + 22f

            lineAtStart(
                canvas,
                context.getString(R.string.balance) + ": " + balanceText(context, running, currencyId),
                subPaint, y
            )
            finishPage()

            val dir = File(context.cacheDir, "pdf").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
            val file = File(dir, "Daftari-${customer.id}-$stamp.pdf")
            file.outputStream().use { doc.writeTo(it) }
            return file
        } finally {
            doc.close()
        }
    }
}

/** مشاركة ملف PDF (واتساب أو أي تطبيق آخر) */
fun sharePdf(context: Context, file: File) {
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "application/pdf"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri("", uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    startSafely(context, Intent.createChooser(send, context.getString(R.string.share_pdf)))
}
