package io.github.jovalle.watchtower.tv.remote

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import io.github.jovalle.watchtower.remote.Link
import io.github.jovalle.watchtower.tv.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal fun supportsShieldShortcuts(context: Context): Boolean =
    Build.MANUFACTURER.equals("NVIDIA", ignoreCase = true) &&
        Build.MODEL.equals("SHIELD Android TV", ignoreCase = true) &&
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

internal fun shieldShortcutsEnabled(context: Context): Boolean {
    val service = ComponentName(context, RemoteShortcutService::class.java)
    val manager = context.getSystemService(AccessibilityManager::class.java) ?: return false
    return manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any {
        ComponentName.unflattenFromString(it.id) == service
    }
}

class RemoteShortcutService : AccessibilityService() {
    private val presses = ShieldShortcutPress(::openWatchtower)
    private var active = false
    private var pairingJob: Job? = null
    private var listener: RemoteListener? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        active = supportsShieldShortcuts(this)
        if (!active) {
            disableSelf()
            return
        }
        serviceInfo = serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        }
        pairingJob?.cancel()
        pairingJob = CoroutineScope(Dispatchers.Main.immediate).launch {
            RemotePairing.changes.collect {
                listener?.close()
                listener = RemotePairing.peer(this@RemoteShortcutService)?.let { certificate ->
                    RemoteListener(certificate, ::openPairedTarget)
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = presses.clear()

    override fun onUnbind(intent: Intent?): Boolean {
        stopShortcuts()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        stopShortcuts()
        super.onDestroy()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!active) return false
        val device = event.device ?: return false
        if (!isShieldNetflixKey(device.vendorId, device.productId, event.source, event.scanCode, event.keyCode)) {
            return false
        }
        return presses.handle(event.deviceId, event.downTime, event.action, event.repeatCount)
    }

    private fun stopShortcuts() {
        active = false
        presses.clear()
        pairingJob?.cancel()
        pairingJob = null
        listener?.close()
        listener = null
    }

    private fun openPairedTarget(action: Int): Boolean = when (action) {
        Link.WATCHTOWER -> openWatchtower()
        Link.PLEX -> packageManager.getLeanbackLaunchIntentForPackage("com.plexapp.android")?.let(::open) == true
        else -> false
    }

    private fun openWatchtower(): Boolean = open(
        Intent(Intent.ACTION_MAIN).setClass(this, MainActivity::class.java)
            .addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
    )

    private fun open(intent: Intent): Boolean = try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
