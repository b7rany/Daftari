package com.daftari.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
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
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// ======================= الإشعارات =======================

const val CHANNEL_DUE = "due_reminders"
private const val NOTIFICATION_DUE_ID = 1001
private const val CHANNEL_DRIVE = "drive_sync"
private const val NOTIFICATION_DRIVE_ID = 1002
private const val WORK_DUE = "due_reminders"
private const val WORK_DRIVE = "drive_backup"
private const val WORK_DRIVE_CHANGE = "drive_backup_after_change"
private const val WORK_LOCAL_BACKUP = "local_backup_daily"
private const val WORK_LOCAL_BACKUP_CHANGE = "local_backup_after_change"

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


// ======================= النسخ الاحتياطي المحلي =======================

object LocalBackup {
    private const val PREFS = "local_backup"
    private const val TREE_URI = "documents_tree_uri"
    private const val FOLDER_NAME = "Daftari"
    private const val FILE_NAME = "daftari-backup.zip"
    private const val TEMP_NAME = "daftari-backup.tmp.zip"
    private const val PREVIOUS_NAME = "daftari-backup.previous.zip"
    private val mutex = Mutex()

    fun setFolderUri(context: Context, uri: Uri) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(TREE_URI, uri.toString()).apply()
    }

    fun hasFolder(context: Context): Boolean =
        !context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(TREE_URI, null).isNullOrBlank()

    private fun folder(context: Context): DocumentFile {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(TREE_URI, null) ?: error("لم يتم اختيار مجلد النسخ الاحتياطي")
        val tree = DocumentFile.fromTreeUri(context, Uri.parse(raw))
            ?: error("مجلد النسخ الاحتياطي غير متاح")
        require(tree.canWrite()) { "لا توجد صلاحية للكتابة في مجلد النسخ الاحتياطي" }
        val existing = tree.findFile(FOLDER_NAME)
        if (existing != null) {
            require(existing.isDirectory) { "يوجد ملف باسم Daftari بدلاً من المجلد" }
            return existing
        }
        return tree.createDirectory(FOLDER_NAME)
            ?: error("تعذر إنشاء مجلد Daftari")
    }

    fun hasBackup(context: Context): Boolean = try {
        folder(context).findFile(FILE_NAME)?.let { it.isFile && it.length() > 0L } == true
    } catch (_: Exception) {
        false
    }

    suspend fun create(context: Context) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val dir = folder(context)

            // استعادة النسخة السابقة تلقائياً إذا انقطع التطبيق أثناء تبديل الملف.
            var current = dir.findFile(FILE_NAME)
            val previous = dir.findFile(PREVIOUS_NAME)
            if (current == null && previous != null) {
                check(previous.renameTo(FILE_NAME)) { "تعذرت استعادة النسخة السابقة" }
                current = dir.findFile(FILE_NAME)
            } else if (current != null && previous != null) {
                // عند إغلاق التطبيق أثناء تبديل الملف، لا نحذف السابق قبل فحص الجديد.
                val currentIsValid = try {
                    validateArchive(context, current)
                    true
                } catch (_: Exception) {
                    false
                }
                if (currentIsValid) {
                    previous.delete()
                } else {
                    current.delete()
                    check(previous.renameTo(FILE_NAME)) { "تعذرت استعادة النسخة السليمة السابقة" }
                    current = dir.findFile(FILE_NAME)
                }
            }

            dir.findFile(TEMP_NAME)?.delete()
            val temp = dir.createFile("application/zip", TEMP_NAME)
                ?: error("تعذر إنشاء ملف النسخة المؤقت")

            var movedOld = false
            var promoted = false
            try {
                Backup.exportTo(context, Db.dao(context), temp.uri, updateLastBackup = false)
                validateArchive(context, temp)

                current = dir.findFile(FILE_NAME)
                if (current != null) {
                    check(current.renameTo(PREVIOUS_NAME)) {
                        "تعذر الاحتفاظ بالنسخة السابقة قبل التحديث"
                    }
                    movedOld = true
                }

                check(temp.renameTo(FILE_NAME)) {
                    "تعذر اعتماد النسخة الجديدة؛ بقيت النسخة السابقة محفوظة"
                }
                promoted = true
                val finalFile = dir.findFile(FILE_NAME)
                    ?: error("لم يتم العثور على النسخة بعد حفظها")
                validateArchive(context, finalFile)

                if (movedOld) dir.findFile(PREVIOUS_NAME)?.delete()
                AppSettings.setLastBackup(System.currentTimeMillis())
            } catch (e: Exception) {
                dir.findFile(TEMP_NAME)?.delete()
                if (promoted) dir.findFile(FILE_NAME)?.delete()
                if (movedOld) dir.findFile(PREVIOUS_NAME)?.renameTo(FILE_NAME)
                throw e
            }
        }
    }

    private fun validateArchive(context: Context, file: DocumentFile) {
        val json = context.contentResolver.openInputStream(file.uri)?.use { input ->
            ZipInputStream(input).use { zip ->
                var found: String? = null
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.name == "backup.json") {
                        found = zip.readBytes().toString(Charsets.UTF_8)
                        break
                    }
                    zip.closeEntry()
                }
                found
            }
        } ?: error("تعذرت قراءة النسخة المحلية")
        val root = JSONObject(json)
        require(root.optString("app") == "daftari" &&
            root.has("customers") && root.has("entries")) {
            "ملف النسخة المحلية غير مكتمل"
        }
    }

    suspend fun restore(context: Context) = withContext(Dispatchers.IO) {
        val file = folder(context).findFile(FILE_NAME)
            ?: error("لا توجد نسخة محلية للاستعادة")
        require(file.length() > 0L) { "ملف النسخة المحلية فارغ" }
        Backup.importFrom(context, Db.dao(context), file.uri)
    }
}

class LocalBackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        if (!LocalBackup.hasFolder(applicationContext)) return Result.success()
        return try {
            LocalBackup.create(applicationContext)
            Result.success()
        } catch (e: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}

/** نسخة محلية يومية، لا تحتاج إلى الإنترنت. */
fun scheduleLocalBackup(context: Context) {
    if (!LocalBackup.hasFolder(context)) return
    val request = PeriodicWorkRequestBuilder<LocalBackupWorker>(24, TimeUnit.HOURS).build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(
        WORK_LOCAL_BACKUP, ExistingPeriodicWorkPolicy.KEEP, request
    )
}

/** تحديث النسخة المحلية بعد التغييرات مع مهلة قصيرة لتجميع التعديلات المتتابعة. */
fun scheduleLocalBackupOnChange(context: Context) {
    if (!LocalBackup.hasFolder(context)) return
    val request = OneTimeWorkRequestBuilder<LocalBackupWorker>()
        .setInitialDelay(30, TimeUnit.SECONDS)
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(
        WORK_LOCAL_BACKUP_CHANGE, ExistingWorkPolicy.REPLACE, request
    )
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
