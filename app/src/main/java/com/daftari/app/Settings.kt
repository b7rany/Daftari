package com.daftari.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import com.google.android.gms.auth.api.identity.Identity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// =====================================================================
// نقطة الربط مع Data.kt
// كل ما يخص AppSettings و SecurityStore و Backup موجود هنا فقط.
// إذا ظهر خطأ في اسم دالة، يكفي تعديل هذا القسم.
// =====================================================================

private object SettingsBridge {
    // ---- قراءة الإعدادات ----
    @Composable fun biometric(): Boolean = AppSettings.biometric.collectAsState().value
    @Composable fun countryCode(): String = AppSettings.countryCode.collectAsState().value
    @Composable fun defaultCurrency(): Long = AppSettings.defaultCurrency.collectAsState().value
    @Composable fun lastBackup(): Long = AppSettings.lastBackup.collectAsState().value
    @Composable fun lastSync(): Long = AppSettings.lastSync.collectAsState().value

    // ---- حفظ الإعدادات ----
    fun setTheme(v: Int) { AppSettings.setTheme(v) }
    fun setLockEnabled(v: Boolean) { AppSettings.setLockEnabled(v) }
    fun setBiometric(v: Boolean) { AppSettings.setBiometric(v) }
    fun setReminders(v: Boolean) { AppSettings.setReminders(v) }
    fun setDriveAuto(v: Boolean) { AppSettings.setDriveAuto(v) }
    fun setCountryCode(v: String) { AppSettings.setCountryCode(v) }
    fun setDefaultCurrency(v: Long) { AppSettings.setDefaultCurrency(v) }
    fun setLastBackup(v: Long) { AppSettings.setLastBackup(v) }

    // ---- كلمة السر والسؤال السري ----
    suspend fun setup(s: SecurityStore, password: String, question: String, answer: String) {
        s.setup(password, question, answer)
    }
    suspend fun checkPassword(s: SecurityStore, password: String): Boolean = s.checkPassword(password)
    suspend fun changePassword(s: SecurityStore, oldPassword: String, newPassword: String): Boolean =
        s.changePassword(oldPassword, newPassword)
    suspend fun changeQuestion(s: SecurityStore, password: String, question: String, answer: String): Boolean =
        s.changeQuestion(password, question, answer)
    fun currentQuestion(s: SecurityStore): String = s.question ?: ""

    // ---- النسخ الاحتياطي ----
    suspend fun exportJson(context: Context): String = withContext(Dispatchers.IO) {
        Backup.toJson(Db.dao(context))
    }
    suspend fun importJson(context: Context, json: String) = withContext(Dispatchers.IO) {
        Backup.fromJson(Db.dao(context), json)
    }
}

// ======================= أنواع داخلية =======================

private enum class SettingsChoice { THEME, LANGUAGE, CURRENCY, COUNTRY, SORT }
private enum class SettingsSecurity { SETUP, DISABLE, PASSWORD, QUESTION }
private enum class SettingsConfirm { FILE_RESTORE, LOCAL_RESTORE, DRIVE_RESTORE }
private enum class SettingsDrive { UPLOAD, RESTORE, AUTO }

private val COUNTRY_CODES = listOf("967", "966")

// ======================= اللغة =======================

private fun currentLanguage(): String {
    val locales = AppCompatDelegate.getApplicationLocales()
    val lang = if (locales.isEmpty) Locale.getDefault().language else locales[0]?.language
    return if (lang == "en") "en" else "ar"
}

private fun setLanguage(tag: String) {
    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
}

internal fun appVersion(context: Context): String = try {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
} catch (e: Exception) {
    ""
}

// ======================= شاشة الإعدادات =======================

