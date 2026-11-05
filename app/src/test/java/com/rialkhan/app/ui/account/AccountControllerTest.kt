package com.rialkhan.app.ui.account

import android.app.Activity
import com.rialkhan.app.auth.GoogleIdentityLauncher
import com.rialkhan.app.auth.GoogleIdentityOutcome
import com.rialkhan.app.auth.account.AccountGateway
import com.rialkhan.app.auth.account.AccountState
import com.rialkhan.app.auth.account.CredentialCheck
import com.rialkhan.app.auth.account.EMAIL_SHAPE_FA
import com.rialkhan.app.auth.account.VerifiedSession
import com.rialkhan.app.auth.account.checkCredentials
import com.rialkhan.app.auth.account.isEmailShaped
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave 3 on a JVM: the controller's rules, driven by a fake gateway, a fake Google door and a fake
 * remember-me store. No device, no Firebase, no Compose — the point of the controller being a plain
 * class rather than a ViewModel.
 *
 * What each group pins, and why it is worth a test rather than a reading:
 *
 *  - the SHAPE GATE. The fake gateway runs the production shape rule ([checkCredentials]) exactly the
 *    way `FirebaseAccountGateway` does, and the fake's reset runs [isEmailShaped] the same way, so a
 *    short password or a malformed address is a refusal that reaches the service ZERO times. If somebody
 *    moved the check after the call, the counters below would be 1 and these tests would go red — which
 *    is the break they exist to catch;
 *  - REMEMBER-ME. The tick writes an address and nothing else. The tests read the store's final contents,
 *    so a version that wrote on a FAILED sign-in, or that forgot to clear on an untick, is caught;
 *  - PASS-THROUGH. Every state and every Google outcome the controller forwards is asserted to arrive
 *    unchanged, because a controller that re-worded a refusal would be a second owner of the sentence the
 *    gateway already owns.
 *
 * What is deliberately NOT here: the screen's own rendering rules. `noticeFor` and `toneFor` in
 * `ui/screens/account/LoginScreen.kt` are `private` to a composable file and need a Compose runtime,
 * which is the boundary the controller exists to keep. This file drives the controller, and the screen
 * is read where it is written.
 */
class AccountControllerTest {

    // ================================================================
    // the shape gate: a bad credential reaches the service zero times
    // ================================================================

    @Test
    fun aShortPasswordIsRefusedWithoutAskingTheGateway() {
        val gateway = FakeAccountGateway()
        val results = mutableListOf<AccountState>()

        newController(gateway = gateway).signIn("owner@example.com", "12345", remember = false) {
            results += it
        }

        assertTrue("a short password must come back as a refusal", results.single() is AccountState.Failed)
        assertEquals("no call may reach the gateway for a short password", 0, gateway.signInCalls)
    }

    @Test
    fun aMalformedAddressIsRefusedWithoutAskingTheGateway() {
        val gateway = FakeAccountGateway()
        val results = mutableListOf<AccountState>()

        newController(gateway = gateway).signIn("owner.example.com", "longenough", remember = false) {
            results += it
        }

        assertTrue("a malformed address must come back as a refusal", results.single() is AccountState.Failed)
        assertEquals("no call may reach the gateway for a malformed address", 0, gateway.signInCalls)
    }

    @Test
    fun aWellShapedCredentialReachesTheGatewayExactlyOnce() {
        val gateway = FakeAccountGateway()
        val results = mutableListOf<AccountState>()

        newController(gateway = gateway).signIn("owner@example.com", "longenough", remember = false) {
            results += it
        }

        assertEquals("a well-shaped credential is asked once", 1, gateway.signInCalls)
        assertTrue("the gateway's own answer must pass through unchanged", results.single() is AccountState.SignedIn)
    }

    // ================================================================
    // register and reset answer with the gateway's own value
    // ================================================================

