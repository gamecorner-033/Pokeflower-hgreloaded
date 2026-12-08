package com.pokedaisy.app

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.math.hypot

/**
 * Right-stick virtual DS stylus for non-touchscreen handhelds (e.g. RG34XXSP).
 *
 * Right stick (AXIS_Z/AXIS_RZ or AXIS_RX/AXIS_RY) moves a cursor across the 256x192 DS touch screen;
 * R3 (or configured stylus button) taps and holds/drags via [MgbaCore.pkNdsTouch].
 * Draws directly in [NdsTouchScreenView.onDraw] with zero extra surfaces or CMA memory.
 */
object NdsVirtualStylus {
    private const val DEADZONE = 0.16f
    private const val HIDE_DELAY_MS = 4000L
    private const val TICK_MS = 16L

    /** Speeds in DS pixels per second: SLOW, NORMAL, FAST. */
    private val SPEEDS = floatArrayOf(125f, 215f, 330f)

    @Volatile var enabled: Boolean = true
    @Volatile var speedMode: Int = 1

    @Volatile var x: Float = NdsBottomFrame.W / 2f
        private set
    @Volatile var y: Float = NdsBottomFrame.H / 2f
        private set
    @Volatile var visible: Boolean = false
        private set
    @Volatile var pressed: Boolean = false
        private set

    private var stickX = 0f
    private var stickY = 0f
    private var lastTickMs = 0L
    private var lastActiveMs = 0L
    private var running = false

    private val main by lazy { Handler(Looper.getMainLooper()) }

    // Pre-allocated paints for zero-GC onDraw.
    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(215, 0, 0, 0)
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.WHITE
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(90, 255, 215, 0)
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            val now = SystemClock.uptimeMillis()
            val dt = ((now - lastTickMs).coerceIn(1L, 50L)) / 1000f
            lastTickMs = now

            val moving = stickX != 0f || stickY != 0f
            if (moving) {
                val speed = SPEEDS[speedMode.coerceIn(0, SPEEDS.lastIndex)]
                val nx = (x + stickX * speed * dt).coerceIn(0f, (NdsBottomFrame.W - 1).toFloat())
                val ny = (y + stickY * speed * dt).coerceIn(0f, (NdsBottomFrame.H - 1).toFloat())
                val changed = nx != x || ny != y
                x = nx
                y = ny
                lastActiveMs = now
                if (pressed && changed && !NdsBottomFrame.held) {
                    runCatching { MgbaCore.pkNdsTouch(true, x.toInt(), y.toInt()) }
                }
                NdsBottomFrame.invalidateViews()
            } else if (!pressed && visible && now - lastActiveMs >= HIDE_DELAY_MS) {
                visible = false
                running = false
                NdsBottomFrame.invalidateViews()
                return
            }

