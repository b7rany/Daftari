package com.daftari.app

import android.content.Intent
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private data class DeoniRelease(val version: String, val apkUrl: String)

private fun compareVersions(left: String, right: String): Int {
    val a = left.trim().removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
    val b = right.trim().removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(a.size, b.size)) {
        val diff = (a.getOrElse(i) { 0 }).compareTo(b.getOrElse(i) { 0 })
        if (diff != 0) return diff
    }
    return 0
}

private suspend fun fetchLatestDeoniRelease(): DeoniRelease? = withContext(Dispatchers.IO) {
    var connection: HttpURLConnection? = null
    try {
        connection = (URL("https://api.github.com/repos/b7rany/Deoni/releases/latest")
            .openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Deoni-Android")
        }
        if (connection.responseCode !in 200..299) return@withContext null
        val json = connection.inputStream.bufferedReader().use { it.readText() }
        val release = JSONObject(json)
        val version = release.optString("tag_name").removePrefix("v")
        val assets = release.optJSONArray("assets") ?: return@withContext null
        var apkUrl: String? = null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            if (asset.optString("name").endsWith(".apk", ignoreCase = true)) {
                apkUrl = asset.optString("browser_download_url").takeIf { it.startsWith("https://") }
                if (asset.optString("name") == "Deoni.apk") break
            }
        }
        if (version.isBlank() || apkUrl.isNullOrBlank()) null
        else DeoniRelease(version, apkUrl)
    } catch (_: Exception) {
        null
    } finally {
        connection?.disconnect()
    }
}

/** Checks on app launch and every time the user returns to the foreground. */
@Composable
fun UpdateNotice() {
    val context = LocalContext.current
    val userName by AppSettings.userName.collectAsState()
    val lockEnabled by AppSettings.lockEnabled.collectAsState()
    var availableRelease by remember { mutableStateOf<DeoniRelease?>(null) }
    var foregroundCheck by remember { mutableStateOf(0) }

    // ProcessLifecycleOwner emits ON_START whenever the app returns to the foreground.
    DisposableEffect(Unit) {
        var isInitialStart = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                if (isInitialStart) {
                    isInitialStart = false
                } else {
                    foregroundCheck++
                }
            }
        }
        val lifecycle = ProcessLifecycleOwner.get().lifecycle
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(userName, lockEnabled, Session.unlocked, foregroundCheck) {
        availableRelease = null
        if (userName.isBlank() || (lockEnabled && !Session.unlocked)) return@LaunchedEffect
        val latest = fetchLatestDeoniRelease()
        if (latest != null && compareVersions(latest.version, BuildConfig.VERSION_NAME) > 0) {
            availableRelease = latest
        }
    }

    val release = availableRelease
    if (release != null) {
        AlertDialog(
            onDismissRequest = { availableRelease = null },
            title = { Text(stringResource(R.string.update_available_title)) },
            text = { Text(stringResource(R.string.update_available_message, release.version)) },
            confirmButton = {
                TextButton(onClick = {
                    availableRelease = null
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(release.apkUrl))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }) { Text(stringResource(R.string.update_download)) }
            },
            dismissButton = {
                TextButton(onClick = { availableRelease = null }) {
                    Text(stringResource(R.string.update_later))
                }
            }
        )
    }
}
