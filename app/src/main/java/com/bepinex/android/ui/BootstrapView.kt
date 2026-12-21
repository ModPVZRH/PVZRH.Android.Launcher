package com.bepinex.android.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.bepinex.android.R
import java.text.NumberFormat
import kotlin.math.roundToInt

/** The game process can draw its first frame without starting Compose. */
internal class BootstrapView(context: Context, attrs: AttributeSet) : ScrollView(context, attrs) {
    private val percentFormat = NumberFormat.getPercentInstance(resources.configuration.locales[0])
    private val content by lazy { findViewById<LinearLayout>(R.id.launchContent) }
    private val gameIcon by lazy { findViewById<ImageView>(R.id.launchGameIcon) }
    private val info by lazy { findViewById<View>(R.id.launchInfo) }
    private val step by lazy { findViewById<TextView>(R.id.tvStep) }
    private val detail by lazy { findViewById<TextView>(R.id.tvDetail) }
    private val percent by lazy { findViewById<TextView>(R.id.launchPercent) }
    private val bar by lazy { findViewById<ProgressBar>(R.id.progressBar) }

    override fun onFinishInflate() {
        super.onFinishInflate()
        ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            insets
        }
    }

    // This Activity handles rotation itself. Reflow the same views, keeping the current progress.
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val density = resources.displayMetrics.density
        val availableWidth = (MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight -
            content.paddingLeft - content.paddingRight).coerceAtLeast(0)
        val availableHeight = (MeasureSpec.getSize(heightMeasureSpec) - paddingTop - paddingBottom -
            content.paddingTop - content.paddingBottom).coerceAtLeast(0)
        val wide = availableWidth >= 344 * density && availableWidth > availableHeight
        val gap = when {
            !wide -> 24
            availableWidth < 460 * density -> 16
            else -> 48
        }.times(density).roundToInt()
        // Keep at least 240 dp for the status and percentage on short landscape windows.
        val size = if (wide) {
            minOf(availableWidth * .32f, availableHeight * .8f, availableWidth - gap - 240 * density)
        } else {
            minOf(availableWidth * .64f, availableHeight * .32f)
        }
        val edge = minOf(size, 120 * density).roundToInt()

        content.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        gameIcon.layoutParams.width = edge
        gameIcon.layoutParams.height = edge
        (info.layoutParams as LinearLayout.LayoutParams).apply {
            width = minOf((384 * density).roundToInt(), if (wide) availableWidth - edge - gap else availableWidth)
            marginStart = if (wide) gap else 0
            resolveLayoutDirection(this@BootstrapView.layoutDirection)
            topMargin = if (wide) 0 else gap
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    fun setGameIcon(icon: Drawable?) {
        gameIcon.setImageDrawable(icon)
    }

    fun setModpack(name: String?) {
        findViewById<TextView>(R.id.launchMode).text = if (name.isNullOrBlank()) {
            context.getString(R.string.modpack_vanilla)
        } else {
            context.getString(R.string.bootstrap_modpack, name)
        }
    }

    fun showProgress(stage: String, description: String, progress: Int) {
        if (step.text != stage) step.text = stage
        if (detail.text != description) detail.text = description
        if (bar.progress != progress || percent.text.isEmpty()) {
            percent.text = percentFormat.format(progress / 100.0)
            bar.setProgress(progress, isLaidOut && ValueAnimator.areAnimatorsEnabled())
        }
    }
}