            main.postDelayed(this, TICK_MS)
        }
    }

    /**
     * Feed right-stick axes (-1..1). Returns true if the stick was deflected past deadzone.
     * [onWake] is invoked when the stylus becomes active (e.g. to open the floating DS touch window).
     */
    fun onStick(rawX: Float, rawY: Float, onWake: () -> Unit): Boolean {
        if (!enabled) return false
        val mag = hypot(rawX, rawY)
        if (mag <= DEADZONE) {
            stickX = 0f
            stickY = 0f
            return false
        }
        // Smooth radial scaling with quadratic curve for fine precision near center + fast travel at edge.
        val norm = ((mag - DEADZONE) / (1f - DEADZONE)).coerceIn(0f, 1f)
        val curved = norm * (0.45f + 0.55f * norm)
        stickX = (rawX / mag) * curved
        stickY = (rawY / mag) * curved

        val now = SystemClock.uptimeMillis()
        val wasVisible = visible
        visible = true
        lastActiveMs = now
        if (!wasVisible) {
            onWake()
            NdsBottomFrame.invalidateViews()
        } else if (mag > 0.35f) {
            // Also wake if the user closed the floating window and pushed the stick again.
            onWake()
        }
        ensureRunning(now)
        return true
    }

    /**
     * Press or release the virtual stylus at the current cursor position.
     * Supports tap and hold+drag when combined with [onStick].
     */
    fun onTap(down: Boolean, onWake: () -> Unit): Boolean {
        if (!enabled) return false
        val now = SystemClock.uptimeMillis()
        if (down) {
            onWake()
            visible = true
            pressed = true
            lastActiveMs = now
            if (!NdsBottomFrame.held) {
                runCatching { MgbaCore.pkNdsTouch(true, x.toInt(), y.toInt()) }
            }
            ensureRunning(now)
            NdsBottomFrame.invalidateViews()
        } else {
            val wasPressed = pressed
            pressed = false
            lastActiveMs = now
            if (wasPressed) {
                runCatching { MgbaCore.pkNdsTouch(false, 0, 0) }
                NdsBottomFrame.invalidateViews()
            }
        }
        return true
    }

    /** Lift stylus, hide cursor, and stop the tick loop (on pause / game exit / mode change). */
    fun reset() {
        val wasPressed = pressed
        val wasVisible = visible
        stickX = 0f
        stickY = 0f
        pressed = false
        visible = false
        running = false
        main.removeCallbacks(tick)
        if (wasPressed) {
            runCatching { MgbaCore.pkNdsTouch(false, 0, 0) }
        }
        if (wasVisible) {
            NdsBottomFrame.invalidateViews()
        }
    }

    private fun ensureRunning(now: Long) {
        if (!running) {
            running = true
            lastTickMs = now
            main.removeCallbacks(tick)
            main.postDelayed(tick, TICK_MS)
        }
    }

    /** Draw the stylus cursor onto [canvas] inside the DS touch screen's destination rect [dst]. */
    fun draw(canvas: Canvas, dst: Rect) {
        if (!enabled || !visible || dst.isEmpty) return
        val cx = dst.left + (x / NdsBottomFrame.W) * dst.width()
        val cy = dst.top + (y / NdsBottomFrame.H) * dst.height()
        val unit = (dst.width() / 256f).coerceAtLeast(1f)
        val radius = (if (pressed) 5.5f else 7f) * unit
        val stroke = (1.6f * unit).coerceAtLeast(2f)
        val tickLen = 3.5f * unit

        if (pressed) {
            canvas.drawCircle(cx, cy, radius, fillPaint)
        }

        // Outer dark outline for contrast on bright DS menus
        outerPaint.strokeWidth = stroke * 2.1f
        canvas.drawCircle(cx, cy, radius, outerPaint)
        canvas.drawLine(cx - radius - tickLen, cy, cx - radius + stroke, cy, outerPaint)
        canvas.drawLine(cx + radius - stroke, cy, cx + radius + tickLen, cy, outerPaint)
        canvas.drawLine(cx, cy - radius - tickLen, cx, cy - radius + stroke, outerPaint)
        canvas.drawLine(cx, cy + radius - stroke, cx, cy + radius + tickLen, outerPaint)

        // Inner bright reticle (gold when tapping/dragging, white when hovering)
        ringPaint.color = if (pressed) Color.rgb(255, 215, 0) else Color.WHITE
        ringPaint.strokeWidth = stroke
        canvas.drawCircle(cx, cy, radius, ringPaint)
        canvas.drawLine(cx - radius - tickLen, cy, cx - radius + stroke * 0.5f, cy, ringPaint)
        canvas.drawLine(cx + radius - stroke * 0.5f, cy, cx + radius + tickLen, cy, ringPaint)
        canvas.drawLine(cx, cy - radius - tickLen, cx, cy - radius + stroke * 0.5f, ringPaint)
        canvas.drawLine(cx, cy + radius - stroke * 0.5f, cx, cy + radius + tickLen, ringPaint)

        // Center precision dot
        dotPaint.color = Color.argb(220, 0, 0, 0)
        canvas.drawCircle(cx, cy, (1.8f * unit).coerceAtLeast(2f), dotPaint)
        dotPaint.color = if (pressed) Color.rgb(255, 215, 0) else Color.WHITE
        canvas.drawCircle(cx, cy, (1.1f * unit).coerceAtLeast(1.3f), dotPaint)
    }
}
