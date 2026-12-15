package com.daftari.app

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource

/** يعرض سجل التحديثات مرة واحدة عند الترقية إلى إصدار أحدث، وبعد فتح القفل إن كان مفعلاً. */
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

    LaunchedEffect(userName, lockEnabled, Session.unlocked) {
        if (userName.isBlank()) {
            prefs.edit().putInt("last_seen_version_code", currentVersion).apply()
            return@LaunchedEffect
        }
        if (lockEnabled && !Session.unlocked) return@LaunchedEffect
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
