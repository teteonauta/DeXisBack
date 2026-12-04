package com.teteonauta.tabs10fe.classicdex.ui

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Fallback fullscreen Samsung DeX transition Activity using SamsungSharpSans-Bold with optical
 * materialize/dematerialize blur + scale + emerge/retract choreography.
 */
class DexTransitionActivity : Activity() {

    companion object {
        const val EXTRA_TARGET_ENABLED = "target_enabled"

        fun createIntent(context: Context, targetEnabled: Boolean): Intent {
            return Intent(context, DexTransitionActivity::class.java).apply {
                putExtra(EXTRA_TARGET_ENABLED, targetEnabled)
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION or
                        Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                )
            }
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var activeAnimator: AnimatorSet? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val targetEnabled = intent.getBooleanExtra(EXTRA_TARGET_ENABLED, true)

        window.decorView.windowInsetsController?.let { controller ->
            controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
            controller.systemBarsBehavior =
                WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val initialDensity = resources.displayMetrics.density
        val logoTextPx = 64f * initialDensity
        val blurPadV = dp(24)
        val blurPadEnd = dp(24)
        val maxBlurPx = 22f * (initialDensity / 1.75f).coerceIn(0.85f, 1.5f)

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        val logoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            alpha = 0f
        }

        val brandTypeface = try {
            Typeface.createFromAsset(assets, "fonts/SamsungSharpSans-Bold.ttf")
        } catch (_: Throwable) {
            Typeface.DEFAULT_BOLD
        }

        val samsungText = TextView(this).apply {
            text = "Samsung"
            setTextSize(TypedValue.COMPLEX_UNIT_PX, logoTextPx)
            setTextColor(Color.WHITE)
            typeface = brandTypeface
            includeFontPadding = false
            setPadding(0, blurPadV, 0, blurPadV)
            setBackgroundColor(Color.BLACK)
        }

        val dexText = TextView(this).apply {
            text = "DeX"
            setTextSize(TypedValue.COMPLEX_UNIT_PX, logoTextPx)
            setTextColor(Color.WHITE)
            typeface = brandTypeface
            includeFontPadding = false
            setPadding(dp(18), blurPadV, blurPadEnd, blurPadV)
        }

        val dexClipContainer = FrameLayout(this).apply {
            clipChildren = true
            clipToPadding = false
            addView(
                dexText,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )
        }

        logoRow.addView(samsungText)
        logoRow.addView(dexClipContainer)

        root.addView(
            logoRow,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )

        setContentView(root)

        logoRow.post {
            val dexVisibleWidth = (dexClipContainer.width - blurPadEnd).toFloat().coerceAtLeast(dp(135).toFloat())
            val slideDist = dexVisibleWidth * 0.92f
            val centerShift = (dexVisibleWidth + blurPadEnd) / 2f

            dexText.pivotX = dp(18).toFloat()
            dexText.pivotY = dexText.height / 2f

            fun applyBlur(radius: Float) {
                try {
                    if (radius < 0.6f) {
                        dexText.setRenderEffect(null)
                    } else {
                        dexText.setRenderEffect(
                            RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
                        )
                    }
                } catch (_: Throwable) {
                }
            }

            if (targetEnabled) {
                logoRow.translationX = centerShift
                dexText.translationX = -slideDist
                dexText.alpha = 0f
                dexText.scaleX = 0.84f
                dexText.scaleY = 0.84f
                applyBlur(maxBlurPx)

                val fadeIn = ObjectAnimator.ofFloat(logoRow, View.ALPHA, 0f, 1f).apply {
                    duration = 240L
                    interpolator = DecelerateInterpolator()
                }
                val slideCurve = PathInterpolator(0.20f, 1f, 0.34f, 1f)
                val shiftRow = ObjectAnimator.ofFloat(logoRow, View.TRANSLATION_X, centerShift, blurPadEnd / 2f).apply {
                    duration = 820L
                    startDelay = 280L
                    interpolator = slideCurve
                }
                val emergeDex = ObjectAnimator.ofFloat(dexText, View.TRANSLATION_X, -slideDist, 0f).apply {
                    duration = 820L
                    startDelay = 280L
                    interpolator = slideCurve
                }
                val scaleXDex = ObjectAnimator.ofFloat(dexText, View.SCALE_X, 0.84f, 1f).apply {
                    duration = 760L
                    startDelay = 300L
                    interpolator = slideCurve
                }
                val scaleYDex = ObjectAnimator.ofFloat(dexText, View.SCALE_Y, 0.84f, 1f).apply {
                    duration = 760L
                    startDelay = 300L
                    interpolator = slideCurve
                }
                val fadeInDex = ObjectAnimator.ofFloat(dexText, View.ALPHA, 0f, 1f).apply {
                    duration = 560L
                    startDelay = 300L
                    interpolator = DecelerateInterpolator()
                }
                val materializeBlur = ValueAnimator.ofFloat(maxBlurPx, 0f).apply {
                    duration = 760L
                    startDelay = 300L
                    interpolator = DecelerateInterpolator(1.6f)
                    addUpdateListener { applyBlur(it.animatedValue as Float) }
                }

                activeAnimator = AnimatorSet().apply {
                    playTogether(fadeIn, shiftRow, emergeDex, scaleXDex, scaleYDex, fadeInDex, materializeBlur)
                    start()
                }
            } else {
                logoRow.translationX = blurPadEnd / 2f
                dexText.translationX = 0f
                dexText.alpha = 1f
                dexText.scaleX = 1f
                dexText.scaleY = 1f
                applyBlur(0f)

                val fadeIn = ObjectAnimator.ofFloat(logoRow, View.ALPHA, 0f, 1f).apply {
                    duration = 220L
                    interpolator = DecelerateInterpolator()
                }
                val retractCurve = PathInterpolator(0.38f, 0f, 0.20f, 1f)
                val retractDex = ObjectAnimator.ofFloat(dexText, View.TRANSLATION_X, 0f, -slideDist).apply {
                    duration = 800L
                    startDelay = 280L
                    interpolator = retractCurve
                }
                val scaleXDex = ObjectAnimator.ofFloat(dexText, View.SCALE_X, 1f, 0.84f).apply {
                    duration = 700L
                    startDelay = 300L
                    interpolator = retractCurve
                }
                val scaleYDex = ObjectAnimator.ofFloat(dexText, View.SCALE_Y, 1f, 0.84f).apply {
                    duration = 700L
                    startDelay = 300L
                    interpolator = retractCurve
                }
                val fadeOutDex = ObjectAnimator.ofFloat(dexText, View.ALPHA, 1f, 0f).apply {
                    duration = 560L
                    startDelay = 340L
                    interpolator = DecelerateInterpolator()
                }
                val dematerializeBlur = ValueAnimator.ofFloat(0f, maxBlurPx).apply {
                    duration = 660L
                    startDelay = 290L
                    interpolator = retractCurve
                    addUpdateListener { applyBlur(it.animatedValue as Float) }
                }
                val recenterSamsung = ObjectAnimator.ofFloat(logoRow, View.TRANSLATION_X, blurPadEnd / 2f, centerShift).apply {
                    duration = 800L
                    startDelay = 280L
                    interpolator = retractCurve
                }

                activeAnimator = AnimatorSet().apply {
                    playTogether(fadeIn, retractDex, scaleXDex, scaleYDex, fadeOutDex, dematerializeBlur, recenterSamsung)
                    start()
                }
            }
        }

        DexToggleManager.applyModeSwitch(applicationContext, targetEnabled)

        handler.postDelayed({
            DexToggleManager.goHome(applicationContext)
        }, 1200L)

        handler.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            root.animate()
                .alpha(0f)
                .setDuration(320L)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction {
                    finish()
                    @Suppress("DEPRECATION")
                    overridePendingTransition(0, android.R.anim.fade_out)
                }
                .start()
        }, 1850L)
    }

    override fun onDestroy() {
        activeAnimator?.cancel()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
