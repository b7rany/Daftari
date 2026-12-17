package com.daftari.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

// ======================= الإشعارات =======================

const val CHANNEL_DUE = "due_reminders"
private const val NOTIFICATION_DUE_ID = 1001
private const val CHANNEL_DRIVE = "drive_sync"
private const val NOTIFICATION_DRIVE_ID = 1002
private const val WORK_DUE = "due_reminders"
private const val WORK_DRIVE = "drive_backup"
private const val WORK_DRIVE_CHANGE = "drive_backup_after_change"
private const val WORK_LOCAL_BACKUP = "local_daily_backup"

fun createNotificationChannel(context: Context) {
    val channel = NotificationChannel(
        CHANNEL_DUE,
        context.getString(R.string.reminders),
        NotificationManager.IMPORTANCE_DEFAULT
    ).apply { description = context.getString(R.string.reminders_desc) }
    val manager = context.getSystemService(NotificationManager::class.java)
    manager?.createNotificationChannel(channel)
    val driveChannel = NotificationChannel(
        CHANNEL_DRIVE,
        "مزامنة Google Drive",
        NotificationManager.IMPORTANCE_DEFAULT
    ).apply { description = "إشعار عند اكتمال النسخ الاحتياطي بنجاح" }
    manager?.createNotificationChannel(driveChannel)
}

fun showDueNotification(context: Context, items: List<DueItem>) {
    if (items.isEmpty()) return
    if (Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
        != PackageManager.PERMISSION_GRANTED
    ) return

    val lines = items.map { "${it.name}: ${formatAmount(it.amount)} ${currencyCode(it.currencyId)}" }

    val open = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    val style = NotificationCompat.InboxStyle()
    lines.take(6).forEach { style.addLine(it) }
    if (lines.size > 6) style.setSummaryText("+${lines.size - 6}")

    val notification = NotificationCompat.Builder(context, CHANNEL_DUE)
        .setSmallIcon(android.R.drawable.ic_popup_reminder)
        .setContentTitle(context.getString(R.string.due_today_title, items.size))
        .setContentText(lines.first())
        .setStyle(style)
        .setContentIntent(open)
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .build()

    try {
        NotificationManagerCompat.from(context).notify(NOTIFICATION_DUE_ID, notification)
    } catch (e: SecurityException) {
        // المستخدم رفض إذن الإشعارات
    }
}


fun showDriveSyncNotification(context: Context) {
    if (Build.VERSION.SDK_INT >= 33 &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
        != PackageManager.PERMISSION_GRANTED
    ) return

    val notification = NotificationCompat.Builder(context, CHANNEL_DRIVE)
        .setSmallIcon(android.R.drawable.stat_sys_upload_done)
        .setContentTitle("تمت المزامنة")
        .setContentText("تم حفظ النسخة الاحتياطية على Google Drive بنجاح")
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .build()

    try {
        NotificationManagerCompat.from(context).notify(NOTIFICATION_DRIVE_ID, notification)
    } catch (e: SecurityException) {
        // لا يتوقف النسخ الاحتياطي إذا كان إذن الإشعارات مرفوضاً.
    }
}

// ======================= تذكير السداد اليومي =======================

class DueReminderWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        AppSettings.init(applicationContext)
        if (!AppSettings.reminders.value) return Result.success()

        // مواعيد السداد محفوظة كمنتصف ليل UTC من منتقي التاريخ
        val from = LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val to = from + TimeUnit.DAYS.toMillis(1)

        val items = Db.dao(applicationContext).dueBetween(from, to)
        showDueNotification(applicationContext, items)
        return Result.success()
    }
}

/** يجدول التذكير كل يوم الساعة 9 صباحاً */
fun scheduleDueReminders(context: Context) {
    val now = LocalDateTime.now()
    var next = now.toLocalDate().atTime(LocalTime.of(9, 0))
    if (!next.isAfter(now)) next = next.plusDays(1)
    val delay = Duration.between(now, next).toMillis()

    val request = PeriodicWorkRequestBuilder<DueReminderWorker>(1, TimeUnit.DAYS)
        .setInitialDelay(delay, TimeUnit.MILLISECONDS)
        .build()

    WorkManager.getInstance(context)
        .enqueueUniquePeriodicWork(WORK_DUE, ExistingPeriodicWorkPolicy.KEEP, request)
}

