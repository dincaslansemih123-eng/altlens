package com.altlens

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView

/** Oyunun üstünde duran iki küçük pencere: çeviri kutusu ve sağ üstteki durum hapı. Hepsi ana iş parçacığında çağrılmalı. */
class Overlay(ctx: Context) {
    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val dp = ctx.resources.displayMetrics.density
    private val subtitle = TextView(ctx)
    private val pill = TextView(ctx)
    private val subLp = params(false)
    private val pillLp = params(true)
    private var added = false

    var onPillClick: (() -> Unit)? = null

    /** Çeviri kutusunun görünür olup olmadığı ve yüksekliği (piksel). Servis, kendi kutumuzu OCR'dan çıkarmak için kullanır. */
    @Volatile
    var boxVisible = false

    @Volatile
    var boxHeight = 0

    private fun px(v: Int): Int = (v * dp).toInt()

    private fun params(touchable: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        )
    }

    private fun box(radiusDp: Int): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(Color.parseColor("#F20E1014"))
        g.cornerRadius = px(radiusDp).toFloat()
        g.setStroke(px(1), Color.parseColor("#262B35"))
        return g
    }

    init {
        subtitle.setTextColor(Color.WHITE)
        subtitle.textSize = 20f
        subtitle.gravity = Gravity.CENTER
        subtitle.setPadding(px(16), px(10), px(16), px(10))
        subtitle.background = box(14)
        subtitle.visibility = View.GONE

        pill.setTextColor(Color.WHITE)
        pill.textSize = 14f
        pill.gravity = Gravity.CENTER
        pill.minHeight = px(44)
        pill.setPadding(px(16), px(8), px(16), px(8))
        pill.background = box(22)
        pill.text = "Başlıyor…"
        pill.setOnClickListener { onPillClick?.invoke() }
        subtitle.addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ -> boxHeight = bottom - top }
    }

    fun show(): Boolean {
        if (added) return true
        return try {
            subLp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            pillLp.gravity = Gravity.TOP or Gravity.END
            pillLp.x = px(16)
            pillLp.y = px(16)
            wm.addView(subtitle, subLp)
            wm.addView(pill, pillLp)
            added = true
            true
        } catch (e: Exception) {
            false
        }
    }

    /** bottomPx: kutunun alt kenarının ekranın altından uzaklığı (piksel). */
    fun setSubtitle(text: String, screenW: Int, bottomPx: Int) {
        if (!added) return
        if (text.isEmpty()) {
            boxVisible = false
            subtitle.visibility = View.GONE
            return
        }
        subtitle.maxWidth = (screenW * 0.8f).toInt()
        subtitle.text = text
        subtitle.visibility = View.VISIBLE
        subLp.y = bottomPx
        boxVisible = true
        try {
            wm.updateViewLayout(subtitle, subLp)
        } catch (e: Exception) {
            // pencere kapanmış olabilir
        }
    }

    fun setPill(text: String) {
        if (!added) return
        pill.text = text
    }

    fun hide() {
        if (!added) return
        added = false
        try {
            wm.removeView(subtitle)
        } catch (e: Exception) {
        }
        try {
            wm.removeView(pill)
        } catch (e: Exception) {
        }
    }
}
