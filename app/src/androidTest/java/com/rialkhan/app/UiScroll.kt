package com.rialkhan.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertTrue

/**
 * A scroll step small enough not to fling past the row.
 *
 * `swipeUp()` drags 75% of the window and releases with real velocity: on the convert screen that one
 * fling travelled the whole 7138px column and stopped at the bottom, so the keypad was above the
 * viewport before the next check could see it. A slow half-screen drag moves the page a predictable
 * distance and lets the loop stop on the row it wants. The gesture is delivered to the scrollable
 * node itself — the dump on the phone showed a swipe aimed at the window root leaving
 * `VerticalScrollAxisRange.value` at 0.0.
 */
internal fun ComposeTestRule.scrollStep(forward: Boolean) {
    val target = onAllNodes(hasScrollAction())
    assertTrue("no scrollable container is on screen", target.fetchSemanticsNodes().isNotEmpty())
    target[0].performTouchInput {
        // 400px of travel in eight small moves instead of one three-quarter-window swipe: a full swipe
        // releases a fling that runs to one end of the column or the other, and the two directions then
        // alternate between the extremes without ever stopping on the row in between.
        //
        // B-67, measured 2026-10-13 on emulator-5554 — the X matters as much as the travel, and
        // `swipeUp(startY=, endY=)` cannot name an X at all: it drags at the node's centre, which on the
        // manual tab is the keypad. Six centre-column swipes moved the page exactly nothing (13 labelled
        // nodes before, 13 after, each at the same y), while one swipe at x=250 moved it at once and
        // three more brought the note field to [616,1329][972,1404] and the save button to
        // [331,1535][665,1610]. Every clickable measured on that tab starts at x=60 or further right
        // (chips at [107,308][409,464] and neighbours, keypad rows at [60,1257][1020,1452] and
        // [60,1488][1020,1656]), so a drag beginning at the centre is taken by a key and the scroll
        // column never sees it. The step is therefore written as an explicit pointer path down the left
        // margin, in small moves so no fling is released.
        val edge = 30f
        var y = if (forward) 1400f else 1000f
        down(Offset(edge, y))
        repeat(8) {
            y += if (forward) -50f else 50f
            moveTo(Offset(edge, y))
        }
        up()
    }
}

/**
 * Bounds of the app's own window for on-screen checks, even when a second Compose root is open.
 *
 * `onRoot()` refuses a layout with more than one root (a dialog or a popup during a measurement).
 * The window under test is the largest root; an overlay dialog is the smaller one.
 */
internal fun ComposeTestRule.viewportBounds(): Rect =
    onAllNodes(isRoot()).fetchSemanticsNodes()
        .maxByOrNull { it.boundsInRoot.width * it.boundsInRoot.height }
        ?.boundsInRoot
        ?: error("no Compose root on screen")