/** يلغي أي تذكير آلي سبق جدولته في إصدار أقدم. */
fun disableAutomaticDueReminders(context: Context) {
    WorkManager.getInstance(context).cancelUniqueWork(WORK_DUE)
}

// ======================= Google Drive =======================

object DriveSync {
    private const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
    private const val FILE_NAME = "daftari-backup.json"
    private const val FILES = "https://www.googleapis.com/drive/v3/files"
    private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"

    fun request(): AuthorizationRequest = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(SCOPE)))
        .build()

    /** صلاحية بدون واجهة، للنسخ التلقائي. تعيد null إذا لم يوافق المستخدم بعد */
    suspend fun silentToken(context: Context): String? = withContext(Dispatchers.IO) {
        val result = Tasks.await(
            Identity.getAuthorizationClient(context).authorize(request()),
            30, TimeUnit.SECONDS
        )
        if (result.hasResolution()) null else result.accessToken
    }

    private fun open(url: String, token: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer $token")
        }

    private fun HttpURLConnection.readOk(): String {
        try {
            val code = responseCode
            if (code !in 200..299) {
                val err = errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                error("Drive $code $err")
            }
            return inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            disconnect()
        }
    }

    private fun findFileId(token: String): String? {
        val q = URLEncoder.encode("name='$FILE_NAME' and trashed=false", "UTF-8")
        val json = JSONObject(
            open("$FILES?spaces=appDataFolder&q=$q&fields=files(id)", token).readOk()
        )
        val files = json.getJSONArray("files")
        return if (files.length() > 0) files.getJSONObject(0).getString("id") else null
    }

    /** يرفع النسخة إلى مجلد التطبيق المخفي في Drive ويستبدل النسخة السابقة */
    suspend fun upload(token: String, json: String) = withContext(Dispatchers.IO) {
        val id = findFileId(token)
        val meta = JSONObject().put("name", FILE_NAME)
        if (id == null) meta.put("parents", JSONArray().put("appDataFolder"))

        val boundary = "daftari_part_boundary"
        val body = "--$boundary\r\n" +
            "Content-Type: application/json; charset=UTF-8\r\n\r\n" +
            meta.toString() + "\r\n" +
            "--$boundary\r\n" +
            "Content-Type: application/json; charset=UTF-8\r\n\r\n" +
            json + "\r\n" +
            "--$boundary--"

        val url = UPLOAD + (if (id == null) "" else "/$id") + "?uploadType=multipart"
        val c = open(url, token)
        c.requestMethod = "POST"
        if (id != null) c.setRequestProperty("X-HTTP-Method-Override", "PATCH")
        c.setRequestProperty("Content-Type", "multipart/related; boundary=$boundary")
        c.doOutput = true
        c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        c.readOk()

        AppSettings.setLastSync(System.currentTimeMillis())
    }

    /** يعيد محتوى النسخة، أو null إذا لم توجد نسخة في Drive */
    suspend fun download(token: String): String? = withContext(Dispatchers.IO) {
        val id = findFileId(token) ?: return@withContext null
        open("$FILES/$id?alt=media", token).readOk()
    }
}

// ======================= النسخ الاحتياطي المحلي اليومي =======================

class LocalDailyBackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        AppSettings.init(applicationContext)
        if (!AppSettings.localAuto.value) return Result.success()

        return try {
            val json = Backup.toJson(applicationContext, Db.dao(applicationContext))
            withContext(Dispatchers.IO) {
                saveLocalJsonBackup(applicationContext, json)
            }
            AppSettings.setLastBackup(System.currentTimeMillis())
            Result.success()
        } catch (e: Exception) {
            // إعادة المحاولة بدلاً من إيقاف النسخ الدوري نهائياً عند تعثر مؤقت.
            Result.retry()
        }
    }
}

