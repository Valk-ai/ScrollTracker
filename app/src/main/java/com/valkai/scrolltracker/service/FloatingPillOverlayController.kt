package com.valkai.scrolltracker.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.valkai.scrolltracker.BuildConfig
import com.valkai.scrolltracker.domain.model.HealthBand
import com.valkai.scrolltracker.domain.model.TrackedSurface
import kotlin.math.abs

class RingIndicatorView(context: Context) : View(context) {
    private var progress: Float = 0f
    private var ringColor: Int = Color.parseColor("#2E7D5B")
    private var trackColor: Int = Color.parseColor("#332E7D5B")

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val arcRect = RectF()

    fun setState(progress: Float, ringColor: Int, trackColor: Int) {
        this.progress = progress.coerceIn(0f, 1f)
        this.ringColor = ringColor
        this.trackColor = trackColor
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val strokeWidth = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            2.8f,
            resources.displayMetrics,
        )
        trackPaint.strokeWidth = strokeWidth
        trackPaint.color = trackColor
        progressPaint.strokeWidth = strokeWidth
        progressPaint.color = ringColor

        val pad = strokeWidth / 2f + 1f
        arcRect.set(pad, pad, width - pad, height - pad)
        canvas.drawOval(arcRect, trackPaint)
        val sweep = 360f * progress
        if (sweep > 0.5f) {
            canvas.drawArc(arcRect, -90f, sweep, false, progressPaint)
        }
    }
}

/**
 * Draggable edge-snapping floating pill rendered via TYPE_ACCESSIBILITY_OVERLAY
 * (requires no separate "Display over other apps" permission).
 */