/** dao يُمرَّر من App.kt، والنسخ الاحتياطي يستخدم Db.dao(context) مباشرة */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    dao: Any?,
    security: SecurityStore,
    onBack: () -> Unit,
    onOpenAbout: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val theme by AppSettings.theme.collectAsState()
    val lockEnabled by AppSettings.lockEnabled.collectAsState()
    val reminders by AppSettings.reminders.collectAsState()
    val driveAuto by AppSettings.driveAuto.collectAsState()
    val hideBalances by AppSettings.hideBalances.collectAsState()
    val customerSort by AppSettings.customerSort.collectAsState()
    val backgroundUri by AppSettings.backgroundUri.collectAsState()

    val backgroundLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                AppSettings.setBackgroundUri(uri.toString())
                Toast.makeText(context, context.getString(R.string.background_saved), Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(context, context.getString(R.string.background_failed), Toast.LENGTH_SHORT).show()
            }
        }
    }
    val biometric = SettingsBridge.biometric()
    val countryCode = SettingsBridge.countryCode()
    val defaultCurrency = SettingsBridge.defaultCurrency()
    val lastBackup = SettingsBridge.lastBackup()
    val lastSync = SettingsBridge.lastSync()

    var choice by rememberSaveable { mutableStateOf<SettingsChoice?>(null) }
    var secDialog by rememberSaveable { mutableStateOf<SettingsSecurity?>(null) }
    var confirm by rememberSaveable { mutableStateOf<SettingsConfirm?>(null) }
    var pendingDrive by rememberSaveable { mutableStateOf<SettingsDrive?>(null) }
    var bioUnavailable by rememberSaveable { mutableStateOf(false) }
    var editProfile by rememberSaveable { mutableStateOf(false) }
    val userName by AppSettings.userName.collectAsState()
    val userPhone by AppSettings.userPhone.collectAsState()
    var busy by rememberSaveable { mutableStateOf(false) }

    fun toast(@StringRes id: Int) = Toast.makeText(context, id, Toast.LENGTH_SHORT).show()
    val never = stringResource(R.string.never)
    fun timeOrNever(t: Long) = if (t > 0) formatDateTime(t) else never

    // ---------- النسخ إلى ملف ----------
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                val json = SettingsBridge.exportJson(context)
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use {
                        it.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("no stream")
                }
                SettingsBridge.setLastBackup(System.currentTimeMillis())
                toast(R.string.done)
            } catch (e: Exception) {
                toast(R.string.error)
            } finally {
                busy = false
            }
        }
    }

    // ---------- اختيار مجلد النسخ المحلي ----------
    val localFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                LocalBackup.setFolderUri(context, uri)
                scheduleLocalBackup(context)
                busy = true
                scope.launch {
                    try {
                        LocalBackup.create(context)
                        toast(R.string.local_backup_done)
                    } catch (e: Exception) {
                        toast(R.string.error)
                    } finally {
                        busy = false
                    }
                }
            } catch (e: Exception) {
                toast(R.string.local_backup_folder_error)
            }
        }
    }

    // ---------- الاسترجاع من ملف ----------
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            try {
                Backup.importFrom(context, Db.dao(context), uri)
                toast(R.string.done)
            } catch (e: Exception) {
                toast(R.string.error)
            } finally {
                busy = false
            }
        }
    }

    // ---------- Google Drive ----------
    fun runDrive(action: SettingsDrive, token: String) {
        when (action) {
            SettingsDrive.AUTO -> {
                SettingsBridge.setDriveAuto(true)
                setDriveAutoBackup(context, true)
                busy = false
                toast(R.string.done)
            }
            SettingsDrive.UPLOAD -> {
                scope.launch {
                    try {
                        DriveSync.upload(token, SettingsBridge.exportJson(context))
                        toast(R.string.done)
                    } catch (e: Exception) {
                        toast(R.string.error)
                    } finally {
                        busy = false
                    }
                }
            }
            SettingsDrive.RESTORE -> {
                scope.launch {
                    try {
                        val json = DriveSync.download(token)
                        if (json == null) {
                            toast(R.string.no_drive_backup)
                        } else {
                            SettingsBridge.importJson(context, json)
                            toast(R.string.done)
                        }
                    } catch (e: Exception) {
                        toast(R.string.error)
                    } finally {
                        busy = false
                    }
                }
            }
        }
    }

    // نافذة موافقة Google عند أول استخدام
    val authLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val action = pendingDrive
        pendingDrive = null
        val token = if (result.resultCode == Activity.RESULT_OK) {
            try {
                Identity.getAuthorizationClient(context)
                    .getAuthorizationResultFromIntent(result.data).accessToken
            } catch (e: Exception) {
                null
            }
        } else null

        if (action != null && token != null) {
            runDrive(action, token)
        } else {
            busy = false
            if (result.resultCode == Activity.RESULT_OK) toast(R.string.error)
        }
    }

    fun withDrive(action: SettingsDrive) {
        busy = true
        Identity.getAuthorizationClient(context)
            .authorize(DriveSync.request())
            .addOnSuccessListener { r ->
                val pi = r.pendingIntent
                if (r.hasResolution() && pi != null) {
                    pendingDrive = action
                    try {
                        authLauncher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                    } catch (e: Exception) {
                        pendingDrive = null
                        busy = false
                        toast(R.string.error)
                    }
                } else {
                    val token = r.accessToken
                    if (token != null) runDrive(action, token) else {
                        busy = false
                        toast(R.string.error)
                    }
                }
            }
            .addOnFailureListener { e ->
                busy = false
                val code = (e as? com.google.android.gms.common.api.ApiException)?.statusCode
                Toast.makeText(
                    context,
                    context.getString(R.string.google_sign_in_failed, code?.toString() ?: "-"),
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    // ---------- إذن الإشعارات ----------
    val notifPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    fun changeReminders(on: Boolean) {
        SettingsBridge.setReminders(on)
        if (on && Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // ---------- الواجهة ----------
    val themeLabels = listOf(
        stringResource(R.string.theme_system),
        stringResource(R.string.theme_light),
        stringResource(R.string.theme_dark)
    )
    val languageLabels = listOf("العربية", "English")
    val countryLabels = listOf(stringResource(R.string.yemen), stringResource(R.string.saudi))
    val language = currentLanguage()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
        ) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())

            // ---------- الحساب ----------
            SettingsSection(stringResource(R.string.account))
            SettingsRow(title = userName, subtitle = userPhone) { editProfile = true }
            HorizontalDivider()

            // ---------- المظهر واللغة ----------
            SettingsSection(stringResource(R.string.appearance))
            SettingsRow(
                title = stringResource(R.string.theme),
                subtitle = themeLabels[theme.coerceIn(0, 2)]
            ) { choice = SettingsChoice.THEME }
            SettingsRow(
                title = stringResource(R.string.language),
                subtitle = if (language == "en") languageLabels[1] else languageLabels[0]
            ) { choice = SettingsChoice.LANGUAGE }
            SettingsRow(
                title = stringResource(R.string.background_image),
                subtitle = stringResource(
                    if (backgroundUri.isBlank()) R.string.background_default else R.string.background_custom
                )
            ) { backgroundLauncher.launch(arrayOf("image/*")) }
            if (backgroundUri.isNotBlank()) {
                SettingsRow(title = stringResource(R.string.background_reset)) {
                    AppSettings.setBackgroundUri("")
                }
            }
            HorizontalDivider()

            // ---------- عام ----------
            SettingsSection(stringResource(R.string.general))
            SettingsRow(
                title = stringResource(R.string.default_currency),
                subtitle = stringResource(currencyLabel(defaultCurrency))
            ) { choice = SettingsChoice.CURRENCY }
            SettingsRow(
                title = stringResource(R.string.country_code),
                subtitle = COUNTRY_CODES.indexOf(countryCode)
                    .let { if (it >= 0) countryLabels[it] else "+$countryCode" }
            ) { choice = SettingsChoice.COUNTRY }
            SettingsRow(
                title = stringResource(R.string.sort_customers),
                subtitle = stringResource(
                    listOf(R.string.sort_name, R.string.sort_recent, R.string.sort_amount)[customerSort.coerceIn(0, 2)]
                )
            ) { choice = SettingsChoice.SORT }
            SettingsSwitchRow(
                title = stringResource(R.string.hide_balances),
                subtitle = stringResource(R.string.hide_balances_desc),
                checked = hideBalances
            ) { AppSettings.setHideBalances(it) }
            HorizontalDivider()

            // ---------- الأمان ----------
            SettingsSection(stringResource(R.string.security))
            SettingsSwitchRow(
                title = stringResource(R.string.app_lock),
                subtitle = stringResource(R.string.app_lock_desc),
                checked = lockEnabled
            ) { on ->
                when {
                    !on -> secDialog = SettingsSecurity.DISABLE
                    security.isSet -> {
                        Session.unlocked = true
                        SettingsBridge.setLockEnabled(true)
                    }
                    else -> secDialog = SettingsSecurity.SETUP
                }
            }
            if (lockEnabled) {
                SettingsSwitchRow(
                    title = stringResource(R.string.biometric),
                    subtitle = stringResource(R.string.biometric_desc),
                    checked = biometric
                ) { on ->
                    if (!on) {
                        SettingsBridge.setBiometric(false)
                    } else {
                        val activity = context.findActivity()
                        if (activity == null || !canUseBiometric(context)) {
                            bioUnavailable = true
                        } else {
                            showBiometric(
                                activity,
                                context.getString(R.string.biometric),
                                context.getString(R.string.unlock_subtitle)
                            ) { SettingsBridge.setBiometric(true) }
                        }
                    }
                }
                SettingsRow(title = stringResource(R.string.change_password)) {
                    secDialog = SettingsSecurity.PASSWORD
                }
                SettingsRow(title = stringResource(R.string.change_question)) {
                    secDialog = SettingsSecurity.QUESTION
                }
            }
            HorizontalDivider()

            // ---------- النسخ إلى ملف ----------
            SettingsSection(stringResource(R.string.backup))
            SettingsRow(
                title = stringResource(R.string.backup_export),
                subtitle = stringResource(R.string.last_backup, timeOrNever(lastBackup)),
                enabled = !busy
            ) {
                val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                exportLauncher.launch("Daftari-backup-$stamp.json")
            }
            SettingsRow(
                title = stringResource(R.string.backup_restore),
                enabled = !busy
            ) { confirm = SettingsConfirm.FILE_RESTORE }
            HorizontalDivider()

            // ---------- النسخ الاحتياطي المحلي على الجهاز ----------
            SettingsSection(stringResource(R.string.local_backup_title))
            SettingsRow(
                title = stringResource(R.string.local_backup_folder),
                subtitle = stringResource(
                    if (LocalBackup.hasFolder(context)) R.string.local_backup_folder_selected
                    else R.string.local_backup_folder_not_selected
                ),
                enabled = !busy
            ) { localFolderLauncher.launch(null) }
            SettingsRow(
                title = stringResource(R.string.local_backup_now),
                subtitle = stringResource(R.string.local_backup_path) + " • " +
                    stringResource(R.string.last_backup, timeOrNever(lastBackup)),
                enabled = !busy && LocalBackup.hasFolder(context)
            ) {
                busy = true
                scope.launch {
                    try {
                        LocalBackup.create(context)
                        toast(R.string.local_backup_done)
                    } catch (e: Exception) {
                        toast(R.string.error)
                    } finally {
                        busy = false
                    }
                }
            }
            SettingsRow(
                title = stringResource(R.string.local_backup_restore),
                enabled = !busy && LocalBackup.hasBackup(context)
            ) { confirm = SettingsConfirm.LOCAL_RESTORE }
            HorizontalDivider()

            // ---------- Google Drive ----------
            SettingsSection(stringResource(R.string.drive_sync))
            SettingsRow(
                title = stringResource(R.string.drive_upload),
                subtitle = stringResource(R.string.last_sync, timeOrNever(lastSync)),
                enabled = !busy
            ) { withDrive(SettingsDrive.UPLOAD) }
            SettingsRow(
                title = stringResource(R.string.drive_restore),
                enabled = !busy
            ) { confirm = SettingsConfirm.DRIVE_RESTORE }
            SettingsSwitchRow(
                title = stringResource(R.string.drive_auto),
                checked = driveAuto,
                enabled = !busy
            ) { on ->
                if (on) {
                    withDrive(SettingsDrive.AUTO)
                } else {
                    SettingsBridge.setDriveAuto(false)
                    setDriveAutoBackup(context, false)
                }
            }
            HorizontalDivider()

            // ---------- حول ----------
            SettingsRow(
                title = stringResource(R.string.about),
                subtitle = stringResource(R.string.version, appVersion(context)),
                onClick = onOpenAbout
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    // ---------- نوافذ الاختيار ----------
    when (choice) {
        SettingsChoice.THEME -> ChoiceDialog(
            title = stringResource(R.string.theme),
            options = themeLabels,
            selected = theme,
            onDismiss = { choice = null }
        ) { SettingsBridge.setTheme(it); choice = null }

        SettingsChoice.LANGUAGE -> ChoiceDialog(
            title = stringResource(R.string.language),
            options = languageLabels,
            selected = if (language == "en") 1 else 0,
            onDismiss = { choice = null }
        ) { choice = null; setLanguage(if (it == 1) "en" else "ar") }

        SettingsChoice.CURRENCY -> ChoiceDialog(
            title = stringResource(R.string.default_currency),
            options = CURRENCY_IDS.map { stringResource(currencyLabel(it)) + " (" + currencyCode(it) + ")" },
            selected = CURRENCY_IDS.indexOf(defaultCurrency),
            onDismiss = { choice = null }
        ) { SettingsBridge.setDefaultCurrency(CURRENCY_IDS[it]); choice = null }

        SettingsChoice.COUNTRY -> ChoiceDialog(
            title = stringResource(R.string.country_code),
            options = countryLabels,
            selected = COUNTRY_CODES.indexOf(countryCode),
            onDismiss = { choice = null }
        ) { SettingsBridge.setCountryCode(COUNTRY_CODES[it]); choice = null }

        SettingsChoice.SORT -> ChoiceDialog(
            title = stringResource(R.string.sort_customers),
            options = listOf(
                stringResource(R.string.sort_name),
                stringResource(R.string.sort_recent),
                stringResource(R.string.sort_amount)
            ),
            selected = customerSort,
            onDismiss = { choice = null }
        ) { AppSettings.setCustomerSort(it); choice = null }

        null -> {}
    }

    // ---------- نوافذ الأمان ----------
    secDialog?.let { kind ->
        SecurityDialog(
            kind = kind,
            security = security,
            onDismiss = { secDialog = null },
            onDone = { secDialog = null; toast(R.string.done) }
        )
    }

    // ---------- تأكيد الاسترجاع (من ملف 21) ----------
    when (confirm) {
        SettingsConfirm.FILE_RESTORE -> ConfirmDialog(
            title = stringResource(R.string.backup_restore),
            message = stringResource(R.string.restore_warning),
            destructive = true,
            onDismiss = { confirm = null },
            onConfirm = { importLauncher.launch(arrayOf("*/*")) }
        )

        SettingsConfirm.LOCAL_RESTORE -> ConfirmDialog(
            title = stringResource(R.string.local_backup_restore),
            message = stringResource(R.string.restore_warning),
            destructive = true,
            onDismiss = { confirm = null },
            onConfirm = {
                confirm = null
                busy = true
                scope.launch {
                    try {
                        LocalBackup.restore(context)
                        toast(R.string.done)
                    } catch (e: Exception) {
                        toast(R.string.error)
                    } finally {
                        busy = false
                    }
                }
            }
        )

        SettingsConfirm.DRIVE_RESTORE -> ConfirmDialog(
            title = stringResource(R.string.drive_restore),
            message = stringResource(R.string.restore_warning),
            destructive = true,
            onDismiss = { confirm = null },
            onConfirm = { withDrive(SettingsDrive.RESTORE) }
        )

        null -> {}
    }

    if (editProfile) ProfileDialog(onDismiss = { editProfile = false })

    if (bioUnavailable) {
        InfoDialog(
            title = stringResource(R.string.biometric),
            message = stringResource(R.string.biometric_unavailable),
            onDismiss = { bioUnavailable = false }
        )
    }
}

// ======================= عناصر القائمة =======================

@Composable
private fun SettingsSection(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
    )
}

@Composable
private fun SettingsRow(
    title: String,
    subtitle: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(
            title,
            style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) Color.Unspecified else Color.Gray
        )
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            }
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun ChoiceDialog(
    title: String,
    options: List<String>,
    selected: Int,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEachIndexed { i, label ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onPick(i) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = i == selected, onClick = { onPick(i) })
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

// ======================= كلمة السر والسؤال السري =======================

@Composable
private fun PasswordField(
    value: String,
    onChange: (String) -> Unit,
    @StringRes label: Int,
    allowLetters: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = {
            onChange(if (allowLetters) it else it.filter(Char::isDigit))
        },
        label = { Text(stringResource(label)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = if (allowLetters) KeyboardType.Password else KeyboardType.NumberPassword
        ),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun SecurityDialog(
    kind: SettingsSecurity,
    security: SecurityStore,
    onDismiss: () -> Unit,
    onDone: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val askCurrent = kind != SettingsSecurity.SETUP
    val askNew = kind == SettingsSecurity.SETUP || kind == SettingsSecurity.PASSWORD
    val askQuestion = kind == SettingsSecurity.SETUP || kind == SettingsSecurity.QUESTION

    var current by rememberSaveable { mutableStateOf("") }
    var newPass by rememberSaveable { mutableStateOf("") }
    var confirmPass by rememberSaveable { mutableStateOf("") }
    var question by rememberSaveable {
        mutableStateOf(
            if (kind == SettingsSecurity.QUESTION) SettingsBridge.currentQuestion(security) else ""
        )
    }
    var answer by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<Int?>(null) }

    val filled = (!askCurrent || current.isNotEmpty()) &&
        (!askNew || (newPass.isNotEmpty() && confirmPass.isNotEmpty())) &&
        (!askQuestion || (question.isNotBlank() && answer.isNotBlank()))

    val title = when (kind) {
        SettingsSecurity.SETUP, SettingsSecurity.DISABLE -> R.string.app_lock
        SettingsSecurity.PASSWORD -> R.string.change_password
        SettingsSecurity.QUESTION -> R.string.change_question
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (askCurrent) {
                    PasswordField(current, { current = it; error = null }, R.string.current_password, allowLetters = true)
                }
                if (askNew) {
                    PasswordField(
                        newPass, { newPass = it; error = null },
                        if (kind == SettingsSecurity.SETUP) R.string.password else R.string.new_password
                    )
                    PasswordField(confirmPass, { confirmPass = it; error = null }, R.string.confirm_password)
                }
                if (askQuestion) {
                    QuestionPicker(question) { question = it }
                    OutlinedTextField(
                        value = answer,
                        onValueChange = { answer = it },
                        label = { Text(stringResource(R.string.secret_answer)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                error?.let {
                    Text(
                        stringResource(it),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            TextButton(enabled = filled, onClick = {
                scope.launch {
                    error = when {
                        askCurrent && !SettingsBridge.checkPassword(security, current) -> R.string.wrong_password
                        askNew && (newPass.length < 4 || !newPass.all { it.isDigit() }) -> R.string.password_too_short
                        askNew && newPass != confirmPass -> R.string.passwords_mismatch
                        else -> null
                    }
                    if (error == null) {
                        val success = when (kind) {
                            SettingsSecurity.SETUP -> {
                                SettingsBridge.setup(security, newPass, question.trim(), answer.trim())
                                Session.unlocked = true
                                SettingsBridge.setLockEnabled(true)
                                true
                            }
                            SettingsSecurity.DISABLE -> {
                                SettingsBridge.setLockEnabled(false)
                                true
                            }
                            SettingsSecurity.PASSWORD ->
                                SettingsBridge.changePassword(security, current, newPass)
                            SettingsSecurity.QUESTION ->
                                SettingsBridge.changeQuestion(security, current, question.trim(), answer.trim())
                        }
                        if (success) onDone() else error = R.string.wrong_password
                    }
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

// ======================= حول التطبيق =======================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val year = Calendar.getInstance().get(Calendar.YEAR)
    val appName = stringResource(R.string.app_name)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.about)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Spacer(Modifier.height(16.dp))
            Text(
                appName,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                stringResource(R.string.version, appVersion(context)),
                style = MaterialTheme.typography.bodyMedium,
                color = Color.Gray
            )
            Text(
                stringResource(R.string.about_desc),
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.Center
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            Text(
                stringResource(R.string.designed_by),
                style = MaterialTheme.typography.titleSmall,
                color = Color.Gray
            )
            Text(
                stringResource(R.string.designer_name),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.contact_designer),
                style = MaterialTheme.typography.titleSmall,
                color = Color.Gray
            )
            Button(
                onClick = {
                    val telegram = android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse(AppInfo.TELEGRAM)
                    )
                    context.startActivity(telegram)
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Telegram") }

            Spacer(Modifier.height(16.dp))
            Text("© $year $appName", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        }
    }
}
