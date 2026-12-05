package com.whereq.dosbox

import android.content.Context
import android.graphics.Color
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * The Dune II RTS touch controls: one on-screen button per unit order.
 *
 * The same 12 buttons (same keys, same two-row layout) as the phone-test
 * RetroArch overlay (`phone_test/dune2_overlay.cfg`): row 1 is the combat
 * orders, row 2 the specialist orders. The keys are shared the way the game
 * shares them (H = Hunt for a sandworm, Harvest for a harvester; R =
 * Retreat / Return; D = Deploy / Destruct; S = Stop / Sabotage) — the
 * keypress is matched against the four buttons the *selected* unit shows, so
 * the overlay sends the plain key and lets the game disambiguate.
 *
 * Buttons send keys through [DosboxNative.nativePushKey], exactly like
 * [VirtualKeyboardView]: a press on touch-down, a release on touch-up, with
 * the scancodes cached. A tap on the DOS picture itself still reaches the
 * emulator as a left click (SDL turns the touch into a mouse event); the
 * dedicated **R-CLICK** button sends a real right-click, which Dune II uses
 * to deselect / cancel orders.
 *
 * The buttons are semi-transparent and sit across the bottom of a landscape
 * screen, out of the top ~2/3 where the map and sidebar live — the same
 * placement as the RetroArch overlay. Exact placement is a phone-test tuning
 * item. The whole pad can be hidden with the RTS toggle (top right); the
 * choice is remembered per game folder by the activity.
 */
class DuneRtsOverlay(context: Context) : FrameLayout(context) {

    /** One order button: label, key name for [DosboxNative]. */
    private data class Order(val label: String, val key: String)

    companion object {
        private const val TAG = "whereq-dosbox"

        /** Row 1: combat orders. */
        private val ROW1 = listOf(
            Order("ATTACK", "a"),
            Order("MOVE", "m"),
            Order("GUARD", "g"),
            Order("RETREAT", "r"),
            Order("HUNT", "h"),
            Order("STOP", "s"),
        )

        /** Row 2: specialist orders. */
        private val ROW2 = listOf(
            Order("HARVEST", "h"),
            Order("RETURN", "r"),
            Order("SABOTAGE", "s"),
            Order("DEPLOY", "d"),
            Order("DESTRUCT", "d"),
            Order("CANCEL", "c"),
        )

        /** Button height (dp): touchable, but shallow so the map stays visible. */
        private const val ROW_HEIGHT_DP = 40
        private const val RCLICK_HEIGHT_DP = 36
        private const val BUTTON_TEXT_SP = 11f

        /** Semi-transparent dark, so the game shows through (as the overlay does). */
        private val BUTTON_BG = 0x8C10202E.toInt()
        private val TOGGLE_BG = 0xB310202E.toInt()

        /**
         * Bottom clearance for the pad in the keyboard's bar layout: the
         * bar is ~42dp tall (30dp keys + padding — see
         * `VirtualKeyboardView.DP_TOOL_KEY_HEIGHT`), plus a gap, so the pad
         * never covers Esc / Enter / Space / the arrows.
         */
        const val BAR_CLEARANCE_DP = 48
    }

