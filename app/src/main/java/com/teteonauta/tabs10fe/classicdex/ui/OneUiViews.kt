package com.teteonauta.tabs10fe.classicdex.ui

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.PathInterpolator
import com.teteonauta.tabs10fe.classicdex.R

/**
 * Custom Samsung One UI 9 pill Switch:
 * Matches One UI 9 SeslSwitch proportions (50dp x 28dp track, 22dp elevated pure-white thumb,
 * smooth 220ms cubic-bezier transition and Samsung Blue #387AFF active track).
 */
class OneUiSwitch(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private val widthPx = (50f * density).toInt()
    private val heightPx = (28f * density).toInt()

    private var checked: Boolean = false
    private var progress: Float = 0f
    private var animator: ValueAnimator? = null
    private val argbEvaluator = ArgbEvaluator()
    private val interpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    private val trackRect = RectF()
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        setShadowLayer(2.5f * density, 0f, 1.2f * density, 0x33000000)
    }

    var onCheckedChangeListener: ((Boolean) -> Unit)? = null

    init {
        isClickable = false
        isFocusable = false
        setLayerType(LAYER_TYPE_SOFTWARE, null)
    }

    fun isChecked(): Boolean = checked

    fun setChecked(isChecked: Boolean, animate: Boolean = true) {
        if (checked == isChecked && animator == null) {
            progress = if (isChecked) 1f else 0f
            invalidate()
            return
        }
        checked = isChecked
        val target = if (isChecked) 1f else 0f
        animator?.cancel()
        if (!animate) {
            progress = target
            invalidate()
            return
        }
        animator = ValueAnimator.ofFloat(progress, target).apply {
            duration = 220L
            interpolator = this@OneUiSwitch.interpolator
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun toggleAnimated() {
        val next = !checked
        setChecked(next, animate = true)
        onCheckedChangeListener?.invoke(next)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(widthPx, heightPx)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val trackRadius = h / 2f

        val offColor = context.getColor(R.color.oneui_switch_track_off)
        val onColor = context.getColor(R.color.oneui_primary)
        trackPaint.color = argbEvaluator.evaluate(progress, offColor, onColor) as Int

        val inset = 1.5f * density
        trackRect.set(inset, inset, w - inset, h - inset)
        canvas.drawRoundRect(trackRect, trackRadius, trackRadius, trackPaint)

        val thumbRadius = (h - inset * 2f) * 0.42f
        val startCx = inset + (h - inset * 2f) / 2f
        val endCx = w - inset - (h - inset * 2f) / 2f
        val cx = startCx + (endCx - startCx) * progress
        val cy = h / 2f
        canvas.drawCircle(cx, cy, thumbRadius, thumbPaint)
    }
}

/**
 * Minimalist One UI 9 Settings-style hero illustration showing a Galaxy Tab running Classic DeX
 * (rounded bezel, subtle sky wallpaper, floating windows with window controls, and bottom taskbar).
 */
class DexHeroIllustrationView(context: Context) : View(context) {

    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val innerRect = RectF()
    private var dexActive: Boolean = false

    fun setDexActive(active: Boolean) {
        if (dexActive != active) {
            dexActive = active
            invalidate()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredH = (176f * d).toInt()
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, resolveSize(desiredH, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Soft rounded illustration stage matching Samsung Settings illustration cards
        paint.shader = null
        paint.color = context.getColor(R.color.oneui_hero_bg)
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, 18f * d, 18f * d, paint)

        // Centered Galaxy Tab landscape silhouette
        val tabH = h * 0.76f
        val tabW = (tabH * 1.56f).coerceAtMost(w * 0.78f)
        val tabL = (w - tabW) / 2f
        val tabT = (h - tabH) / 2f
        val bezelR = 14f * d
        val bezelStroke = 6f * d

        // Subtle soft ground shadow under tablet
        paint.color = 0x16000000
        rect.set(tabL + 4f * d, tabT + 5f * d, tabL + tabW - 4f * d, tabT + tabH + 4f * d)
        canvas.drawRoundRect(rect, bezelR, bezelR, paint)

        // Tablet outer bezel
        paint.color = context.getColor(R.color.oneui_hero_bezel)
        rect.set(tabL, tabT, tabL + tabW, tabT + tabH)
        canvas.drawRoundRect(rect, bezelR, bezelR, paint)

        // Screen wallpaper gradient
        val scrL = tabL + bezelStroke
        val scrT = tabT + bezelStroke
        val scrR = tabL + tabW - bezelStroke
        val scrB = tabT + tabH - bezelStroke
        val scrW = scrR - scrL
        val scrH = scrB - scrT
        val scrRad = 9.5f * d

        paint.shader = LinearGradient(
            scrL, scrT, scrR, scrB,
            context.getColor(R.color.oneui_hero_wall_top),
            context.getColor(R.color.oneui_hero_wall_bot),
            Shader.TileMode.CLAMP
        )
        innerRect.set(scrL, scrT, scrR, scrB)
        canvas.drawRoundRect(innerRect, scrRad, scrRad, paint)
        paint.shader = null

        val accent = context.getColor(R.color.oneui_primary)
        val winColor = context.getColor(R.color.oneui_hero_window)
        val winBarColor = context.getColor(R.color.oneui_hero_window_bar)

        // Left floating DeX app window
        val w1L = scrL + scrW * 0.08f
        val w1T = scrT + scrH * 0.11f
        val w1W = scrW * 0.48f
        val w1H = scrH * 0.60f
        drawMiniWindow(canvas, w1L, w1T, w1W, w1H, winColor, winBarColor, accent, isPrimary = true)

        // Right floating DeX app window (slightly offset for authentic desktop depth)
        val w2L = scrL + scrW * 0.50f
        val w2T = scrT + scrH * 0.20f
        val w2W = scrW * 0.42f
        val w2H = scrH * 0.54f
        drawMiniWindow(canvas, w2L, w2T, w2W, w2H, winColor, winBarColor, accent, isPrimary = false)

        // Bottom DeX Taskbar
        val barH = scrH * 0.16f
        val barT = scrB - barH
        paint.color = context.getColor(R.color.oneui_hero_taskbar)
        canvas.save()
        val clipPath = android.graphics.Path().apply {
            addRoundRect(innerRect, scrRad, scrRad, android.graphics.Path.Direction.CW)
        }
        canvas.clipPath(clipPath)
        rect.set(scrL, barT, scrR, scrB)
        canvas.drawRect(rect, paint)

        // Taskbar Apps button (left) + pinned app dots + right status tray pill
        val iconY = barT + barH * 0.5f
        val dotR = barH * 0.24f

        // Apps grid dot (accent)
        paint.color = accent
        canvas.drawCircle(scrL + scrW * 0.07f, iconY, dotR, paint)

        // Pinned taskbar app pills
        val appColors = intArrayOf(
            if (dexActive) accent else 0xFF5D96FF.toInt(),
            0xFF34B3A0.toInt(),
            0xFFF09A3E.toInt()
        )
        for (i in appColors.indices) {
            paint.color = appColors[i]
            val cx = scrL + scrW * (0.17f + i * 0.085f)
            rect.set(cx - dotR, iconY - dotR, cx + dotR, iconY + dotR)
            canvas.drawRoundRect(rect, dotR * 0.55f, dotR * 0.55f, paint)
        }

        // Right tray (clock/status pill)
        paint.color = context.getColor(R.color.oneui_text_secondary)
        paint.alpha = 115
        val trayW = scrW * 0.16f
        val trayH = barH * 0.36f
        rect.set(scrR - scrW * 0.05f - trayW, iconY - trayH / 2f, scrR - scrW * 0.05f, iconY + trayH / 2f)
        canvas.drawRoundRect(rect, trayH / 2f, trayH / 2f, paint)
        paint.alpha = 255

        canvas.restore()
    }

    private fun drawMiniWindow(
        canvas: Canvas,
        l: Float,
        t: Float,
        w: Float,
        h: Float,
        bodyColor: Int,
        headerColor: Int,
        accent: Int,
        isPrimary: Boolean
    ) {
        val r = 6.5f * d
        // Soft drop shadow
        paint.color = 0x1A000000
        rect.set(l + 1.5f * d, t + 2.5f * d, l + w + 1.5f * d, t + h + 2.5f * d)
        canvas.drawRoundRect(rect, r, r, paint)

        // Window body
        paint.color = bodyColor
        rect.set(l, t, l + w, t + h)
        canvas.drawRoundRect(rect, r, r, paint)

        // Header bar
        val hdrH = h * 0.21f
        paint.color = headerColor
        canvas.save()
        val p = android.graphics.Path().apply { addRoundRect(rect, r, r, android.graphics.Path.Direction.CW) }
        canvas.clipPath(p)
        canvas.drawRect(l, t, l + w, t + hdrH, paint)
        canvas.restore()

        // Mini window caption dots (right)
        val dotR = 1.7f * d
        val dotCy = t + hdrH * 0.5f
        paint.color = if (isPrimary) accent else context.getColor(R.color.oneui_text_secondary)
        paint.alpha = if (isPrimary) 210 else 120
        for (i in 0..2) {
            val cx = l + w - (6f + i * 5.2f) * d
            canvas.drawCircle(cx, dotCy, dotR, paint)
        }
        paint.alpha = 255

        // Minimalist skeleton content lines inside window
        paint.color = accent
        paint.alpha = if (isPrimary) 42 else 28
        rect.set(l + 8f * d, t + hdrH + 7f * d, l + w * 0.62f, t + hdrH + 12f * d)
        canvas.drawRoundRect(rect, 2.5f * d, 2.5f * d, paint)

        paint.color = context.getColor(R.color.oneui_text_secondary)
        paint.alpha = 48
        rect.set(l + 8f * d, t + hdrH + 16f * d, l + w * 0.84f, t + hdrH + 20f * d)
        canvas.drawRoundRect(rect, 2f * d, 2f * d, paint)
        rect.set(l + 8f * d, t + hdrH + 24f * d, l + w * 0.72f, t + hdrH + 28f * d)
        canvas.drawRoundRect(rect, 2f * d, 2f * d, paint)
        paint.alpha = 255
    }
}
