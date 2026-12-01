package com.pokedaisy.app

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/**
 * A game being started (or switched, or closed) covers the game's screen with its name and a spinner until its first
 * frames are drawn (the user's call, 2026-11-29: a game's start froze the app with nothing moving). Plain views on
 * purpose: the platform's indeterminate spinner animates on the render thread, so it keeps turning while the UI thread
 * is busy loading the game, which a Compose cover can't.
 */
class GameStartCover(private val activity: Activity) {
    private val handler = Handler(Looper.getMainLooper())
    private var view: FrameLayout? = null
    private var label: TextView? = null
    private var shownAt = 0L
    private var firstFrames = -1L
    private var frames: () -> Long = { 0L }

    /** Shows the cover with [name] (null: no name line); it goes once [frameCount] has risen [FRAMES] past where it was
     * when first polled, or after [TIMEOUT_MS] at the most. */
    fun show(name: String?, frameCount: () -> Long) {
        val v = view ?: build().also { view = it }
        label?.text = name.orEmpty()
        label?.visibility = if (name.isNullOrBlank()) View.GONE else View.VISIBLE
        v.animate().cancel()
        v.alpha = 1f
        v.visibility = View.VISIBLE
        v.bringToFront()
        frames = frameCount
        firstFrames = -1L
        shownAt = SystemClock.uptimeMillis()
        handler.removeCallbacks(poll)
        handler.postDelayed(poll, POLL_MS)
    }

    /** Takes the cover away now (a game that failed to start, the activity leaving). */
    fun hide(fade: Boolean = true) {
        handler.removeCallbacks(poll)
        val v = view ?: return
        if (v.visibility != View.VISIBLE) return
        if (fade) v.animate().alpha(0f).setDuration(FADE_MS).withEndAction { v.visibility = View.GONE }.start()
        else v.visibility = View.GONE
    }

    val showing: Boolean get() = view?.visibility == View.VISIBLE

    private val poll = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            val f = runCatching { frames() }.getOrDefault(0L)
            if (firstFrames < 0 || f < firstFrames) firstFrames = f
            val running = f - firstFrames >= FRAMES && now - shownAt >= MIN_MS
            if (running || now - shownAt >= TIMEOUT_MS) hide() else handler.postDelayed(this, POLL_MS)
        }
    }

    private fun build(): FrameLayout {
        val density = activity.resources.displayMetrics.density
        val cover = FrameLayout(activity).apply {
            setBackgroundColor(Color.argb(0xF0, 0x0E, 0x12, 0x1C))
            isClickable = true // taps don't reach the game meanwhile
            isFocusable = false
        }
        val column = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val spinner = ProgressBar(activity, null, android.R.attr.progressBarStyleLarge).apply {
            isIndeterminate = true
            indeterminateTintList = ColorStateList.valueOf(Color.rgb(0x6F, 0x9B, 0xFF))
        }
        column.addView(spinner, LinearLayout.LayoutParams((56 * density).toInt(), (56 * density).toInt()))
        label = TextView(activity).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding((24 * density).toInt(), (16 * density).toInt(), (24 * density).toInt(), 0)
        }
        column.addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        cover.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        (activity.window.decorView as ViewGroup).addView(cover, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        return cover
    }

    private companion object {
        const val POLL_MS = 120L
        /** Frames the game must draw before the cover goes (past the first, which may be a blank one). */
        const val FRAMES = 12L
        const val MIN_MS = 350L
        const val FADE_MS = 220L
        const val TIMEOUT_MS = 30_000L
    }
}
