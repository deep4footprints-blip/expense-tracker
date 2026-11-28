package com.deep.expense.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.deep.expense.Store
import com.deep.expense.core.insights.Time
import com.deep.expense.data.TxnEntity
import com.deep.expense.loc.Locator
import com.deep.expense.ui.*
import com.deep.expense.ui.Label
import com.deep.expense.util.Fmt
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sqrt

private data class Pin(val t: TxnEntity, val lat: Double, val lon: Double)
private data class Place(val label: String, val lat: Double, val lon: Double, val pins: List<Pin>) { val total get() = pins.sumOf { it.t.amount } }

/**
 * Axio-style spend map. Offline: the app has no internet access, so there are no street tiles —
 * spends are drawn to scale on a grid, grouped into places (~250 m) named after the merchant you used most there.
 */
@Composable
fun MapScreen(nav: NavController, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val txns = rememberTxns()
    val accounts = rememberAccounts()
    hideAmounts()
    val locs by remember { Store.repo.dao.locationsFlow() }.collectAsStateWithLifecycle(emptyList())
    var enabled by remember { mutableStateOf(Store.prefs.locationTagging && Locator.hasPermission(ctx)) }
    var period by remember { mutableStateOf("This month") }
    var selected by remember { mutableStateOf<Place?>(null) }
    val bgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val ok = res.values.any { it }
        Store.prefs.locationTagging = ok; enabled = ok
        if (ok && android.os.Build.VERSION.SDK_INT >= 29 && !Locator.hasBackground(ctx)) {
            if (android.os.Build.VERSION.SDK_INT >= 30) ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
            else bgLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
    }
    val from = when (period) { "This month" -> Time.month(YearMonth.now(Time.IST)).from; "Last 3 months" -> Time.month(YearMonth.now(Time.IST).minusMonths(2)).from; else -> 0L }
    val pins = remember(txns, locs, period) {
        val byKey = locs.associateBy { it.txnKey }
        txns.filter { it.live && it.countsAsSpend && it.at >= from }.mapNotNull { t -> byKey[t.key]?.let { Pin(t, it.lat, it.lon) } }
    }
    val places = remember(pins) {
        pins.groupBy { (Math.round(it.lat / 0.0025) to Math.round(it.lon / 0.0025)) }.values.map { ps ->
            val name = ps.groupBy { txnTitle(it.t) }.maxBy { it.value.size }.key
            Place(if (ps.map { txnTitle(it.t) }.distinct().size > 1) "$name and nearby" else name, ps.map { it.lat }.average(), ps.map { it.lon }.average(), ps)
        }.sortedByDescending { it.total }
    }

    Screen("Spend map", onBack) {
        if (!enabled) item {
            AxCard {
                Text("Turn on location tagging", style = MaterialTheme.typography.titleMedium)
                Muted("To place your spends on the map, the app notes where your phone is when a bank SMS arrives. It stays on this phone. " +
                    "Choose “Allow all the time” so payments are tagged while the app is closed. Past transactions can't be placed.")
                Spacer(Modifier.height(8.dp))
                Button(onClick = { launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }) { Text("Allow location") }
            }
        }
        if (enabled && !Locator.hasBackground(ctx)) item {
            AxCard(onClick = { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))) }) {
                Text("Location is only allowed while the app is open", color = Palette.gold)
                Muted("Set it to “Allow all the time” in app settings so new payments get tagged. Tap to open settings.")
            }
        }
        item { Chips(listOf("This month", "Last 3 months", "All"), period) { period = it; selected = null } }
        if (pins.isEmpty()) item { EmptyNote("No location data at the moment", "Come back after a few transactions") }
        else item {
            SpendCanvas(places, selected) { selected = it }
            Muted("Pinch to zoom, drag to move, tap a dot to see details. Dot size = amount spent.", Modifier.padding(top = 4.dp))
        }
        selected?.let { p ->
            item {
                AxCard {
                    CardHeader(p.label, "Close") { selected = null }
                    Muted("${p.pins.size} spends · ${Fmt.money(p.total)}")
                    p.pins.sortedByDescending { it.t.at }.take(20).forEach { pin -> AxTxnRow(pin.t, accounts, showDate = true) { nav.navigate("txn/${pin.t.id}") } }
                }
            }
        }
        if (places.isNotEmpty()) {
            item { Label("Places") }
            items(places.take(50), key = { "${it.lat},${it.lon}" }) { p ->
                Row(Modifier.fillMaxWidth().clickable { selected = p }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CatIcon(p.pins.groupBy { it.t.category }.maxBy { it.value.size }.key, 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) { Text(p.label, maxLines = 1); Muted("x${p.pins.size} · last ${Fmt.shortDate(p.pins.maxOf { it.t.at })}") }
                    Text(Fmt.money(p.total))
                }
            }
        }
    }
}