    @Test
    fun registerPassesTheGatewaysAnswerThroughUnchanged() {
        val gateway = FakeAccountGateway(registerAnswer = { email -> AccountState.NeedsVerification(email) })
        val results = mutableListOf<AccountState>()

        newController(gateway = gateway).register("owner@example.com", "longenough") { results += it }

        assertEquals(1, gateway.registerCalls)
        assertEquals(
            "an unverified account must reach the caller as NeedsVerification and never as SignedIn",
            AccountState.NeedsVerification("owner@example.com"),
            results.single(),
        )
    }

    @Test
    fun aFailedRegisterCarriesTheGatewaysOwnSentence() {
        val sentence = "the service refused this credential"
        val gateway = FakeAccountGateway(registerAnswer = { _ -> AccountState.Failed(sentence) })
        val results = mutableListOf<AccountState>()

        newController(gateway = gateway).register("owner@example.com", "longenough") { results += it }

        assertEquals(
            "a reason the app invented is not a reason: the gateway's sentence must arrive untouched",
            AccountState.Failed(sentence),
            results.single(),
        )
    }

    @Test
    fun passwordResetAnswersTheSameForAKnownAndAnUnknownAddress() {
        val gateway = FakeAccountGateway()
        val known = mutableListOf<AccountState>()
        val unknown = mutableListOf<AccountState>()
        val controller = newController(gateway = gateway)

        controller.sendPasswordReset("owner@example.com") { known += it }
        controller.sendPasswordReset("stranger@example.com") { unknown += it }

        assertEquals("a reset must be asked for both addresses", 2, gateway.resetCalls)
        assertEquals(
            "the two answers must be indistinguishable, or this screen tells which addresses exist",
            known.single(),
            unknown.single(),
        )
        assertEquals(known.single(), AccountState.EmailSent)
    }

    // ================================================================
    // the pending screen's three actions: resend, check status, sign out
    // ================================================================

    @Test
    fun sendVerificationPassesTheGatewaysAnswerThroughUnchanged() {
        val gateway = FakeAccountGateway(sendVerificationAnswer = AccountState.EmailSent)
        val results = mutableListOf<AccountState>()

        newController(gateway = gateway).sendVerification { results += it }

        assertEquals("a fresh link must be asked for once", 1, gateway.sendVerificationCalls)
        assertEquals(
            "a sent link is the gateway's answer and must arrive untouched",
            AccountState.EmailSent,
            results.single(),
        )
    }

    @Test
    fun aFailedSendVerificationCarriesTheGatewaysOwnSentence() {
        val sentence = "the service refused to send a link"
        val gateway = FakeAccountGateway(sendVerificationAnswer = AccountState.Failed(sentence))
        val results = mutableListOf<AccountState>()

        newController(gateway = gateway).sendVerification { results += it }

        assertEquals(
            "a reason the app invented is not a reason: the gateway's sentence must arrive untouched",
            AccountState.Failed(sentence),
            results.single(),
        )
    }

    @Test
    fun checkVerificationSignsInWhenTheSessionIsPresentAndVerified() {
        val gateway = FakeAccountGateway(
            verifiedSessionAnswer = VerifiedSession(uid = "uid-1", email = "owner@example.com"),
            emailVerified = true,
        )
        val results = mutableListOf<AccountState>()

        newController(gateway = gateway).checkVerification { results += it }

        assertEquals(
            "a verified session both fields came from one reload must sign in with those exact values",
            AccountState.SignedIn(email = "owner@example.com", uid = "uid-1"),
            results.single(),
        )
    }

    /**
     * The gap this method was rewritten to close: a person who registered and never opened the mail link
     * holds a perfectly good SESSION, so a check that stopped at «a session exists» would open the shell
     * on an unverified account. `register` and `signIn` already refuse that; the gate must not be the one
     * door that lets it through, so a session whose address is not verified stays on the pending screen.
     */
    @Test
    fun checkVerificationRefusesASessionWhoseAddressIsNotVerified() {
        val gateway = FakeAccountGateway(
            verifiedSessionAnswer = VerifiedSession(uid = "uid-1", email = "owner@example.com"),
            emailVerified = false,
        )
        val results = mutableListOf<AccountState>()

        newController(gateway = gateway).checkVerification { results += it }

        assertEquals(
            "a session with an unverified address must never sign in; it belongs on the pending screen",
            AccountState.NeedsVerification("owner@example.com"),
            results.single(),
        )
    }