    /** The button pad (rows + R-CLICK); hidden as a whole by the toggle. */
    private val pad = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        // 1.0.0.5: the pad container itself must never swallow a touch over
        // the DOS picture — only the buttons inside it are clickable, so a
        // tap between/around them falls through to the SDL surface below.
        isClickable = false
        isFocusable = false
    }

    /** Scancodes of the keys currently held down, so they can be released. */
    private val downScancodes = HashSet<Int>()

    /** Cached scancodes, like [VirtualKeyboardView]. */
    private val scancodes = HashMap<String, Int>()

    /** The pad's layout params, so its bottom margin can be moved later. */
    private var padParams: LayoutParams? = null

    /** Called when the player toggles the pad, with the new visibility. */
    var onToggle: ((Boolean) -> Unit)? = null

    init {
        // 1.0.0.5: the overlay root itself must never swallow a touch over
        // the DOS picture — only the buttons inside it are clickable, so a
        // tap on the empty part falls through to the SDL surface below and
        // becomes a DOS mouse click (the keyboard relies on the same rule).
        isClickable = false
        isFocusable = false

        // The toggle sits top-right and is always reachable while the Dune
        // game is running; the pad itself is anchored to the bottom.
        val toggle = Button(context).apply {
            text = "RTS"
            setTextColor(Color.WHITE)
            setBackgroundColor(TOGGLE_BG)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setOnClickListener { setPadVisible(pad.visibility != VISIBLE) }
        }
        val toggleParams = LayoutParams(
            LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = dp(8)
            rightMargin = dp(8)
        }
        addView(toggle, toggleParams)

        // R-CLICK: its own short row, right-aligned above the order rows.
        val rclickRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val rclick = makeKeyButton("R-CLICK") { pressed ->
            // 1.0.0.5: on-screen log, so a dead R-CLICK shows up as
            // "PAD RCLICK down ok=false" instead of silently doing nothing.
            val ok = DosboxNative.nativePushMouseButton(DosboxNative.SDL_BUTTON_RIGHT, pressed)
            DuneInputLog.log(DuneInputLog.formatRclick(pressed, ok))
            if (!ok) {
                Log.w(TAG, "could not push right mouse button")
            }
        }
        rclickRow.addView(
            rclick,
            LinearLayout.LayoutParams(dp(84), dp(RCLICK_HEIGHT_DP)).apply {
                rightMargin = dp(4)
                bottomMargin = dp(4)
            }
        )
        pad.addView(rclickRow)

        // Two rows of six order buttons, each row sharing the width evenly.
        for (row in listOf(ROW1, ROW2)) {
            val rowView = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            for (order in row) {
                val button = makeKeyButton(order.label) { pressed ->
                    push(order.label, order.key, pressed)
                }
                val params = LinearLayout.LayoutParams(
                    0, dp(ROW_HEIGHT_DP), 1f
                ).apply {
                    leftMargin = dp(2)
                    rightMargin = dp(2)
                }
                rowView.addView(button, params)
            }
            pad.addView(
                rowView,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(2) }
            )
        }

        val padParams = LayoutParams(
            LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT
        ).apply { gravity = Gravity.BOTTOM }
        addView(pad, padParams)
        this.padParams = padParams
    }

    /**
     * Lifts the pad above the keyboard's bottom control bar.
     *
     * In the bar layout (portrait / narrow) the keyboard's control strip —
     * Esc, Tab, Enter, Space, the arrows, RMB — sits at the very bottom of
     * the screen, exactly where the pad anchors itself. The pad is added
     * after the keyboard, so its order buttons land on top of those keys
     * and the keys underneath never receive a touch: a tap on "Esc" hits
     * the pad's bottom row instead, and at the intro that order key does
     * nothing — which is why the intro could not be dismissed in portrait
     * in 1.0.0.3. The pad must clear the bar: [marginDp] is the bar's
     * height plus a gap. In the pads/columns layouts the keys live on the
     * sides and the margin stays 0.
     */
    fun setPadBottomMargin(marginDp: Int) {
        val params = padParams ?: return
        val marginPx = dp(marginDp)
        if (params.bottomMargin == marginPx) return
        params.bottomMargin = marginPx
        pad.layoutParams = params
    }

    /** Shows or hides the button pad (the toggle stays). */
    fun setPadVisible(visible: Boolean) {
        pad.visibility = if (visible) VISIBLE else GONE
        if (!visible) releaseAll()
        onToggle?.invoke(visible)
    }

    /** @return true when the button pad is shown. */
    fun isPadVisible(): Boolean = pad.visibility == VISIBLE

    /**
     * One order button: a press on touch-down, a release on touch-up (or when
     * the touch is cancelled), so a key can never stick down.
     */
    private fun makeKeyButton(label: String, send: (Boolean) -> Unit): Button {
        val button = Button(context).apply {
            text = label
            setTextColor(Color.WHITE)
            setBackgroundColor(BUTTON_BG)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, BUTTON_TEXT_SP)
            isClickable = true
            isFocusable = false
            setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        send(true)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        send(false)
                        true
                    }
                    else -> false
                }
            }
        }
        return button
    }

    /** Pushes a key press or release into DOSBox (mirrors VirtualKeyboardView). */
    private fun push(label: String, keyName: String, pressed: Boolean) {
        val scancode = scancodeOf(keyName)
        if (scancode == 0) {
            Log.w(TAG, "ignoring unknown key $keyName")
            DuneInputLog.log("PAD $label $keyName ? scancode=0")
            return
        }
        // 1.0.0.5: on-screen log, so a dead pad button shows up as
        // "PAD HUNT h down ok=false" instead of silently doing nothing.
        val ok = DosboxNative.nativePushKey(scancode, pressed)
        DuneInputLog.log(DuneInputLog.formatPad(label, keyName, pressed, ok))
        if (!ok) {
            Log.w(TAG, "could not push " + keyName + (if (pressed) " down" else " up"))
            return
        }
        if (pressed) downScancodes.add(scancode) else downScancodes.remove(scancode)
    }

    private fun scancodeOf(keyName: String): Int =
        scancodes.getOrPut(keyName) { DosboxNative.nativeScancodeFromName(keyName) }

    /** Releases every key still held, e.g. when the pad is hidden. */
    private fun releaseAll() {
        for (scancode in downScancodes.toList()) {
            DosboxNative.nativePushKey(scancode, false)
        }
        downScancodes.clear()
    }

    override fun onDetachedFromWindow() {
        releaseAll()
        super.onDetachedFromWindow()
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics
        ).toInt()
}
