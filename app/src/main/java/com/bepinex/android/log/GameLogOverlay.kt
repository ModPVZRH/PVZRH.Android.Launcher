package com.bepinex.android.log

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.doOnDetach
import com.bepinex.android.BepInExPaths
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Floating FAB + log panel added directly to the game Activity's DecorView.
 * Only the view's own bounds intercept touches — game stays fully playable.
 */
object GameLogOverlay {

    private const val MAX_LOG_LINES = 400
    private var fab: View? = null
    private var panel: View? = null
    private var panelVisible = false
    private var pollJob: Job? = null

    fun show(activity: Activity, packageName: String, logFile: File? = null, showPanel: Boolean = false, showFab: Boolean = true) {
        val decorView = activity.window?.decorView as? ViewGroup ?: return
        val resolvedLogFile = logFile ?: BepInExPaths.getLogFile(packageName)

        // Remove old if any
        remove(decorView)

        val density = activity.resources.displayMetrics.density
        val margin = (12 * density).toInt()
        val fabSize = (44 * density).toInt()
        val panelWidth = (360 * density).toInt().coerceAtMost(
            (decorView.width - margin * 2).coerceAtLeast(fabSize)
        )
        val panelHeight = (280 * density).toInt().coerceAtMost(
            (decorView.height - margin * 2).coerceAtLeast(fabSize)
        )
        // --- FAB ---
        val fabIcon = android.widget.ImageView(activity).apply {
            val launcherResources = try {
                activity.createPackageContext(
                    "com.pvzrh.android.launcher",
                    android.content.Context.CONTEXT_IGNORE_SECURITY
                ).resources
            } catch (_: Exception) {
                activity.resources
            }
            val icon = android.graphics.BitmapFactory.decodeResource(
                launcherResources,
                com.bepinex.android.R.drawable.console_icon
            )
            setImageBitmap(icon)
            visibility = View.VISIBLE
            alpha = 1f
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            setPadding((5 * density).toInt(), (5 * density).toInt(),
                (5 * density).toInt(), (5 * density).toInt())
            contentDescription = "Open console log"
        }
        val fabView = FrameLayout(activity).apply {
            background = null
            addView(fabIcon, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            ))
            elevation = 0f
        }
        val fabParams = FrameLayout.LayoutParams(fabSize, fabSize).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            setMargins(margin, 0, 0, margin)
        }

        // --- Panel ---
        val panelBg = GradientDrawable().apply {
            cornerRadius = 16f * density
            setColor(LogColorizer.panelBackground)
            setStroke((1.2f * density).toInt(), LogColorizer.panelStroke)
        }
        val scrollView = ScrollView(activity).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
        }
        val logTextView = TextView(activity).apply {
            setTextColor(LogColorizer.muted)
            textSize = 10.5f
            typeface = Typeface.MONOSPACE
            setLineSpacing(0f, 1.15f)
            setPadding(
                (10 * density).toInt(),
                (8 * density).toInt(),
                (10 * density).toInt(),
                (10 * density).toInt()
            )
            setTextIsSelectable(true)
            text = "Waiting for logs…"
        }
        scrollView.addView(
            logTextView,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val accentBar = View(activity).apply {
            background = GradientDrawable().apply {
                cornerRadius = 2f * density
                setColor(LogColorizer.accent)
            }
            layoutParams = LinearLayout.LayoutParams(
                (3 * density).toInt(),
                (14 * density).toInt()
            ).apply {
                marginStart = (12 * density).toInt()
                marginEnd = (8 * density).toInt()
                gravity = Gravity.CENTER_VERTICAL
            }
        }
        val headerTitle = TextView(activity).apply {
            text = "BepInEx Log"
            setTextColor(LogColorizer.accent)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
        }
        val headerHint = TextView(activity).apply {
            text = "Drag to move"
            setTextColor(LogColorizer.muted)
            textSize = 10f
            includeFontPadding = false
        }
        val headerText = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
            addView(headerTitle)
            addView(
                headerHint,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (2 * density).toInt() }
            )
        }
        val minimizeBtn = TextView(activity).apply {
            text = "−"
            contentDescription = "Minimize log overlay"
            setTextColor(LogColorizer.text)
            textSize = 18f
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = null
            layoutParams = LinearLayout.LayoutParams(
                (30 * density).toInt(),
                (30 * density).toInt()
            ).apply {
                marginStart = (4 * density).toInt()
                marginEnd = (10 * density).toInt()
                gravity = Gravity.CENTER_VERTICAL
            }
        }
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(LogColorizer.headerBackground)
                cornerRadii = floatArrayOf(
                    16f * density, 16f * density,
                    16f * density, 16f * density,
                    0f, 0f, 0f, 0f
                )
            }
            addView(accentBar)
            addView(
                headerText,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            addView(minimizeBtn)
        }
        val divider = View(activity).apply {
            setBackgroundColor(LogColorizer.panelStroke)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (1 * density).toInt()
            )
        }
        val panelLayout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBg
            elevation = 16f * density
            clipToOutline = true
            addView(
                header,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
            addView(divider)
            addView(
                scrollView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
            )
        }

        val panelParams = FrameLayout.LayoutParams(panelWidth, panelHeight).apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setMargins(0, 0, margin, 0)
        }
        panelParams.width = panelWidth

        val panelContainer = FrameLayout(activity).apply {
            addView(panelLayout, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
            visibility = View.GONE
        }

        // Drag state for FAB
        var downX = 0f
        var downY = 0f
        var downFabX = 0f
        var downFabY = 0f
        var isDragging = false
        var downPanelX = 0f
        var downPanelY = 0f
        var isPanelDragging = false

        headerText.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    downPanelX = panelContainer.left.toFloat()
                    downPanelY = panelContainer.top.toFloat()
                    isPanelDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!isPanelDragging && (dx * dx + dy * dy) > 25 * density * density) {
                        isPanelDragging = true
                    }
                    if (isPanelDragging) {
                        val maxLeft = (decorView.width - panelWidth).coerceAtLeast(0)
                        val maxTop = (decorView.height - panelHeight).coerceAtLeast(0)
                        val updatedParams = panelContainer.layoutParams as FrameLayout.LayoutParams
                        updatedParams.gravity = Gravity.TOP or Gravity.START
                        updatedParams.leftMargin = (downPanelX + dx).toInt().coerceIn(0, maxLeft)
                        updatedParams.topMargin = (downPanelY + dy).toInt().coerceIn(0, maxTop)
                        panelContainer.layoutParams = updatedParams
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    isPanelDragging = false
                    true
                }
                else -> false
            }
        }

        fun jumpToBottom() {
            scrollView.post {
                val child = scrollView.getChildAt(0) ?: return@post
                val target = (child.bottom - scrollView.height).coerceAtLeast(0)
                scrollView.scrollTo(0, target)
            }
        }

        fabView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    downFabX = fabParams.leftMargin.toFloat()
                    downFabY = fabParams.bottomMargin.toFloat()
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!isDragging && (dx * dx + dy * dy) > 25 * density * density) {
                        isDragging = true
                    }
                    if (isDragging) {
                        // Move via margins
                        val newLeft = (downFabX + dx).toInt().coerceIn(0,
                            (decorView.width - fabSize).coerceAtLeast(0))
                        val newBottom = (downFabY - dy).toInt().coerceIn(0,
                            (decorView.height - fabSize).coerceAtLeast(0))
                        fabParams.leftMargin = newLeft
                        fabParams.bottomMargin = newBottom
                        fabParams.gravity = Gravity.BOTTOM or Gravity.START
                        fabView.layoutParams = fabParams
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!isDragging) {
                        panelVisible = !panelVisible
                        panelContainer.visibility = if (panelVisible) View.VISIBLE else View.GONE
                        if (panelVisible) jumpToBottom()
                    }
                    true
                }
                else -> false
            }
        }

        minimizeBtn.setOnClickListener {
            panelVisible = false
            panelContainer.visibility = View.GONE
        }

        // Add to DecorView
        decorView.addView(panelContainer, panelParams)
        if (showFab) {
            decorView.addView(fabView, fabParams)
            this.fab = fabView
        }
        this.panel = panelContainer

        // Show panel immediately if requested (e.g. from modpack log button)
        if (showPanel) {
            panelVisible = true
            panelContainer.visibility = View.VISIBLE
        }

        pollJob = CoroutineScope(Dispatchers.Main).launch {
            overlayLog(resolvedLogFile, MAX_LOG_LINES).collect { lines ->
                if (lines.isEmpty()) logTextView.text = "Waiting for logs…"
                else {
                    logTextView.setText(LogColorizer.spannable(lines), TextView.BufferType.SPANNABLE)
                    jumpToBottom()
                }
            }
        }
        panelContainer.doOnDetach {
            if (panel === it) {
                pollJob?.cancel()
                pollJob = null
                panel = null
                fab = null
            }
        }
    }

    fun remove(decorView: ViewGroup? = null) {
        pollJob?.cancel()
        pollJob = null
        panelVisible = false
        val attached = listOfNotNull(panel, fab)
        panel = null
        fab = null
        attached.forEach { dv ->
            (dv.parent as? ViewGroup)?.removeView(dv)
        }
    }
}
