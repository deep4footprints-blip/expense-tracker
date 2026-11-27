package com.deep.expense.share

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.deep.expense.Store
import com.deep.expense.core.model.Source
import com.deep.expense.core.parser.SmsParser
import com.deep.expense.data.IncomingMsg
import com.deep.expense.ui.AppTheme
import com.deep.expense.ui.Label
import com.deep.expense.ui.Muted
import com.deep.expense.ui.Palette
import com.deep.expense.util.Fmt
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** A12: share an SMS, a notification's text or a screenshot (on-device OCR) into the app. */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        val image: Uri? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
        setContent { AppTheme { ShareScreen(text, image) { finish() } } }
    }

    private suspend fun ocr(uri: Uri): String = suspendCancellableCoroutine { cont ->
        val img = runCatching { InputImage.fromFilePath(this, uri) }.getOrElse { cont.resume(""); return@suspendCancellableCoroutine }
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(img)
            .addOnSuccessListener { cont.resume(it.text) }.addOnFailureListener { cont.resume("") }
    }

    @Composable
    private fun ShareScreen(initialText: String?, image: Uri?, done: () -> Unit) {
        val scope = rememberCoroutineScope()
        var text by remember { mutableStateOf(initialText.orEmpty()) }
        var sender by remember { mutableStateOf("") }
        var status by remember { mutableStateOf(if (image != null) "Reading text from the image…" else null) }
        LaunchedEffect(image) { if (image != null) { text = ocr(image).replace('\n', ' '); status = if (text.isBlank()) "No text found in the image" else null } }
        val parsed = remember(text, sender) { SmsParser.parse(sender.ifBlank { "SHARED" }, text, System.currentTimeMillis()) }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)) {
            Text("Add from shared text", style = MaterialTheme.typography.titleLarge)
            status?.let { Muted(it) }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Message text") }, minLines = 4)
            OutlinedTextField(sender, { sender = it }, Modifier.fillMaxWidth(), label = { Text("Sender (optional, e.g. HDFCBK)") }, singleLine = true)
            Label("Read as")
            Text(parsed.type.name.lowercase().replace('_', ' ') + (parsed.amount?.let { " · " + Fmt.money(it, decimals = true, force = true) } ?: ""), style = MaterialTheme.typography.titleMedium)
            Muted(listOfNotNull(parsed.institution, parsed.accountHint?.let { "••$it" }, parsed.counterpartyRaw, "confidence ${(parsed.confidence * 100).toInt()}%").joinToString(" · "))
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = text.isNotBlank(), onClick = {
                    scope.launch {
                        val r = Store.repo.ingest(listOf(IncomingMsg(sender.ifBlank { "SHARED" }, text, System.currentTimeMillis(), -1, Source.SHARE)))
                        status = if (r.inserted > 0) "Saved" else "Already saved"
                        done()
                    }
                }) { Text("Save") }
                OutlinedButton(onClick = done) { Text("Cancel") }
            }
            if (parsed.amount == null) { Spacer(Modifier.height(8.dp)); Text("No amount found — it will go to the review inbox.", color = Palette.gold) }
        }
    }
}
