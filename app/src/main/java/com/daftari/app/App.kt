package com.daftari.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.room.InvalidationTracker

// ======================= حالة القفل =======================

object Session {
    /** هل فُتح القفل في هذه الجلسة */
    var unlocked by mutableStateOf(false)

    /** وقت دخول التطبيق إلى الخلفية */
    var stoppedAt = 0L

    /** مهلة قبل إعادة القفل، حتى لا يُقفل عند فتح واتساب أو جهات الاتصال أو Drive */
    const val GRACE_MS = 30_000L
}

// ======================= التطبيق =======================

class DaftariApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppSettings.init(this)

        // تفعيل المزامنة التلقائية مرة واحدة بعد هذا التحديث بناءً على طلب صاحب التطبيق.
        val migrationPrefs = getSharedPreferences("daftari_migrations", MODE_PRIVATE)
        if (!migrationPrefs.getBoolean("change_sync_enabled_v1", false)) {
            AppSettings.setDriveAuto(true)
            migrationPrefs.edit().putBoolean("change_sync_enabled_v1", true).apply()
        }

        // حفظ البيانات محلياً يتم مباشرة عبر Room، وهذا المراقب يرسل نسخة Drive بعد كل تغيير.
        val database = Db.get(this)
        database.invalidationTracker.addObserver(
            object : InvalidationTracker.Observer("customers", "transactions", "currencies") {
                override fun onInvalidated(tables: Set<String>) {
                    scheduleDriveSyncOnChange(this@DaftariApp)
                }
            }
        )

        // أي تغيير في العمليات يعيد جدولة تنبيهات السداد.
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            Db.dao(this@DaftariApp).dueAlarms().collect { DueAlarms.sync(this@DaftariApp, it) }
        }

        if (AppSettings.driveAuto.value) {
            setDriveAutoBackup(this, true)
            if (AppSettings.userName.value.isNotBlank()) scheduleDriveSyncOnChange(this)
        }

        ProcessLifecycleOwner.get().lifecycle.addObserver(LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP ->
                    Session.stoppedAt = SystemClock.elapsedRealtime()

                Lifecycle.Event.ON_START ->
                    if (Session.stoppedAt > 0 &&
                        SystemClock.elapsedRealtime() - Session.stoppedAt > Session.GRACE_MS
                    ) {
                        Session.unlocked = false
                    }

                else -> {}
            }
        })
    }
}

// ======================= النشاط الرئيسي =======================

class MainActivity : AppCompatActivity() {

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppSettings.init(this)
        askNotificationPermission()

        setContent {
            val dark = isDarkMode()

            // لون أيقونات شريط الحالة حسب الوضع الليلي أو النهاري
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    ) { dark },
                    navigationBarStyle = SystemBarStyle.auto(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT
                    ) { dark }
                )
                onDispose {}
            }

            DaftariTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    Box(Modifier.fillMaxSize()) {
                        AppNavigation()
                        UpdateNotice()
                    }
                }
            }
        }
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            AppSettings.reminders.value &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

// ======================= الألوان والوضع الليلي/النهاري =======================

private val LightColors = lightColorScheme(
    primary = Color(0xFF0B6B53),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3F1E6),
    onPrimaryContainer = Color(0xFF002118),
    secondary = Color(0xFF4C6359),
    secondaryContainer = Color(0xFFCEE9DB),
    background = Color(0xFFF6F9F7),
    onBackground = Color(0xFF171D1A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF171D1A),
    surfaceVariant = Color(0xFFDBE5DE),
    onSurfaceVariant = Color(0xFF3F4945),
    onSecondary = Color.White,
    onSecondaryContainer = Color(0xFF092017),
    tertiary = Color(0xFF3E6374),
    outline = Color(0xFF6F7974),
    outlineVariant = Color(0xFFBFC9C3),
    surfaceTint = Color(0xFF0B6B53),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2F6F3),
    surfaceContainer = Color(0xFFECF2EE),
    surfaceContainerHigh = Color(0xFFE6EDE9),
    surfaceContainerHighest = Color(0xFFE0E8E3),
    error = Color(0xFFC62828)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF6FDBB8),
    onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF0B4F3E),
    onPrimaryContainer = Color(0xFFD3F1E6),
    secondary = Color(0xFFB3CCBF),
    secondaryContainer = Color(0xFF354B42),
    background = Color(0xFF0F1412),
    onBackground = Color(0xFFDEE4E0),
    surface = Color(0xFF171D1A),
    onSurface = Color(0xFFDEE4E0),
    surfaceVariant = Color(0xFF3F4945),
    onSurfaceVariant = Color(0xFFBFC9C3),
    onSecondary = Color(0xFF1E352B),
    onSecondaryContainer = Color(0xFFCEE9DB),
    tertiary = Color(0xFFA6CCE0),
    outline = Color(0xFF89938D),
    outlineVariant = Color(0xFF3F4945),
    surfaceTint = Color(0xFF6FDBB8),
    surfaceContainerLowest = Color(0xFF0A0F0D),
    surfaceContainerLow = Color(0xFF171D1A),
    surfaceContainer = Color(0xFF1B211E),
    surfaceContainerHigh = Color(0xFF252B28),
    surfaceContainerHighest = Color(0xFF303633),
    error = Color(0xFFEF9A9A)
)

