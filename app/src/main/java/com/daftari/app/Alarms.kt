package com.daftari.app

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** تنبيه موعد السداد بالجرس والإشعار في الوقت المحدد */
object DueAlarms {
    private const val CHANNEL = "due_alarm"
    private const val ACTION_DUE = "com.daftari.app.DUE"
    private const val EXTRA_ID = "entry_id"
    private const val KEY_IDS = "scheduled_ids"

    private fun pending(context: Context, id: Long): PendingIntent {
        val intent = Intent(context, DueAlarmReceiver::class.java)
            .setAction(ACTION_DUE)
            .setData(Uri.parse("daftari://due/$id"))
            .putExtra(EXTRA_ID, id)
        return PendingIntent.getBroadcast(
            context, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    fun canBeExact(context: Context): Boolean =
        Build.VERSION.SDK_INT < 31 ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun openExactSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= 31) startSafely(
            context,
            Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:" + context.packageName)
            )
        )
    }

    /** يلغي التنبيهات القديمة ويجدول كل المواعيد القادمة */
    @Synchronized
    fun sync(context: Context, items: List<DueAlarm>) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val prefs = context.getSharedPreferences("due_alarms", Context.MODE_PRIVATE)
        prefs.getStringSet(KEY_IDS, emptySet()).orEmpty()
            .mapNotNull { it.toLongOrNull() }
            .forEach { manager.cancel(pending(context, it)) }

        val now = System.currentTimeMillis()
        // حد النظام 500 تنبيه لكل تطبيق، فنجدول الأقرب أولاً
        val upcoming = items.filter { it.dueDate > now }.sortedBy { it.dueDate }.take(400)
        upcoming.forEach {
            val operation = pending(context, it.id)
            try {
                if (canBeExact(context)) {
                    manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, it.dueDate, operation)
                } else {
                    manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, it.dueDate, operation)
                }
            } catch (e: SecurityException) {
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, it.dueDate, operation)
            }
        }
        prefs.edit().putStringSet(KEY_IDS, upcoming.map { it.id.toString() }.toSet()).apply()
    }

    private fun notify(context: Context, item: DueAlarm) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return

        val bell = Uri.parse("android.resource://" + context.packageName + "/raw/bell")
        val channel = NotificationChannel(
            CHANNEL, context.getString(R.string.reminders), NotificationManager.IMPORTANCE_HIGH
        ).apply {
            setSound(
                bell,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            enableVibration(true)
        }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)

        val open = PendingIntent.getActivity(
            context, 0,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val text = item.name + ": " + formatAmount(item.amount) + " " + currencyCode(item.currencyId) +
            " (" + context.getString(if (item.type > 0) R.string.credit else R.string.debit) + ")"
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(context.getString(R.string.due_now_title))
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(item.id.toInt(), notification)
        } catch (e: SecurityException) {
            // المستخدم رفض إذن الإشعارات
        }
    }

    /** يعمل عند حلول الموعد، وبعد إعادة تشغيل الهاتف أو تحديث التطبيق */
    fun handle(context: Context, intent: Intent, done: () -> Unit) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                AppSettings.init(context)
                val items = Db.dao(context).dueAlarms().first()
                if (intent.action == ACTION_DUE) {
                    val id = intent.getLongExtra(EXTRA_ID, -1)
                    items.firstOrNull { it.id == id }?.let { notify(context, it) }
                }
                sync(context, items)
            } finally {
                done()
            }
        }
    }
}

class DueAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        DueAlarms.handle(context.applicationContext, intent) { result.finish() }
    }
}
