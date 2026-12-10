package com.daftari.app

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner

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
        // لا تُجدول إشعارات استحقاق تلقائية في الخلفية حسب إعدادات التطبيق.
        if (AppSettings.driveAuto.value) setDriveAutoBackup(this, true)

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
                    AppNavigation()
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