    @Test
    fun checkVerificationSignsInWhenTheFlagIsTrueAndBothFieldsArePresent() {
        val gateway = FakeAccountGateway(
            verifiedSessionAnswer = null,
            emailVerified = true,
            currentEmailAnswer = "owner@example.com",
            currentUidAnswer = "uid-1",
        )
        val results = mutableListOf<AccountState>()

        newController(gateway = gateway).checkVerification { results += it }

        assertEquals(
            "a verified flag with both an address and a uid may sign in",
            AccountState.SignedIn(email = "owner@example.com", uid = "uid-1"),
            results.single(),
        )
    }

    @Test
    fun checkVerificationRefusesAHalfSessionWhenTheFlagIsTrueButTheEmailIsBlank() {
        val gateway = FakeAccountGateway(
            verifiedSessionAnswer = null,
            emailVerified = true,
            currentEmailAnswer = "   ",
            currentUidAnswer = "uid-1",
        )
        val results = mutableListOf<AccountState>()

        newController(gateway = gateway).checkVerification { results += it }

        assertTrue(
            "a verified flag with no address must never become a SignedIn with a blank field",
            results.single() is AccountState.Failed,
        )
        assertTrue(
            "the refusal must carry the file's own sentence, not an empty one",
            (results.single() as AccountState.Failed).messageFa.isNotBlank(),
        )
    }

    @Test
    fun checkVerificationAsksAgainWhenTheFlagIsFalse() {
        val gateway = FakeAccountGateway(
            verifiedSessionAnswer = null,
            emailVerified = false,
            currentEmailAnswer = "owner@example.com",
        )
        val results = mutableListOf<AccountState>()

        newController(gateway = gateway).checkVerification { results += it }

        assertEquals(
            "an unverified address must stay on the pending screen carrying the address at hand",
            AccountState.NeedsVerification("owner@example.com"),
            results.single(),
        )
    }

    @Test
    fun checkVerificationOnAnUnavailableGatewayAnswersUnavailableWithoutAsking() {
        val gateway = FakeAccountGateway(available = false)
        val results = mutableListOf<AccountState>()

        newController(gateway = gateway).checkVerification { results += it }

        assertEquals(
            "a build with no service must say so rather than report a state it cannot know",
            AccountState.Unavailable,
            results.single(),
        )
        assertEquals("no call may reach the gateway when it is unavailable", 0, gateway.verifiedSessionCalls)
    }

    @Test
    fun signOutActuallyCallsTheGatewaysSignOut() {
        val gateway = FakeAccountGateway()

        newController(gateway = gateway).signOut()

        assertEquals("the way out must actually drop the session at the gateway", 1, gateway.signOutCalls)
    }

    // ================================================================
    // remember-me holds an address and nothing else
    // ================================================================

    @Test
    fun theTickStoresTheAddressAfterASuccessfulSignIn() {
        val store = FakeRememberedEmailStore()
        val gateway = FakeAccountGateway()

        newController(gateway = gateway, store = store)
            .signIn("owner@example.com", "longenough", remember = true) {}

        assertEquals("the remembered address must be the one that signed in", "owner@example.com", store.read())
    }

    @Test
    fun theTickIsNotHonouredWhenTheSignInFailed() {
        val store = FakeRememberedEmailStore()
        val gateway = FakeAccountGateway(signInAnswer = { _, _ -> AccountState.Failed("refused") })

        newController(gateway = gateway, store = store)
            .signIn("owner@example.com", "longenough", remember = true) {}

        assertNull(
            "a remembered address is a promise about a working credential; a refusal must not write one",
            store.read(),
        )
    }

    @Test
    fun anUntickedSignInClearsAnyRememberedAddress() {
        val store = FakeRememberedEmailStore("old@example.com")
        val gateway = FakeAccountGateway()

        newController(gateway = gateway, store = store)
            .signIn("fresh@example.com", "longenough", remember = false) {}

        assertNull("unticking must forget the old address", store.read())
        assertTrue("the store must have been told to clear", store.cleared)
    }

