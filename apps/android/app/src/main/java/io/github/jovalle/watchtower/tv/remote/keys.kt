package io.github.jovalle.watchtower.tv.remote

import android.view.KeyEvent

internal fun isShieldNetflixKey(vendor: Int, product: Int, source: Int, scan: Int, key: Int): Boolean =
    vendor == 0x0955 && product == 0x7217 && source == 0x301 && scan == 393 && key == KeyEvent.KEYCODE_BUTTON_12

internal class ShieldShortcutPress(private val launch: () -> Boolean) {
    private data class Press(val downTime: Long, val consumed: Boolean)

    private val presses = mutableMapOf<Int, Press>()

    fun handle(device: Int, downTime: Long, action: Int, repeat: Int): Boolean {
        val press = presses[device]?.takeIf { it.downTime == downTime }
        return when (action) {
            KeyEvent.ACTION_DOWN -> when {
                press != null -> press.consumed
                repeat != 0 -> false
                else -> launch().also { presses[device] = Press(downTime, it) }
            }
            KeyEvent.ACTION_UP -> {
                if (press != null) presses.remove(device)
                press?.consumed == true
            }
            else -> false
        }
    }

    fun clear() = presses.clear()
}