@Composable
private fun SpendCanvas(places: List<Place>, selected: Place?, onSelect: (Place?) -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val latC = places.map { it.lat }.average(); val lonC = places.map { it.lon }.average()
    val k = cos(Math.toRadians(latC))
    // metres from centre
    fun xy(p: Place) = Offset(((p.lon - lonC) * k * 111_320).toFloat(), (-(p.lat - latC) * 110_540).toFloat())
    val span = places.maxOf { maxOf(kotlin.math.abs(xy(it).x), kotlin.math.abs(xy(it).y)) }.coerceAtLeast(500f)
    val maxTotal = places.maxOf { it.total }.coerceAtLeast(1).toFloat()
    var size by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    fun screen(p: Place): Offset {
        val half = minOf(size.width, size.height) / 2f * 0.85f
        val o = xy(p) * (half / span) * scale
        return Offset(size.width / 2f, size.height / 2f) + o + pan
    }
    Box(Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(18.dp)).background(Palette.surface)) {
        Canvas(Modifier.fillMaxSize()
            .pointerInput(Unit) { detectTransformGestures { _, p, z, _ -> scale = (scale * z).coerceIn(0.5f, 40f); pan += p } }
            .pointerInput(places) {
                detectTapGestures { tap ->
                    onSelect(places.minByOrNull { (screen(it) - tap).getDistance() }?.takeIf { (screen(it) - tap).getDistance() < 60f })
                }
            }) {
            size = androidx.compose.ui.unit.IntSize(this.size.width.toInt(), this.size.height.toInt())
            // grid every ~500 m at the current zoom
            val half = minOf(this.size.width, this.size.height) / 2f * 0.85f
            val pxPerM = half / span * scale
            var step = 100f; while (step * pxPerM < 60f) step *= 2
            val gx = step * pxPerM
            val cx = this.size.width / 2f + pan.x; val cy = this.size.height / 2f + pan.y
            var x = cx % gx; while (x < this.size.width) { drawLine(Palette.line, Offset(x, 0f), Offset(x, this.size.height)); x += gx }
            var y = cy % gx; while (y < this.size.height) { drawLine(Palette.line, Offset(0f, y), Offset(this.size.width, y)); y += gx }
            for (p in places) {
                val c = screen(p)
                val r = 6f + 22f * sqrt(p.total / maxTotal)
                val col = CatStyle.color(p.pins.groupBy { it.t.category }.maxBy { it.value.size }.key)
                drawCircle(col.copy(alpha = 0.35f), r, c)
                drawCircle(col, r, c, style = Stroke(2f))
                if (p == selected) drawCircle(Palette.text, r + 5f, c, style = Stroke(3f))
            }
            // scale bar
            drawLine(Palette.muted, Offset(16f, this.size.height - 20f), Offset(16f + gx, this.size.height - 20f), strokeWidth = 3f)
        }
        Text(if (gxLabel(span, scale) >= 1000) "${gxLabel(span, scale) / 1000} km" else "${gxLabel(span, scale)} m", color = Palette.muted, fontSize = 10.sp,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 24.dp))
    }
}

/** Grid step in metres, mirroring the canvas loop (approximate, for the label). */
private fun gxLabel(span: Float, scale: Float): Int {
    val pxPerM = 400f / span * scale
    var step = 100f; while (step * pxPerM < 60f) step *= 2
    return step.toInt()
}