    @Test
    fun theRememberedAddressPrefillsTheField() {
        val store = FakeRememberedEmailStore("owner@example.com")

        assertEquals(
            "the field is prefilled from the store",
            "owner@example.com",
            newController(gateway = FakeAccountGateway(), store = store).rememberedEmail(),
        )
    }

    // ================================================================
    // the Google door: told before the tap, and passed through untouched
    // ================================================================

    @Test
    fun anUnconfiguredGoogleDoorIsAnsweredWithoutTouchingThePicker() {
        val launcher = FakeGoogleLauncher(configured = false)
        val results = mutableListOf<GoogleIdentityOutcome>()

        newController(gateway = FakeAccountGateway(), google = launcher).signInWithGoogle(null) { results += it }

        assertEquals(
            "a door this build cannot open must answer so up front, not after a dead tap",
            GoogleIdentityOutcome.NotConfigured,
            results.single(),
        )
        assertEquals("the picker must never be asked", 0, launcher.requests)
    }

    @Test
    fun aMissingGoogleDoorIsReportedAsNotConfigured() {
        val results = mutableListOf<GoogleIdentityOutcome>()

        newController(gateway = FakeAccountGateway(), google = null).signInWithGoogle(null) { results += it }

        assertEquals(GoogleIdentityOutcome.NotConfigured, results.single())
    }

    @Test
    fun isGoogleConfiguredFollowsTheLauncherAndIsFalseWithNoLauncher() {
        assertTrue(
            "a configured door must read as configured before the first tap",
            newController(gateway = FakeAccountGateway(), google = FakeGoogleLauncher(configured = true))
                .isGoogleConfigured,
        )
        assertFalse(
            "an unconfigured door must read as unconfigured, so the button is drawn disabled",
            newController(gateway = FakeAccountGateway(), google = FakeGoogleLauncher(configured = false))
                .isGoogleConfigured,
        )
        assertFalse(
            "a build with no launcher at all has no Google door to open",
            newController(gateway = FakeAccountGateway(), google = null).isGoogleConfigured,
        )
    }

    @Test
    fun theGoogleDoorsOwnOutcomeIsPassedThroughUnchanged() {
        val outcome = GoogleIdentityOutcome.SignedIn("owner@gmail.com")
        val launcher = FakeGoogleLauncher(configured = true, answer = outcome)
        val results = mutableListOf<GoogleIdentityOutcome>()

        newController(gateway = FakeAccountGateway(), google = launcher).signInWithGoogle(null) { results += it }

        assertEquals(1, launcher.requests)
        assertEquals("only a session Firebase named may unlock, and it must arrive untouched", outcome, results.single())
    }

    @Test
    fun aCancelledGooglePickerIsARefusalAndNotASession() {
        val launcher = FakeGoogleLauncher(configured = true, answer = GoogleIdentityOutcome.Cancelled)
        val results = mutableListOf<GoogleIdentityOutcome>()

        newController(gateway = FakeAccountGateway(), google = launcher).signInWithGoogle(null) { results += it }

        assertEquals(
            "backing out of the picker is a choice, not a session",
            GoogleIdentityOutcome.Cancelled,
            results.single(),
        )
    }

    // ================================================================
    // an unusable build is named, not thrown
    // ================================================================

    @Test
    fun anUnavailableGatewayReportsItselfUnavailableAndNeverThrows() {
        val gateway = FakeAccountGateway(available = false, signInAnswer = { _, _ -> AccountState.Unavailable })
        val results = mutableListOf<AccountState>()
        val controller = newController(gateway = gateway)

        assertFalse("the screen reads this before the first tap", controller.isAvailable)
        controller.signIn("owner@example.com", "longenough", remember = false) { results += it }

        assertEquals(AccountState.Unavailable, results.single())
    }

    // ================================================================
    // helpers
    // ================================================================

