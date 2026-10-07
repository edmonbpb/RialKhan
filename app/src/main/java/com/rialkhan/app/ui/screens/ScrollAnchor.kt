package com.rialkhan.app.ui.screens

//
// T-26 — the two rules that pin the manual-converter scroll anchor, kept apart from Compose.
//
// The fix in the register lives inside [ManualInputScreen]'s body, where no JVM test can reach it: a
// test could read the composable but never run it. These two functions hold the arithmetic, and only
// the arithmetic, so the rules are exercised by ScrollAnchorTest by value instead of being trusted by
// inspection. The screen still owns the state: the remembered height, the pending shift and the
// scroll state itself all stay in the screen body, and nothing here remembers anything.
//

/**
 * RULE A — what one re-measurement of the result cluster contributes to the pending shift.
 *
 * @param previousHeight the height recorded at the last measurement, or a negative sentinel when the
 *   cluster has not been measured yet.
 * @param height the height just measured.
 *
 * The first measurement must contribute nothing: there is no earlier height to difference against,
 * and inventing one would move the offset before the user has seen anything. Only a real growth or
 * shrink yields its signed difference, which the caller adds to the pending shift.
 *
 * The `height != previousHeight` clause is not observable: when the two heights are equal the
 * difference is already 0. Deleting it was measured on 2026-10-08 (docs/reports/raw/t26-06-mutant-drop-
 * inequality.txt) and reddened no test at all, so it is kept only to state intent for the next reader —
 * no test pins it, and none can.
 *
 * @return the signed height difference to accumulate, or 0 when there is nothing to accumulate.
 */
internal fun scrollAnchorShift(previousHeight: Int, height: Int): Int =
    if (previousHeight >= 0 && height != previousHeight) height - previousHeight else 0

/**
 * RULE B — where the scroll offset lands once a pending shift is consumed.
 *
 * @param current the offset before the move.
 * @param shift the pending shift accumulated by [scrollAnchorShift].
 * @param maxValue the scrollable ceiling of the content.
 *
 * At the top the rule is deliberately skipped: there is nothing above the viewport to compensate for,
 * so the offset stays exactly where it is and pushing down there would be a jump of its own. That
 * skip is the point of the row, not an aside. Below the top the offset moves by [shift] and is then
 * clamped to `0..maxValue`, so neither a negative shift above the content nor a positive one past
 * the end can leave a gap.
 *
 * @return the offset to animate to.
 */
internal fun anchoredScrollOffset(current: Int, shift: Int, maxValue: Int): Int =
    if (current > 0) (current + shift).coerceIn(0, maxValue) else current