class FloatingPillOverlayController(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onTapOpenApp: () -> Unit,
    private val onPositionChanged: (snapRight: Boolean, verticalFraction: Float) -> Unit,
    private val onOverlayStatusChanged: (status: String, error: String?) -> Unit = { _, _ -> },
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var rootView: LinearLayout? = null
    private var ringView: RingIndicatorView? = null
    private var labelView: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var isAttached = false

    private var snapRight = true
    private var verticalFraction = 0.28f
    private var lastPositionedWidth = -1

    fun showOrUpdate(
        surface: TrackedSurface,
        count: Int,
        cap: Int,
        band: HealthBand,
        savedSnapRight: Boolean,
        savedVerticalFraction: Float,
    ) {
        mainHandler.post {
            if (!isAttached) {
                snapRight = savedSnapRight
                verticalFraction = savedVerticalFraction.coerceIn(0.08f, 0.85f)
                attach()
            }
            if (isAttached) {
                updateContent(surface, count, cap, band)
            }
        }
    }

    fun hide() {
        mainHandler.post {
            detach()
        }
    }

    private fun screenSizePx(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
        } else {
            val dm = context.resources.displayMetrics
            dm.widthPixels.coerceAtLeast(1) to dm.heightPixels.coerceAtLeast(1)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attach() {
        val isDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        val pillBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(20f)
            setColor(if (isDark) Color.parseColor("#E61C1F1D") else Color.parseColor("#F0FFFFFF"))
            setStroke(
                dp(1f).toInt().coerceAtLeast(1),
                if (isDark) Color.parseColor("#33FFFFFF") else Color.parseColor("#1F000000"),
            )
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillBg
            setPadding(dp(9f).toInt(), dp(6f).toInt(), dp(12f).toInt(), dp(6f).toInt())
            elevation = dp(6f)
        }

        val ring = RingIndicatorView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(18f).toInt(), dp(18f).toInt()).apply {
                marginEnd = dp(7f).toInt()
            }
        }
        val text = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(if (isDark) Color.parseColor("#F2F4F2") else Color.parseColor("#181C1A"))
            letterSpacing = 0.01f
        }

        container.addView(ring)
        container.addView(text)

        val (screenWInit, screenHInit) = screenSizePx()
        val marginPx = dp(10f).toInt()
        val initialY = (screenHInit * verticalFraction).toInt()
            .coerceIn(dp(48f).toInt(), (screenHInit - dp(120f).toInt()).coerceAtLeast(dp(48f).toInt()))

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (snapRight) {
                (screenWInit - dp(110f).toInt()).coerceAtLeast(marginPx)
            } else {
                marginPx
            }
            y = initialY
        }

        var downRawX = 0f
        var downRawY = 0f
        var initialX = 0
        var initialYOnDown = 0
        var moved = false

        container.setOnTouchListener { view, event ->
            val currentParams = layoutParams ?: return@setOnTouchListener false
            val (screenW, screenH) = screenSizePx()

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    initialX = currentParams.x
                    initialYOnDown = currentParams.y
                    moved = false
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (abs(dx) > dp(6f) || abs(dy) > dp(6f)) {
                        moved = true
                    }
                    val minTop = dp(36f).toInt()
                    val maxBottom = (screenH - view.height - dp(48f).toInt()).coerceAtLeast(minTop)
                    currentParams.x = (initialX + dx).coerceIn(0, (screenW - view.width).coerceAtLeast(0))
                    currentParams.y = (initialYOnDown + dy).coerceIn(minTop, maxBottom)
                    safeUpdateLayout(view, currentParams)
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        onTapOpenApp()
                    } else {
                        val centerX = currentParams.x + view.width / 2
                        snapRight = centerX >= screenW / 2
                        currentParams.x = if (snapRight) {
                            (screenW - view.width - marginPx).coerceAtLeast(marginPx)
                        } else {
                            marginPx
                        }
                        verticalFraction = (currentParams.y.toFloat() / screenH.coerceAtLeast(1))
                            .coerceIn(0.08f, 0.85f)
                        safeUpdateLayout(view, currentParams)
                        onPositionChanged(snapRight, verticalFraction)
                    }
                    true
                }

                else -> false
            }
        }

        try {
            windowManager.addView(container, params)
            rootView = container
            ringView = ring
            labelView = text
            layoutParams = params
            isAttached = true
            if (BuildConfig.DEBUG) Log.d("ScrollTrackerDbg", "pill attach ok")
            onOverlayStatusChanged("Attached", null)
        } catch (t: Throwable) {
            isAttached = false
            if (BuildConfig.DEBUG) Log.d("ScrollTrackerDbg", "pill attach err ${t.javaClass.simpleName}: ${t.message}")
            onOverlayStatusChanged(
                "Error",
                "${t.javaClass.simpleName}: ${t.message ?: "unknown"}",
            )
        }
    }

    private fun updateContent(
        surface: TrackedSurface,
        count: Int,
        cap: Int,
        band: HealthBand,
    ) {
        val label = labelView ?: return
        val ring = ringView ?: return

        val surfacePrefix = when (surface) {
            TrackedSurface.MAIN_FEED -> "Feed"
            TrackedSurface.REELS -> "Reels"
        }
        label.text = if (cap > 0) "$surfacePrefix $count/$cap" else "$surfacePrefix $count"

        val ringColor = when (band) {
            HealthBand.HEALTHY -> Color.parseColor("#2E8B63")
            HealthBand.CAUTION -> Color.parseColor("#D9822B")
            HealthBand.CRITICAL -> Color.parseColor("#C94A4A")
        }
        val trackColor = Color.argb(65, Color.red(ringColor), Color.green(ringColor), Color.blue(ringColor))
        val progress = when {
            cap > 0 -> (count.toFloat() / cap).coerceIn(0f, 1f)
            cap == 0 -> 1f
            else -> 0.25f
        }
        ring.setState(progress, ringColor, trackColor)

        // Ensure snapped to screen edge only when text width actually changes (prevents jitter).
        val view = rootView
        val params = layoutParams
        if (view != null && params != null && isAttached) {
            view.post {
                val p = layoutParams ?: return@post
                if (!isAttached) return@post
                val currentWidth = view.width
                if (currentWidth <= 0 || currentWidth == lastPositionedWidth) return@post
                lastPositionedWidth = currentWidth
                val (screenW, _) = screenSizePx()
                val marginPx = dp(10f).toInt()
                p.x = if (snapRight) {
                    (screenW - currentWidth - marginPx).coerceAtLeast(marginPx)
                } else {
                    marginPx
                }
                safeUpdateLayout(view, p)
            }
        }
    }

    private fun safeUpdateLayout(view: View, params: WindowManager.LayoutParams) {
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Throwable) {
            // View detached concurrently.
        }
    }

    private fun detach() {
        val view = rootView
        val wasAttached = isAttached
        if (view != null && wasAttached) {
            try {
                windowManager.removeViewImmediate(view)
            } catch (_: Throwable) {
                // Already detached.
            }
        }
        rootView = null
        ringView = null
        labelView = null
        layoutParams = null
        isAttached = false
        lastPositionedWidth = -1
        if (wasAttached) {
            if (BuildConfig.DEBUG) Log.d("ScrollTrackerDbg", "pill detach")
            onOverlayStatusChanged("Hidden", null)
        }
    }

    private fun dp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics)
}