/** 0 حسب النظام، 1 نهاري، 2 ليلي */
@Composable
fun isDarkMode(): Boolean {
    val mode by AppSettings.theme.collectAsState()
    return when (mode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
}

@Composable
fun DaftariTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isDarkMode()) DarkColors else LightColors,
        content = content
    )
}

/** أخضر = له */
@Composable
fun creditColor(): Color = if (isDarkMode()) Color(0xFF81C784) else Color(0xFF2E7D32)

/** أحمر = عليه */
@Composable
fun debitColor(): Color = if (isDarkMode()) Color(0xFFE57373) else Color(0xFFC62828)

@Composable
fun balanceColor(balance: Long): Color = if (balance >= 0) creditColor() else debitColor()

// ======================= التنقل =======================

sealed interface Screen {
    data object Home : Screen
    data object Customers : Screen
    data object Reports : Screen
    data object Settings : Screen
    data object About : Screen
    data class Ledger(val customerId: Long) : Screen
}

/** محفوظ خارج الشاشة حتى لا يعود للرئيسية عند تغيير اللغة أو تدوير الهاتف */
object Nav {
    var screen by mutableStateOf<Screen>(Screen.Home)
}

@Composable
fun AppNavigation() {
    val context = LocalContext.current
    val dao = remember { Db.dao(context) }
    val security = remember { SecurityStore(context) }
    val lockEnabled by AppSettings.lockEnabled.collectAsState()

    if (lockEnabled && security.isSet && !Session.unlocked) {
        LockScreen(security = security, onUnlocked = { Session.unlocked = true })
        return
    }

    // الاشتراك عند أول تشغيل (بعد فتح القفل إن كان مفعلاً)
    val userName by AppSettings.userName.collectAsState()
    if (userName.isBlank()) {
        RegisterScreen(security = security)
        return
    }

    val screen = Nav.screen

    BackHandler(enabled = screen != Screen.Home) {
        Nav.screen = if (screen == Screen.About) Screen.Settings else Screen.Home
    }

    when (screen) {
        Screen.Home -> HomeScreen(
            dao = dao,
            onOpenCustomer = { Nav.screen = Screen.Ledger(it) },
            onOpenSettings = { Nav.screen = Screen.Settings }
        )

        Screen.Customers -> CustomersScreen(
            dao = dao,
            onOpenCustomer = { Nav.screen = Screen.Ledger(it) }
        )

        Screen.Reports -> ReportsScreen(dao = dao)

        Screen.Settings -> SettingsScreen(
            dao = dao,
            security = security,
            onBack = { Nav.screen = Screen.Home },
            onOpenAbout = { Nav.screen = Screen.About }
        )

        Screen.About -> AboutScreen(onBack = { Nav.screen = Screen.Settings })

        is Screen.Ledger -> LedgerScreen(
            dao = dao,
            customerId = screen.customerId,
            onBack = { Nav.screen = Screen.Home }
        )
    }
}

// ======================= سجل التحديثات =======================
@Composable
fun UpdateNotice() {
    val context = LocalContext.current
    val userName by AppSettings.userName.collectAsState()
    val lockEnabled by AppSettings.lockEnabled.collectAsState()
    val currentVersion = BuildConfig.VERSION_CODE
    val prefs = remember(context) {
        context.getSharedPreferences("daftari_update_notice", android.content.Context.MODE_PRIVATE)
    }
    var showNotice by remember { mutableStateOf(false) }

    androidx.compose.runtime.LaunchedEffect(userName, lockEnabled, Session.unlocked) {
        if (userName.isBlank()) {\n            prefs.edit().putInt("last_seen_version_code", currentVersion).apply()\n            return@LaunchedEffect\n        }\n        if (lockEnabled && !Session.unlocked) return@LaunchedEffect
        val lastSeen = prefs.getInt("last_seen_version_code", -1)
        if (lastSeen == -1) {
            // أول تشغيل لحساب موجود من إصدار قديم: اعرض سجل 1.4.0 مرة واحدة.
            showNotice = currentVersion >= 8
            if (!showNotice) prefs.edit().putInt("last_seen_version_code", currentVersion).apply()
        } else {
            showNotice = currentVersion > lastSeen
        }
    }

    if (showNotice) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text(stringResource(R.string.update_title, "1.4.0")) },
            text = { Text(stringResource(R.string.update_140_notes)) },
            confirmButton = {
                TextButton(onClick = {
                    prefs.edit().putInt("last_seen_version_code", currentVersion).apply()
                    showNotice = false
                }) { Text(stringResource(R.string.update_acknowledge)) }
            }
        )
    }
}
