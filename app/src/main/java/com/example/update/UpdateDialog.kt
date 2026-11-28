package com.example.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Shows a notice when a newer build is published, then downloads and opens the installer. */
@Composable
fun UpdateNotice() {
    var update by remember { mutableStateOf<AvailableUpdate?>(null) }
    var dismissed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { update = AppUpdater.check() }
    val available = update ?: return
    if (!dismissed) UpdateDialog(available) { dismissed = true }
}

/** Settings row: shows the installed version and checks for a newer one on demand. */
@Composable
fun CheckForUpdatesRow(modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<AvailableUpdate?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(
            enabled = !checking,
            onClick = {
                checking = true
                message = null
                scope.launch {
                    val result = AppUpdater.check()
                    checking = false
                    if (result != null) found = result
                    else message = "عندك آخر نسخة ✓ (أو ما فيه إنترنت)"
                }
            },
            modifier = Modifier.fillMaxWidth().testTag("check_updates_button")
        ) { Text(if (checking) "جارٍ البحث عن تحديث…" else "🔄 التحقق من التحديثات") }
        Text("النسخة الحالية ${com.example.BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
    found?.let { UpdateDialog(it) { found = null } }
}

@Composable
fun UpdateDialog(available: AvailableUpdate, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var failed by remember { mutableStateOf(false) }
    val downloading = progress != null
    AlertDialog(
        onDismissRequest = { if (!downloading) onDismiss() },
        title = { Text("تحديث جديد متوفر 🎉") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("نسخة ${available.versionName} جاهزة للتحميل.")
                if (available.notes.isNotBlank()) Text(available.notes)
                progress?.let {
                    LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth())
                    Text("جارٍ التحميل… ${(it * 100).toInt()}٪")
                }
                if (failed) Text("تعذّر التحميل. تأكد من الإنترنت وحاول مرة ثانية.")
            }
        },
        confirmButton = {
            Button(
                enabled = !downloading,
                onClick = {
                    failed = false
                    progress = 0f
                    scope.launch {
                        val apk = AppUpdater.download(context) { value -> progress = value }
                        progress = null
                        if (apk == null) failed = true else AppUpdater.install(context, apk)
                    }
                }
            ) { Text(if (failed) "إعادة المحاولة" else "تحديث الآن") }
        },
        dismissButton = {
            if (!downloading) TextButton(onClick = onDismiss) { Text("لاحقًا") }
        }
    )
}
