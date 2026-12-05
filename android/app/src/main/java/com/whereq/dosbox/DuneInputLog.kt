package com.whereq.dosbox

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView

/**
 * The on-screen input log (1.0.0.5, diagnostic).
 *
 * 1.0.0.4 fixed the portrait pad-over-bar overlap, but Jesse reports the
 * controls STILL do nothing on 1.0.0.4 — in landscape, where the keyboard
 * is side pads and the pad-lift fix never applied. The JNI key path and
 * the touch path were both verified end to end on disk with no defect
 * found, so the failure is somewhere the code reading cannot see: which
 * view eats the touch, whether SDL is up when the key is pushed, or
 * whether the game is in a state that ignores input. This log makes the
 * answer visible on the phone itself: every touch-down shows which view
 * it landed on and whether anything consumed it, and every key/pad push
 * shows the scancode and whether SDL queued it.
 *
 * The log is a small yellow-on-black strip at the top of the screen, last
 * six lines. It is added after the keyboard and the RTS pad, so it is
 * drawn on top of them — and it is explicitly not clickable and not
 * focusable, so a tap on it falls through to the views below exactly as
 * if it were not there. It never writes a file and never leaves the
 * device; a screenshot of it is the whole report.
 *
 * The formatters and the ring buffer are pure Kotlin and JVM-tested
 * (`DuneInputLogTest`); only `install` and the view walk need Android.
 */
object DuneInputLog {

    /** How many lines stay on screen. */
    const val MAX_LINES = 6

    /** One rectangle in the hit-test walk: the view's name and screen rect. */
    data class HitRect(
        val name: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
    ) {
        fun contains(x: Float, y: Float): Boolean =
            x >= left && x < right && y >= top && y < bottom
    }

    private val lines = ArrayDeque<String>()
    private var startMs = 0L
    private var view: TextView? = null

    /**
     * One keyboard key push: the key name, its SDL scancode, press/release,
     * and whether SDL queued the event (`ok=false` means SDL video is not
     * up yet — the event was dropped before it reached the mapper).
     */
    fun formatKey(keyName: String, scancode: Int, pressed: Boolean, ok: Boolean): String =
        "KEY $keyName($scancode) ${if (pressed) "down" else "up"} ok=$ok"

    /** One RTS pad order push, same shape as [formatKey]. */
    fun formatPad(label: String, keyName: String, pressed: Boolean, ok: Boolean): String =
        "PAD $label $keyName ${if (pressed) "down" else "up"} ok=$ok"

    /** One R-CLICK push, same shape as [formatKey]. */
    fun formatRclick(pressed: Boolean, ok: Boolean): String =
        "PAD RCLICK ${if (pressed) "down" else "up"} ok=$ok"

    /**
     * One touch-down: where it landed, the deepest view under the finger,
     * and whether anything in the hierarchy consumed it (`handled=false`
     * on the DOS picture means the tap never reached SDL at all).
     */
    fun formatTouch(x: Float, y: Float, hit: String, handled: Boolean): String =
        "TOUCH down (${x.toInt()},${y.toInt()}) -> $hit handled=$handled"

    /** One keyboard layout rebuild: which layout, and the pad clearance. */
    fun formatLayout(isBar: Boolean, padMarginDp: Int): String =
        "KB layout=${if (isBar) "BAR" else "PADS/COLUMNS"} padMargin=${padMarginDp}dp"

    /**
     * The deepest (last) rectangle containing the point: the walk appends
     * parents before children and earlier siblings before later ones, so
     * the last match is the view on top at that point. "empty" when no
     * rectangle contains it.
     */
    fun describeHit(rects: List<HitRect>, x: Float, y: Float): String {
        for (i in rects.indices.reversed()) {
            if (rects[i].contains(x, y)) return rects[i].name
        }
        return "empty"
    }

    /** Appends a line (oldest drops off past [MAX_LINES]) and repaints. */
    @Synchronized
    fun log(line: String) {
        val now = System.currentTimeMillis()
        if (startMs == 0L) startMs = now
        lines.addLast("+${(now - startMs) / 1000}s $line")
        while (lines.size > MAX_LINES) lines.removeFirst()
        val text = lines.joinToString("\n")
        // Post: log() is called from touch/key handlers on the UI thread
        // and from Play, but never assume it — a post is safe either way,
        // and a detached view simply never runs it.
        view?.post { view?.text = text }
    }

    /** @return a copy of the lines currently held, oldest first. */
    @Synchronized
    fun snapshot(): List<String> = lines.toList()

    /** True when [v] is the log's own TextView (it never consumes a touch). */
    fun isLogView(v: View): Boolean = v === view

    /**
     * Walks the view hierarchy under [root] and names the deepest visible
     * view at the screen point ([x], [y]). The log's own TextView is
     * skipped — it is on top of everything and would win every touch,
     * while in reality it never consumes one.
     */
    fun describeHitAt(root: View, x: Float, y: Float): String {
        val rects = ArrayList<HitRect>()
        collectHits(root, rects)
        return describeHit(rects, x, y)
    }

    private fun collectHits(v: View, out: MutableList<HitRect>) {
        if (v === view) return
        if (v.visibility != View.VISIBLE) return
        val loc = IntArray(2)
        v.getLocationOnScreen(loc)
        out.add(
            HitRect(
                describeView(v),
                loc[0], loc[1],
                loc[0] + v.width, loc[1] + v.height,
            )
        )
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) collectHits(v.getChildAt(i), out)
        }
    }

    private fun describeView(v: View): String {
        val name = v.javaClass.simpleName
        val text = (v as? TextView)?.text?.toString()?.trim()?.take(12)
        return if (text.isNullOrEmpty()) name else "$name($text)"
    }

    /**
     * Puts the log strip on top of everything (call after the keyboard and
     * the RTS pad are installed) and writes the first line, so Jesse can
     * see the log is live before he taps anything.
     */
    fun install(activity: Activity) {
        if (view != null) return
        val metrics = activity.resources.displayMetrics
        fun dp(value: Int): Int =
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value.toFloat(),
                metrics,
            ).toInt()
        val tv = TextView(activity).apply {
            setBackgroundColor(0xB0000000.toInt())
            setTextColor(Color.YELLOW)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.MONOSPACE
            setPadding(dp(6), dp(4), dp(6), dp(4))
            maxLines = MAX_LINES
            gravity = Gravity.TOP or Gravity.START
            // The log must never eat a touch: a tap on it falls through to
            // the keyboard / pad / SDL surface below, exactly as if the log
            // were not there. (A non-clickable view with no touch listener
            // returns false from dispatchTouchEvent, so its parent tries the
            // next child.)
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val lp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            gravity = Gravity.TOP
            topMargin = dp(4)
        }
        activity.addContentView(tv, lp)
        view = tv
        log("LOG on — tap a key / the picture")
    }
}
