package com.github.IAP2Loc

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One foreground fix. Cancellation, timeout and success all remove both provider listeners. */
internal class PhoneLocation(context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)

    @SuppressLint("MissingPermission") // The caller requests fine/coarse permissions before use.
    suspend fun current(): Location {
        check(manager.isLocationEnabled) { "请先在系统设置中开启手机定位" }
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        check(providers.isNotEmpty()) { "当前没有可用的定位服务" }
        val now = SystemClock.elapsedRealtimeNanos()
        val recent = providers.mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .filter { now - it.elapsedRealtimeNanos in 0..30_000_000_000L && it.hasAccuracy() }
            .minByOrNull { it.accuracy }
        if (recent != null) return recent

        return withTimeoutOrNull(20_000) {
            suspendCancellableCoroutine { continuation ->
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        if (!continuation.isActive) return
                        manager.removeUpdates(this)
                        continuation.resume(location)
                    }
                    override fun onProviderDisabled(provider: String) {
                        if (continuation.isActive && !manager.isLocationEnabled) {
                            manager.removeUpdates(this)
                            continuation.resumeWithException(IllegalStateException("手机定位已关闭"))
                        }
                    }
                    override fun onProviderEnabled(provider: String) = Unit
                    @Deprecated("Legacy provider callback")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                }
                continuation.invokeOnCancellation { manager.removeUpdates(listener) }
                var registered = false
                for (provider in providers) {
                    if (!continuation.isActive) break
                    try {
                        manager.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
                        registered = true
                    } catch (_: SecurityException) {
                        // An approximate-location grant can make one provider unavailable.
                    } catch (_: IllegalArgumentException) {
                        // A device may report a provider that is temporarily unavailable.
                    }
                }
                if (!registered && continuation.isActive) {
                    manager.removeUpdates(listener)
                    continuation.resumeWithException(IllegalStateException("无法获取位置，请检查定位权限和系统定位服务"))
                }
            }
        } ?: error("暂时未获取到手机位置，请到开阔处重试")
    }
}
