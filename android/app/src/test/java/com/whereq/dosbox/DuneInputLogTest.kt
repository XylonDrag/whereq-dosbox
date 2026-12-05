package com.whereq.dosbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The on-screen input log (1.0.0.5, diagnostic), on the JVM.
 *
 * Only the pure parts are tested here — the formatters, the ring buffer
 * and the hit-test description. `install` and the view walk need a real
 * Activity and are verified by the build + the phone test.
 *
 * The buffer is shared state on the singleton, so the ring test does not
 * assume it starts empty: it asserts on the last six lines only.
 */
class DuneInputLogTest {

    @Test
    fun keyFormat() {
        assertEquals(
            "KEY esc(41) down ok=true",
            DuneInputLog.formatKey("esc", 41, true, true),
        )
        assertEquals(
            "KEY esc(41) up ok=false",
            DuneInputLog.formatKey("esc", 41, false, false),
        )
    }

    @Test
    fun padFormat() {
        assertEquals(
            "PAD HUNT h down ok=true",
            DuneInputLog.formatPad("HUNT", "h", true, true),
        )
        assertEquals(
            "PAD RCLICK up ok=false",
            DuneInputLog.formatRclick(false, false),
        )
    }

    @Test
    fun touchFormat() {
        assertEquals(
            "TOUCH down (512,380) -> SDLSurface handled=true",
            DuneInputLog.formatTouch(512f, 380f, "SDLSurface", true),
        )
        assertEquals(
            "TOUCH down (100,700) -> Button(HUNT) handled=true",
            DuneInputLog.formatTouch(100f, 700f, "Button(HUNT)", true),
        )
    }

    @Test
    fun layoutFormat() {
        assertEquals(
            "KB layout=BAR padMargin=48dp",
            DuneInputLog.formatLayout(true, 48),
        )
        assertEquals(
            "KB layout=PADS/COLUMNS padMargin=0dp",
            DuneInputLog.formatLayout(false, 0),
        )
    }

    @Test
    fun ringKeepsLastSixLines() {
        // Eight uniquely-prefixed lines: only the last six may survive.
        val lines = (1..8).map { "ring-$it" }
        for (line in lines) DuneInputLog.log(line)
        val tail = DuneInputLog.snapshot().takeLast(DuneInputLog.MAX_LINES)
        assertEquals(DuneInputLog.MAX_LINES, tail.size)
        // Each stored line carries a "+Ns " stamp in front of the text.
        assertTrue(tail.all { it.matches(Regex("\\+\\d+s ring-\\d+")) })
        assertEquals(
            listOf("ring-3", "ring-4", "ring-5", "ring-6", "ring-7", "ring-8"),
            tail.map { it.substringAfter(' ') },
        )
    }

    @Test
    fun describeHitPicksDeepestContainingView() {
        // Parents before children, earlier siblings before later ones —
        // the last rectangle containing the point is the view on top.
        val rects = listOf(
            DuneInputLog.HitRect("DecorView", 0, 0, 1280, 800),
            DuneInputLog.HitRect("DuneRtsOverlay", 0, 0, 1280, 800),
            DuneInputLog.HitRect("LinearLayout", 0, 680, 1280, 800),
            DuneInputLog.HitRect("Button(HUNT)", 100, 680, 300, 720),
            DuneInputLog.HitRect("Button(ATTACK)", 300, 680, 500, 720),
        )
        assertEquals("Button(HUNT)", DuneInputLog.describeHit(rects, 150f, 700f))
        assertEquals("Button(ATTACK)", DuneInputLog.describeHit(rects, 400f, 700f))
        // Between the buttons: the row, not a button.
        assertEquals("LinearLayout", DuneInputLog.describeHit(rects, 150f, 760f))
        // Above the pad: the overlay itself.
        assertEquals("DuneRtsOverlay", DuneInputLog.describeHit(rects, 640f, 400f))
        // Outside every rectangle: empty.
        assertEquals("empty", DuneInputLog.describeHit(rects, 2000f, 2000f))
    }

    @Test
    fun hitRectEdges() {
        val rect = DuneInputLog.HitRect("Button(Esc)", 10, 20, 110, 60)
        assertTrue(rect.contains(10f, 20f))
        assertTrue(rect.contains(109f, 59f))
        // Right/bottom edges are exclusive.
        assertTrue(!rect.contains(110f, 20f))
        assertTrue(!rect.contains(10f, 60f))
    }
}