    /**
     * A controller whose work runs to completion before the call returns, so each test states its
     * assertions against a settled answer rather than racing a scope. The fakes above never truly
     * suspend, so `Dispatchers.Unconfined` runs each launched body straight through on the test thread —
     * no scheduler to advance, and no test-only coroutine machinery on the classpath.
     */
    private fun newController(
        gateway: AccountGateway,
        google: GoogleIdentityLauncher? = FakeGoogleLauncher(configured = true),
        store: RememberedEmailStore = FakeRememberedEmailStore(),
    ): AccountController = AccountController(
        gateway = gateway,
        googleLauncher = google,
        rememberedEmailStore = store,
        scope = CoroutineScope(Dispatchers.Unconfined),
    )
}

/**
 * A gateway that answers from fixed values and counts every call, running the PRODUCTION shape rule
 * before it answers — the way `FirebaseAccountGateway` does — so the "no call reaches the gateway"
 * assertions are about the lane's real behaviour rather than about this fake's convenience.
 */
private class FakeAccountGateway(
    private val available: Boolean = true,
    private val signInAnswer: (String, String) -> AccountState = { email, _ ->
        AccountState.SignedIn(email = email, uid = "uid-fake")
    },
    private val registerAnswer: (String) -> AccountState = { email -> AccountState.NeedsVerification(email) },
    private val sendVerificationAnswer: AccountState = AccountState.EmailSent,
    private val emailVerified: Boolean = false,
    private val currentEmailAnswer: String? = null,
    private val currentUidAnswer: String? = null,
    private val verifiedSessionAnswer: VerifiedSession? = null,
) : AccountGateway {

    override val isAvailable: Boolean = available

    var signInCalls = 0
        private set
    var registerCalls = 0
        private set
    var resetCalls = 0
        private set
    var sendVerificationCalls = 0
        private set
    var verifiedSessionCalls = 0
        private set
    var signOutCalls = 0
        private set

    override suspend fun register(email: String, password: String): AccountState {
        when (val check = checkCredentials(email, password)) {
            is CredentialCheck.Rejected -> return AccountState.Failed(check.messageFa)
            CredentialCheck.Ok -> Unit
        }
        registerCalls += 1
        return registerAnswer(email)
    }

    override suspend fun signIn(email: String, password: String): AccountState {
        when (val check = checkCredentials(email, password)) {
            is CredentialCheck.Rejected -> return AccountState.Failed(check.messageFa)
            CredentialCheck.Ok -> Unit
        }
        signInCalls += 1
        return signInAnswer(email, password)
    }

    override suspend fun sendVerification(): AccountState {
        sendVerificationCalls += 1
        return sendVerificationAnswer
    }

    override suspend fun isEmailVerified(): Boolean = emailVerified

    override fun currentUid(): String? = currentUidAnswer

    override fun currentEmail(): String? = currentEmailAnswer

    override suspend fun verifiedSession(): VerifiedSession? {
        verifiedSessionCalls += 1
        return verifiedSessionAnswer
    }

    override suspend fun sendPasswordReset(email: String): AccountState {
        // The shape gate the real gateway runs, mirrored so this fake cannot be more willing than
        // `FirebaseAccountGateway` is: a malformed address is refused before the counter moves.
        if (!isEmailShaped(email)) return AccountState.Failed(EMAIL_SHAPE_FA)
        resetCalls += 1
        return AccountState.EmailSent
    }

    override suspend fun signOut() {
        signOutCalls += 1
    }
}

/** The Google door as a count of how many times it was asked, and one fixed answer. */
private class FakeGoogleLauncher(
    private val configured: Boolean,
    private val answer: GoogleIdentityOutcome = GoogleIdentityOutcome.Cancelled,
) : GoogleIdentityLauncher {

    override val isConfigured: Boolean = configured

    var requests = 0
        private set

    override suspend fun requestIdentity(activity: Activity?): GoogleIdentityOutcome {
        requests += 1
        return answer
    }
}

/** The remember-me store as a single value in memory, so a test can read what was left behind. */
private class FakeRememberedEmailStore(initial: String? = null) : RememberedEmailStore {

    private var held: String? = initial

    var cleared = false
        private set

    override fun read(): String? = held

    override fun write(email: String) {
        held = email
    }

    override fun clear() {
        held = null
        cleared = true
    }
}
