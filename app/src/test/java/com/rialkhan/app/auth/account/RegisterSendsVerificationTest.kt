package com.rialkhan.app.auth.account

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The registration must mail the verification link itself, not leave the pending screen's promise to
 * the resend button.
 *
 * THE HOLLOW-TEST RISK, and why this test isolates `register`'s body: `sendVerification()` in the SAME
 * source file also calls `sendEmailVerification()`. A naive whole-file `contains` check would stay green
 * even if `register` lost its own call and only `sendVerification` kept one — so the search here is
 * scoped to the body of `register` alone, cut by its signature and brace-matched. The failure message
 * names the function that was searched, so a red run cannot be misread as a different function's miss.
 *
 * The defect this pins, measured on the owner's handset on 2026-11-06: on a FIRST registration no
 * verification mail arrived, and the first mail came only after the resend button was tapped, although
 * `AccountStrings.VERIFY_BODY_FA` (drawn by `VerifyPendingScreen`) said the link had been sent. Before
 * the fix `register` never called `sendEmailVerification()`; the only call site in the whole app was
 * `sendVerification()`. Witness: `docs/reports/raw/verified-email-lane-on-handset-2026-11-06.txt`.
 *
 * No Persian is typed in this file: this is a structural read of production source, and the wording
 * rule is not what is under test here.
 */
class RegisterSendsVerificationTest {

    /**
     * The one assertion the fix exists for: a `sendEmailVerification` call lives INSIDE `register`.
     * Scoped to the body, so removing `register`'s call while `sendVerification` keeps one turns this
     * red instead of staying green on a whole-file search.
     */
    @Test
    fun registerSendsTheVerificationMailItself() {
        val body = bodyOf("fun register(")

        assertTrue(
            "fun register( ... ) must call sendEmailVerification() in its own body: on a first " +
                "registration the pending screen says the link was sent, and without this call that " +
                "sentence is false until the resend button is tapped. Searched the body of: " +
                "fun register( ... ); body was:\n$body",
            body.contains("sendEmailVerification"),
        )
    }

    /**
     * The isolation cannot be faked by deleting the other function. `sendVerification()` is the recovery
     * path the pending screen's resend button reaches, so it must STILL carry its own call — the proof
     * that the file holds two call sites and that the check above is genuinely scoped to one of them.
     */
    @Test
    fun theResendPathStillSendsTooSoTheIsolationIsReal() {
        val file = gatewaySource().readText()
        val body = bodyOf("fun sendVerification(")

        assertTrue(
            "fun sendVerification( ... ) must still call sendEmailVerification(), so the test above " +
                "sits beside a second call site rather than over a file that only ever had one. " +
                "Searched the body of: fun sendVerification( ... ); body was:\n$body",
            body.contains("sendEmailVerification"),
        )
        assertTrue(
            "the file must still declare sendVerification AT ALL, or the resend recovery path is gone",
            file.contains("fun sendVerification("),
        )
    }

    /**
     * The body of one function, isolated by its signature and read to its own closing brace, comment
     * lines dropped. The source is a tree inside the module, so this reads it from disk; nothing here
     * runs Android, Firebase, Robolectric or a device. The same instrument the other source tests in
     * this repo use (`DriveSendBusyStateTest`, `BackupOutcomeTest`).
     */
    private fun bodyOf(signature: String): String {
        val code = gatewaySource().readText()
        val start = code.indexOf(signature)
        assertTrue(
            "no $signature in FirebaseAccountGateway.kt, the file this test reads — so no function was " +
                "searched and the check would judge nothing",
            start >= 0,
        )
        val open = code.indexOf('{', start)
        var cursor = open
        var depth = 0
        while (cursor < code.length) {
            val char = code[cursor]
            if (char == '{') depth++
            if (char == '}') {
                depth--
                if (depth == 0) break
            }
            cursor++
        }
        return code.substring(open + 1, cursor)
            .lineSequence()
            .map { it.trim() }
            .filterNot { it.startsWith("//") || it.startsWith("/*") || it.startsWith("*") }
            .joinToString("\n")
    }

    /**
     * The production gateway, found by walking up from the directory the test task runs in until
     * `app/src/main/java/...` resolves. A path that resolves to nothing throws, so this check cannot
     * pass by reading nothing.
     */
    private fun gatewaySource(): File {
        val relative = "app/src/main/java/com/rialkhan/app/auth/account/FirebaseAccountGateway.kt"
        val direct = listOf(File("src/main/java/com/rialkhan/app/auth/account/FirebaseAccountGateway.kt"), File(relative))
            .firstOrNull { it.isFile }
        if (direct != null) return direct

        var dir: File? = File("").absoluteFile
        var hops = 0
        while (dir != null && hops < 8) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate
            dir = dir.parentFile
            hops++
        }
        throw AssertionError(
            "no FirebaseAccountGateway.kt under ${System.getProperty("user.dir")} — this test would " +
                "otherwise pass by reading nothing",
        )
    }
}
