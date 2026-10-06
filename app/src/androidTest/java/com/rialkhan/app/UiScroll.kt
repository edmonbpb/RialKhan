package com.rialkhan.app

import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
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
        // 350px of travel instead of the default three-quarter window: a full swipe releases a fling
        // that runs to one end of the column or the other, and the two directions then alternate
        // between the extremes without ever stopping on the row in between.
        if (forward) swipeUp(startY = 1700f, endY = 1350f)
        else swipeDown(startY = 1350f, endY = 1700f)
    }
}