private fun saveLocalJsonBackup(context: Context, json: String) {
    val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
    val fileName = "Daftari-backup-$stamp.json"

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOCUMENTS + "/daftari"
            )
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = MediaStore.Files.getContentUri("external")
        val uri = context.contentResolver.insert(collection, values)
            ?: error("تعذر إنشاء ملف النسخة المحلية")

        try {
            context.contentResolver.openOutputStream(uri, "w")?.use {
                it.write(json.toByteArray(Charsets.UTF_8))
            } ?: error("تعذر فتح ملف النسخة المحلية")

            val completed = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            context.contentResolver.update(uri, completed, null, null)
        } catch (e: Exception) {
            context.contentResolver.delete(uri, null, null)
            throw e
        }
    } else {
        if (ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            throw SecurityException("إذن التخزين غير متاح")
        }

        val directory = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
            "daftari"
        )
        if (!directory.exists() && !directory.mkdirs()) {
            error("تعذر إنشاء مجلد النسخ المحلية")
        }
        FileOutputStream(File(directory, fileName)).use {
            it.write(json.toByteArray(Charsets.UTF_8))
        }
    }
}

/** تشغيل أو إيقاف النسخ الاحتياطي المحلي اليومي دون اتصال بالإنترنت. */
fun setLocalDailyBackup(context: Context, enabled: Boolean) {
    val workManager = WorkManager.getInstance(context)
    if (!enabled) {
        workManager.cancelUniqueWork(WORK_LOCAL_BACKUP)
        return
    }

    val request = PeriodicWorkRequestBuilder<LocalDailyBackupWorker>(1, TimeUnit.DAYS)
        .build()
    workManager.enqueueUniquePeriodicWork(
        WORK_LOCAL_BACKUP,
        ExistingPeriodicWorkPolicy.KEEP,
        request
    )
}

// ======================= النسخ التلقائي اليومي إلى Drive =======================

class DriveBackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        AppSettings.init(applicationContext)
        if (!AppSettings.driveAuto.value) return Result.success()
        return try {
            val token = DriveSync.silentToken(applicationContext) ?: return Result.retry()
            DriveSync.upload(token, Backup.toJson(Db.dao(applicationContext)))
            createNotificationChannel(applicationContext)
            showDriveSyncNotification(applicationContext)
            Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}

/** تشغيل أو إيقاف النسخ التلقائي اليومي (يعمل فقط عند الاتصال بالإنترنت) */
/** مزامنة مؤجلة قصيرة بعد أي تعديل، وتنتظر عودة الإنترنت إذا كان منقطعاً. */
fun scheduleDriveSyncOnChange(context: Context) {
    AppSettings.init(context)
    if (!AppSettings.driveAuto.value) return

    val request = OneTimeWorkRequestBuilder<DriveBackupWorker>()
        .setConstraints(
            Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        )
        .setInitialDelay(5, TimeUnit.SECONDS)
        .build()

    WorkManager.getInstance(context).enqueueUniqueWork(
        WORK_DRIVE_CHANGE,
        ExistingWorkPolicy.REPLACE,
        request
    )
}

/** تشغيل أو إيقاف النسخ التلقائي اليومي، مع المزامنة بعد التعديلات وعند توفر الإنترنت. */
fun setDriveAutoBackup(context: Context, enabled: Boolean) {
    val wm = WorkManager.getInstance(context)
    if (!enabled) {
        wm.cancelUniqueWork(WORK_DRIVE)
        wm.cancelUniqueWork(WORK_DRIVE_CHANGE)
        return
    }
    val request = PeriodicWorkRequestBuilder<DriveBackupWorker>(1, TimeUnit.DAYS)
        .setConstraints(
            Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        )
        .build()
    wm.enqueueUniquePeriodicWork(WORK_DRIVE, ExistingPeriodicWorkPolicy.KEEP, request)
    scheduleDriveSyncOnChange(context)
}
