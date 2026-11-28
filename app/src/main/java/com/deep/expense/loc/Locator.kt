package com.deep.expense.loc

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import com.deep.expense.Store
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Tags new transactions with where the phone is when the bank SMS arrives (Axio's spend map).
 * Uses Android's own location providers only; nothing leaves the phone. Past transactions can't be placed.
 */
object Locator {
    fun hasPermission(c: Context) = ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasBackground(c: Context) = Build.VERSION.SDK_INT < 29 ||
        ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun current(c: Context): Location? {
        if (!hasPermission(c)) return null
        val lm = c.getSystemService(LocationManager::class.java) ?: return null
        val providers = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER).filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        val fresh = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .filter { System.currentTimeMillis() - it.time < 10 * 60_000L }.minByOrNull { it.accuracy }
        if (fresh != null) return fresh
        if (Build.VERSION.SDK_INT < 30) return providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        val p = providers.firstOrNull() ?: return null
        return withTimeoutOrNull(15_000) {
            suspendCancellableCoroutine { cont ->
                val cancel = CancellationSignal()
                cont.invokeOnCancellation { cancel.cancel() }
                runCatching { lm.getCurrentLocation(p, cancel, c.mainExecutor) { loc -> if (cont.isActive) cont.resume(loc) } }
                    .onFailure { if (cont.isActive) cont.resume(null) }
            }
        }
    }

    suspend fun tag(c: Context, txnIds: List<Long>) {
        if (!Store.prefs.locationTagging || txnIds.isEmpty()) return
        val l = runCatching { current(c) }.getOrNull() ?: return
        Store.repo.tagLocation(txnIds, l.latitude, l.longitude, l.accuracy, System.currentTimeMillis())
    }
}
