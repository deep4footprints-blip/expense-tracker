package com.deep.expense.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.deep.expense.sms.Sync
import com.deep.expense.ui.Label
import com.deep.expense.ui.Muted
import com.deep.expense.ui.Palette
import com.deep.expense.ui.Panel
import kotlinx.coroutines.launch

/** A1: permission onboarding, including the "Allow restricted settings" path for sideloaded installs on Android 13+. */
@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var granted by remember { mutableStateOf(Sync.hasSmsPermission(ctx)) }
    var denials by remember { mutableIntStateOf(0) }
    val progress by Sync.progress.collectAsStateWithLifecycle()
    var scanned by remember { mutableStateOf(false) }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val smsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        granted = res[Manifest.permission.READ_SMS] == true
        if (!granted) denials++
    }
    LaunchedEffect(Unit) { granted = Sync.hasSmsPermission(ctx) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
        Spacer(Modifier.height(32.dp))
        Text("Expense Tracker", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(8.dp))
        Muted("Reads your bank SMS on this phone and builds a private ledger. This app has no internet permission, so nothing can leave the device.")
        Label("Step 1 · SMS access")
        if (!granted) {
            Button(onClick = { smsLauncher.launch(arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)) }, modifier = Modifier.fillMaxWidth()) { Text("Allow SMS access") }
            if (denials > 0) {
                Spacer(Modifier.height(12.dp))
                Panel {
                    Text("Permission blocked?", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Muted("Android blocks SMS access for apps installed outside the Play Store until you allow it:")
                    Muted("1. Tap Open app info below")
                    Muted("2. Tap ⋮ (top right) → Allow restricted settings, confirm with your screen lock")
                    Muted("3. Come back here and tap Allow SMS access again")
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = {
                        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }, modifier = Modifier.fillMaxWidth()) { Text("Open app info") }
                    OutlinedButton(onClick = { granted = Sync.hasSmsPermission(ctx) }, modifier = Modifier.fillMaxWidth()) { Text("I've allowed it — check again") }
                }
            }
        } else Text("SMS access granted", color = Palette.down)

        Label("Step 2 · Notifications (optional)")
        Muted("For the instant ‘₹450 · Swiggy’ alert after each spend, budget alerts and the weekly digest.")
        OutlinedButton(onClick = { if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }, modifier = Modifier.fillMaxWidth()) { Text("Allow notifications") }

        Label("Step 3 · Read your history")
        if (progress.running) {
            Muted("${progress.phase}… ${progress.read}${if (progress.total > 0) " of ${progress.total}" else ""}")
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(progress = { if (progress.total > 0) progress.read.toFloat() / progress.total else 0f }, modifier = Modifier.fillMaxWidth())
        } else if (scanned) {
            Text("Done — ${progress.read} messages read", color = Palette.down)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Open my ledger") }
        } else {
            Button(enabled = granted, onClick = { scope.launch { Sync.sweep(ctx, notifyNew = false); scanned = true } }, modifier = Modifier.fillMaxWidth()) { Text("Scan my inbox") }
            Spacer(Modifier.height(8.dp))
            Muted("Reads every SMS on the phone once. OTPs are never stored. Takes about a minute for 50,000 messages.")
        }
    }
}
