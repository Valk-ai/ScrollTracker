package com.valkai.scrolltracker.service

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.valkai.scrolltracker.BuildConfig
import com.valkai.scrolltracker.domain.model.LockDecision
import com.valkai.scrolltracker.domain.model.LockReason
import com.valkai.scrolltracker.domain.model.TrackedSurface

/**
 * Full-screen Material You blocker overlay rendered via TYPE_ACCESSIBILITY_OVERLAY.
 * Intercepts all touches and scrolls with NO snooze or bypass action.
 * Updates text and ring in-place when already attached for the same surface to prevent flashing.
 */
class BlockerOverlayController(
    private val context: Context,
    private val windowManager: WindowManager,
    private val onLeaveInstagram: () -> Unit,
    private val onGoToDms: () -> Unit,
    private val onLeaveReels: () -> Unit,
    private val onOverlayStatusChanged: (status: String, error: String?) -> Unit = { _, _ -> },
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var rootView: FrameLayout? = null
    private var ringView: RingIndicatorView? = null
    private var headlineView: TextView? = null
    private var subtitleView: TextView? = null
    private var statsPillView: TextView? = null
    private var isAttached = false
    private var attachedSurface: TrackedSurface? = null

    @Volatile var isShowing: Boolean = false
        private set

    @Volatile var lockedSurface: TrackedSurface? = null
        private set

    fun show(
        surface: TrackedSurface,
        lockDecision: LockDecision,
        feedCount: Int,
        feedCap: Int,
        reelsCount: Int,
        reelsCap: Int,
        brainHealthPercent: Int,
    ) {
        isShowing = true
        lockedSurface = surface
        mainHandler.post {
            if (!isShowing) return@post
            if (isAttached && attachedSurface == surface) {
                updateContent(surface, lockDecision, feedCount, feedCap, reelsCount, reelsCap, brainHealthPercent)
            } else {
                detach()
                attach(surface, lockDecision, feedCount, feedCap, reelsCount, reelsCap, brainHealthPercent)
            }
        }
    }

    fun hide() {
        isShowing = false
        lockedSurface = null
        mainHandler.post {
            if (!isShowing) {
                detach()
            }
        }
    }

    private fun attach(
        surface: TrackedSurface,
        lockDecision: LockDecision,
        feedCount: Int,
        feedCap: Int,
        reelsCount: Int,
        reelsCap: Int,
        brainHealthPercent: Int,
    ) {
        val isDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        val scrimColor = if (isDark) Color.parseColor("#F5101412") else Color.parseColor("#F5F4F6F4")
        val cardBgColor = if (isDark) Color.parseColor("#1D221F") else Color.parseColor("#FFFFFF")
        val primaryText = if (isDark) Color.parseColor("#F1F4F1") else Color.parseColor("#181D1A")
        val secondaryText = if (isDark) Color.parseColor("#A5B1AA") else Color.parseColor("#54605A")
        val primaryBtnBg = if (isDark) Color.parseColor("#80D4B4") else Color.parseColor("#1A6B54")
        val primaryBtnText = if (isDark) Color.parseColor("#0D2B20") else Color.parseColor("#FFFFFF")
        val secondaryBtnBg = if (isDark) Color.parseColor("#2A322E") else Color.parseColor("#E6ECE8")

        val backdrop = FrameLayout(context).apply {
            setBackgroundColor(scrimColor)
            isClickable = true
            isFocusable = true
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                cornerRadius = dp(28f)
                setColor(cardBgColor)
                setStroke(
                    dp(1f).toInt().coerceAtLeast(1),
                    if (isDark) Color.parseColor("#2BFFFFFF") else Color.parseColor("#14000000"),
                )
            }
            setPadding(dp(28f).toInt(), dp(32f).toInt(), dp(28f).toInt(), dp(28f).toInt())
            elevation = dp(12f)
        }

        val ring = RingIndicatorView(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(64f).toInt(), dp(64f).toInt()).apply {
                bottomMargin = dp(20f).toInt()
            }
        }

        val headline = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(primaryText)
            gravity = Gravity.CENTER
        }

        val subtitle = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(secondaryText)
            gravity = Gravity.CENTER
            setLineSpacing(dp(3f), 1f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(10f).toInt()
                bottomMargin = dp(20f).toInt()
            }
        }

        val statsPill = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(primaryText)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = dp(14f)
                setColor(secondaryBtnBg)
            }
            setPadding(dp(14f).toInt(), dp(9f).toInt(), dp(14f).toInt(), dp(9f).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                bottomMargin = dp(24f).toInt()
            }
        }

        val leaveInstagramBtn = makeButton(
            label = "Leave Instagram",
            bgColor = primaryBtnBg,
            textColor = primaryBtnText,
            onClick = { onLeaveInstagram() },
        )

        val goToDmsBtn = makeButton(
            label = "Go to DMs",
            bgColor = secondaryBtnBg,
            textColor = primaryText,
            onClick = { onGoToDms() },
        ).apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(10f).toInt()
        }

        card.addView(ring)
        card.addView(headline)
        card.addView(subtitle)
        card.addView(statsPill)
        card.addView(leaveInstagramBtn)
        card.addView(goToDmsBtn)

        if (surface == TrackedSurface.REELS) {
            val leaveReelsBtn = makeButton(
                label = "Leave Reels",
                bgColor = Color.TRANSPARENT,
                textColor = secondaryText,
                onClick = { onLeaveReels() },
            ).apply {
                (layoutParams as LinearLayout.LayoutParams).topMargin = dp(6f).toInt()
            }
            card.addView(leaveReelsBtn)
        }

        val strictCaption = TextView(context).apply {
            text = "Strict mode active — no snooze available"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(secondaryText)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(14f).toInt()
            }
        }
        card.addView(strictCaption)

        val cardParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER,
        ).apply {
            marginStart = dp(24f).toInt()
            marginEnd = dp(24f).toInt()
        }
        backdrop.addView(card, cardParams)

        val windowParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )

        rootView = backdrop
        ringView = ring
        headlineView = headline
        subtitleView = subtitle
        statsPillView = statsPill
        updateContent(surface, lockDecision, feedCount, feedCap, reelsCount, reelsCap, brainHealthPercent)

        try {
            windowManager.addView(backdrop, windowParams)
            isAttached = true
            attachedSurface = surface
            if (BuildConfig.DEBUG) Log.d("ScrollTrackerDbg", "blocker attach surface=$surface")
            onOverlayStatusChanged("Blocker attached", null)
        } catch (t: Throwable) {
            rootView = null
            ringView = null
            headlineView = null
            subtitleView = null
            statsPillView = null
            isAttached = false
            attachedSurface = null
            if (BuildConfig.DEBUG) Log.d("ScrollTrackerDbg", "blocker attach err ${t.javaClass.simpleName}: ${t.message}")
            onOverlayStatusChanged(
                "Blocker error",
                "${t.javaClass.simpleName}: ${t.message ?: "unknown"}",
            )
        }
    }

    private fun updateContent(
        surface: TrackedSurface,
        lockDecision: LockDecision,
        feedCount: Int,
        feedCap: Int,
        reelsCount: Int,
        reelsCap: Int,
        brainHealthPercent: Int,
    ) {
        val accentRed = Color.parseColor("#C94A4A")
        ringView?.setState(
            progress = 1f - (brainHealthPercent / 100f).coerceIn(0f, 1f),
            ringColor = accentRed,
            trackColor = Color.argb(55, Color.red(accentRed), Color.green(accentRed), Color.blue(accentRed)),
        )
        headlineView?.text = when (surface) {
            TrackedSurface.MAIN_FEED -> "Main Feed locked"
            TrackedSurface.REELS -> "Reels locked"
        }
        subtitleView?.text = buildReasonMessage(lockDecision)

        val feedCapLabel = when {
            feedCap > 0 -> "$feedCount/$feedCap"
            feedCap == 0 -> "$feedCount (blocked)"
            else -> "$feedCount"
        }
        val reelsCapLabel = when {
            reelsCap > 0 -> "$reelsCount/$reelsCap"
            reelsCap == 0 -> "$reelsCount (blocked)"
            else -> "$reelsCount"
        }
        statsPillView?.text = "Feed $feedCapLabel  ·  Reels $reelsCapLabel  ·  Health $brainHealthPercent%"
    }

    private fun buildReasonMessage(decision: LockDecision): String = when (decision.reason) {
        LockReason.FOCUS_SCHEDULE -> {
            val name = decision.activeScheduleName?.takeIf { it.isNotBlank() } ?: "Focus window"
            val until = decision.unlockTimeLabel?.let { " until $it" }.orEmpty()
            "$name is active$until. Your DMs and Profile remain open."
        }

        LockReason.SESSION_COOLDOWN -> {
            val until = decision.unlockTimeLabel?.let { " Resets at $it." }.orEmpty()
            "You hit your per-session scroll cap. Take a breather.$until"
        }

        LockReason.DAILY_CAP -> {
            val unlock = decision.unlockTimeLabel
            if (unlock == "Blocked in Limits") {
                "This surface is set to always block in Limits."
            } else {
                val suffix = unlock?.let { " Unlocks at $it." }.orEmpty()
                "Daily limit reached.$suffix Your DMs and Profile remain available."
            }
        }

        null -> "This surface is currently locked."
    }

    private fun makeButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        onClick: View.OnClickListener,
    ): Button = Button(context).apply {
        text = label
        isAllCaps = false
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(textColor)
        stateListAnimator = null
        background = GradientDrawable().apply {
            cornerRadius = dp(16f)
            setColor(bgColor)
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            dp(50f).toInt(),
        )
        setOnClickListener(onClick)
    }

    private fun detach() {
        val view = rootView
        val wasAttached = isAttached
        val prevSurface = attachedSurface
        if (view != null && wasAttached) {
            if (BuildConfig.DEBUG) Log.d("ScrollTrackerDbg", "blocker detach surface=$prevSurface")
            try {
                windowManager.removeViewImmediate(view)
            } catch (_: Throwable) {
                // Already detached.
            }
        }
        rootView = null
        ringView = null
        headlineView = null
        subtitleView = null
        statsPillView = null
        isAttached = false
        attachedSurface = null
    }

    private fun dp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics)
}
