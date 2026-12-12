package com.daftari.app

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** تظهر مرة واحدة بعد الترقية فوق إصدار مثبت، ولا تظهر عند أول تثبيت. */
@Composable
fun UpdateNotice() {
    val context = LocalContext.current
    val version = BuildConfig.VERSION_NAME
    val prefs = remember(context) {
        context.getSharedPreferences("daftari_update_notice", Context.MODE_PRIVATE)
    }

    val shouldShow = remember(context, version) {
        val seenVersion = prefs.getString("seen_version", null)
        if (seenVersion != null) {
            seenVersion != version
        } else {
            val wasUpdated = runCatching {
                val info = context.packageManager.getPackageInfo(context.packageName, 0)
                info.lastUpdateTime > info.firstInstallTime + 1_000L
            }.getOrDefault(false)
            if (!wasUpdated) {
                prefs.edit().putString("seen_version", version).apply()
            }
            wasUpdated
        }
    }

    var visible by remember(version) { mutableStateOf(shouldShow) }
    if (!visible) return

    AlertDialog(
        onDismissRequest = { },
        title = {
            Text("تم تحديث تطبيق دفتري")
        },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("الإصدار الجديد: $version", style = MaterialTheme.typography.titleSmall)
                Text("أبرز الإضافات والتحسينات:", style = MaterialTheme.typography.titleMedium)
                val updates = listOf(
                    "إنشاء حساب عند أول تشغيل باسم المستخدم ورقم الهاتف وكلمة مرور وسؤال سري من قائمة جاهزة.",
                    "استعادة كلمة المرور وتغييرها وتغيير السؤال السري.",
                    "حفظ البيانات فوراً على الجهاز، مع الاحتفاظ بها عند انقطاع الإنترنت.",
                    "مزامنة Google Drive بعد إنشاء حساب أو إضافة مبلغ أو تعديل البيانات، وعند عودة الاتصال بالإنترنت.",
                    "المحافظة على ربط Google Drive وصلاحياته وملف النسخة الاحتياطية الأصلي.",
                    "تنبيهات السداد في التاريخ والوقت المحددين، مع إعادة جدولة التنبيهات بعد إعادة تشغيل الهاتف أو تحديث التطبيق.",
                    "مشاركة كشوف الحساب عبر واتساب وPDF وWord والصورة والملف النصي.",
                    "تحسين الثيمات والوضع النهاري والليلي والتلقائي وإمكانية اختيار صورة للخلفية.",
                    "إضافة شاشة العملاء والتقارير وترتيب الحسابات وإخفاء الأرصدة.",
                    "تحسين عرض العملات والبحث وأدوات الحسابات وكشوف الحساب."
                )
                updates.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                Text(
                    "شكراً لاستخدامك دفتري.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    prefs.edit().putString("seen_version", version).apply()
                    visible = false
                }
            ) {
                Text("إغلاق")
            }
        }
    )
}
