package io.github.jovalle.watchtower.tv.pairing

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import io.github.jovalle.watchtower.tv.api.ServerAddress
import kotlin.coroutines.resume
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl

internal data class DiscoveredServer(val name: String, val origin: HttpUrl)

internal suspend fun discoverServers(
    manager: NsdManager?,
    allowCleartext: Boolean,
    canPair: suspend (HttpUrl) -> Boolean,
    knownAddresses: List<String> = emptyList(),
    onFound: (DiscoveredServer) -> Unit,
): Unit = coroutineScope {
    val checked = mutableSetOf<HttpUrl>()
    suspend fun probe(candidate: DiscoveredServer) {
        if (synchronized(checked) { checked.add(candidate.origin) } &&
            withTimeoutOrNull(4_000) { canPair(candidate.origin) } == true
        ) {
            onFound(candidate)
        }
    }
    knownAddresses.forEach { address ->
        val origin = (ServerAddress.parse(address, allowCleartext) as? ServerAddress.Result.Valid)?.baseUrl
            ?: return@forEach
        launch { probe(DiscoveredServer("Watchtower", origin)) }
    }
    if (manager != null) {
        withTimeoutOrNull(7_000) {
            browse(manager).collect { service ->
                val candidate = resolve(manager, service, allowCleartext) ?: return@collect
                probe(candidate)
            }
        }
    }
}

private fun browse(manager: NsdManager) = callbackFlow {
    val listener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) = Unit
        override fun onDiscoveryStopped(serviceType: String) { close() }
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { close() }
        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
        override fun onServiceFound(service: NsdServiceInfo) { trySend(service) }
        override fun onServiceLost(service: NsdServiceInfo) = Unit
    }
    val started = runCatching { manager.discoverServices("_watchtower._tcp.", NsdManager.PROTOCOL_DNS_SD, listener) }
    if (started.isFailure) close()
    awaitClose {
        if (started.isSuccess) runCatching { manager.stopServiceDiscovery(listener) }
    }
}

// SHIELD and other pre-API 34 devices only support the one-shot resolver. Resolve one service at a time.
@Suppress("DEPRECATION")
private suspend fun resolve(manager: NsdManager, service: NsdServiceInfo, allowCleartext: Boolean): DiscoveredServer? =
    suspendCancellableCoroutine { continuation ->
        val listener = object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) { continuation.resume(null) }
            override fun onServiceResolved(info: NsdServiceInfo) {
                val origin = discoveredOrigin(info.attributes["url"]?.decodeToString(), info.host?.hostAddress, info.port, allowCleartext)
                continuation.resume(origin?.let { DiscoveredServer(info.serviceName, it) })
            }
        }
        try {
            manager.resolveService(service, listener)
        } catch (_: IllegalArgumentException) {
            continuation.resume(null)
        } catch (_: SecurityException) {
            continuation.resume(null)
        }
    }

internal fun discoveredOrigin(advertised: String?, host: String?, port: Int, allowCleartext: Boolean): HttpUrl? {
    if (advertised != null) {
        return (ServerAddress.parse(advertised, allowCleartext) as? ServerAddress.Result.Valid)?.baseUrl
    }
    if (!allowCleartext || host == null || port !in 1..65535) return null
    return runCatching { HttpUrl.Builder().scheme("http").host(host).port(port).build() }.getOrNull()
}
