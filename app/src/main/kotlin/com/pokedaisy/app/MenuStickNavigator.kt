package com.pokedaisy.app

import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import com.pokedaisy.app.companion.data.CoreKey

/**
 * Translates left-stick (AXIS_X / AXIS_Y) deflections into synthetic DPAD key events with smooth
 * [HatRepeat] auto-repeat for menu activities ([LibraryActivity], [SettingsActivity]) so devices
 * without a touchscreen can navigate every list, grid, and dialog with either the D-pad or left stick.
 *
 * Intentionally ignores AXIS_HAT_X / AXIS_HAT_Y so handhelds whose D-pad emits both HAT axes and
 * KEYCODE_DPAD_* never double-step.
 */
class MenuStickNavigator(
    private val dispatchKey: (KeyEvent) -> Boolean,
) {
    private var prevBits = 0
    private val repeat = HatRepeat()

    fun onMotion(event: MotionEvent): Boolean {
        if (event.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK) return false
        val bits = GbaInput.axisBits(
            event.getAxisValue(MotionEvent.AXIS_X),
            event.getAxisValue(MotionEvent.AXIS_Y),
            0f,
            0f,
        )
        val pressed = bits and prevBits.inv()
        val hadPrev = prevBits != 0
        prevBits = bits
        if (pressed != 0) {
            keyCodeFor(pressed)?.let { sendDpad(it, repeatCount = 0) }
        }
        repeat.update(bits, pressed) { bit ->
            keyCodeFor(bit)?.let { sendDpad(it, repeatCount = 1) }
        }
        return bits != 0 || hadPrev
    }

    fun stop() {
        prevBits = 0
        repeat.stop()
    }

    private fun sendDpad(keyCode: Int, repeatCount: Int) {
        val now = SystemClock.uptimeMillis()
        dispatchKey(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, repeatCount))
        dispatchKey(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
    }

    private fun keyCodeFor(bits: Int): Int? = when {
        bits and CoreKey.UP != 0 -> KeyEvent.KEYCODE_DPAD_UP
        bits and CoreKey.DOWN != 0 -> KeyEvent.KEYCODE_DPAD_DOWN
        bits and CoreKey.LEFT != 0 -> KeyEvent.KEYCODE_DPAD_LEFT
        bits and CoreKey.RIGHT != 0 -> KeyEvent.KEYCODE_DPAD_RIGHT
        else -> null
    }
}
