package com.pokedaisy.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import java.nio.ByteBuffer

/**
 * Plain Canvas-based game renderer used when SAFE DISPLAY is enabled (e.g. Allwinner H700 / RG34XXSP).
 *
 * Drawing directly into the Activity's own window avoids creating a separate SurfaceView / HWC DEVICE
 * overlay layer (which triggers Allwinner sunxi-disp2 `disp_dma_map_core: dma_map_sg failed:0` black
 * screens) and eliminates the GLThread + EGL swapchain overhead (~10-12% CPU saved).
 */
class SafeCanvasGameView(context: Context) : View(context) {
    private val lock = Any()
    private var source: ByteBuffer? = null
    private var staging: ByteBuffer? = null
    private var bitmap: Bitmap? = null
    private var frameW = 256
    private var frameH = 192
    private var hasFrame = false

    private val paint = Paint().apply { isFilterBitmap = false }
    private val dst = Rect()

    var stretch: Boolean = false
        set(v) {
            if (field == v) return
            field = v
            place(width, height)
            invalidate()
        }

    var holdFrame: () -> Boolean = { false }
    var onGameRect: ((RectF?) -> Unit)? = null
    var onCoreRect: ((RectF) -> Unit)? = null

    init {
        setBackgroundColor(Color.BLACK)
        isFocusable = true
        isFocusableInTouchMode = true
        defaultFocusHighlightEnabled = false
    }

    fun bind(buffer: ByteBuffer, width: Int, height: Int) {
        synchronized(lock) {
            source = buffer
            if (staging == null || frameW != width || frameH != height) {
                frameW = width
                frameH = height
                staging = ByteBuffer.allocateDirect(width * height * 4)
                bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            }
            hasFrame = false
        }
        post {
            place(this.width, this.height)
            invalidate()
        }
    }

    fun unbind() {
        synchronized(lock) {
            source = null
            hasFrame = false
        }
    }

    fun publishFrame() {
        if (holdFrame()) return
        synchronized(lock) {
            val src = source ?: return
            val stg = staging ?: return
            val bytes = frameW * frameH * 4
            if (src.capacity() < bytes || stg.capacity() < bytes) return
            val dup = src.duplicate()
            dup.position(0)
            dup.limit(bytes)
            stg.clear()
            stg.put(dup)
            hasFrame = true
        }
        postInvalidateOnAnimation()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        place(w, h)
    }

    private fun place(w: Int, h: Int) {
        if (w <= 0 || h <= 0 || frameW <= 0 || frameH <= 0) return
        if (stretch) {
            dst.set(0, 0, w, h)
        } else {
            val scale = minOf(w.toFloat() / frameW, h.toFloat() / frameH)
            val dw = (frameW * scale).toInt()
            val dh = (frameH * scale).toInt()
            val left = (w - dw) / 2
            val top = (h - dh) / 2
            dst.set(left, top, left + dw, top + dh)
        }
        val copy = RectF(dst)
        onGameRect?.invoke(copy)
        onCoreRect?.invoke(copy)
    }

    override fun onDraw(canvas: Canvas) {
        if (dst.isEmpty) return
        val bmp = synchronized(lock) {
            if (!hasFrame) return
            val stg = staging ?: return
            val b = bitmap ?: return
            stg.rewind()
            b.copyPixelsFromBuffer(stg)
            b
        }
        canvas.drawBitmap(bmp, null, dst, paint)
    }
}
