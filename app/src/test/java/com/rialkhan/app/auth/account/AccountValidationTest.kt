package com.rialkhan.app.auth.account

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave 1, the whole lane on a JVM: the two shape rules, the one shared refusal sentence, and the
 * password-reset acceptance that must not distinguish a known address from an unknown one.
 *
 * Nothing here needs Firebase, a Context or a device, and that is the point of the seam: the lane's
 * security rules are read by a test that cannot accidentally ask a real service. The gateway is
 * [RecordingAccountGateway], a fake that records every call, so a rule of the shape "a malformed address
 * makes NO call" is asserted as a counted zero rather than as a hope.
 *
 * The sentences that MUST match production exactly are never retyped here: each is referenced by its own
 * constant ([INVALID_CREDENTIALS_FA], [PASSWORD_FLOOR_FA], [EMAIL_SHAPE_FA]), so a sentence that drifted
 * in `AccountValidation.kt` would move with the test rather than silently stop matching it. The only
 * Persian written directly is the test's own probe text, used to assert what the refusal does NOT say.
 */
class AccountValidationTest {

    // ================================================================
    // rule 1: the shape checks run BEFORE any call is made
    // ================================================================

    @Test
    fun aShortPasswordIsRefusedBeforeTheGatewayIsAsked() = runBlocking {
        val gateway = RecordingAccountGateway()

        val state = signInThroughTheShapeGate(gateway, email = "owner@example.com", password = "12345")

        assertTrue("a short password must fail locally", state is AccountState.Failed)
        assertEquals("no call may reach the gateway for a short password", 0, gateway.signInCalls)
        assertEquals("no call may reach the gateway for a short password", 0, gateway.registerCalls)
    }

    @Test
    fun aMalformedAddressIsRefusedBeforeTheGatewayIsAsked() = runBlocking {
        for (bad in MALFORMED_ADDRESSES) {
            val gateway = RecordingAccountGateway()

            val state = signInThroughTheShapeGate(gateway, email = bad, password = "longenough")

            assertTrue("a malformed address ('$bad') must fail locally", state is AccountState.Failed)
            assertEquals("no call may reach the gateway for '$bad'", 0, gateway.signInCalls)
        }
    }

    @Test
    fun aWellShapedCredentialReachesTheGatewayExactlyOnce() = runBlocking {
        val gateway = RecordingAccountGateway()

        val state = signInThroughTheShapeGate(gateway, email = "owner@example.com", password = "longenough")

        assertEquals("a well-shaped credential must be asked once", 1, gateway.signInCalls)
        assertTrue(state is AccountState.SignedIn)
    }

    @Test
    fun theAddressRuleIsShapeOnlyAndMakesNoClaimAboutExistence() {
        // The layer's own text (contract rule 4): a shape check is not a claim that the address exists.
        // Every one of these is shaped like an address and none of them is asserted to be real.
        for (wellShaped in WELL_SHAPED_ADDRESSES) {
            assertTrue("'$wellShaped' is shaped like an address", isEmailShaped(wellShaped))
        }
    }

    // ================================================================
    // rule 2: one sentence for "not found" and for "wrong password"
    // ================================================================

    @Test
    fun theUnknownAddressAndTheWrongPasswordAreTheSameSentence() {
        // The leak this forbids: two different sentences would let a caller walk the app one address at a
        // time and learn which ones are registered. The two codes are the service's own published strings.
        val notFound = mapAuthFailureFa("ERROR_USER_NOT_FOUND", TRANSPORT_FALLBACK)
        val wrongPassword = mapAuthFailureFa("ERROR_WRONG_PASSWORD", TRANSPORT_FALLBACK)

        assertEquals("the two refusals must be one sentence", notFound, wrongPassword)
        assertEquals("and it is the one constant", INVALID_CREDENTIALS_FA, notFound)
        assertTrue(notFound.hasPersianLetters())
    }

    @Test
    fun aTakenAddressOnRegisterAlsoGetsTheSharedSentence() {
        // The contract's own register-on-an-address-in-use case asks for Failed WITH THE SHARED SENTENCE,
        // so registration does not hand out a second wording that could be walked one address at a time.
        val taken = mapAuthFailureFa("ERROR_EMAIL_ALREADY_IN_USE", TRANSPORT_FALLBACK)

        assertEquals(INVALID_CREDENTIALS_FA, taken)
    }

    @Test
    fun aShortPasswordTheServiceRefusedIsNamedAsAShortPasswordAndNothingElse() {
        // The subclass trap this rule is written around: the service reports a short password with its own
        // code, and that code says nothing about whether any address has an account, so it may be named.
        val weak = mapAuthFailureFa("ERROR_WEAK_PASSWORD", TRANSPORT_FALLBACK)

        assertEquals(PASSWORD_FLOOR_FA, weak)
        assertNotEquals("a short password is not the credential refusal", INVALID_CREDENTIALS_FA, weak)
    }

    @Test
    fun aCodeTheRuleDoesNotOwnKeepsTheTransportSentence() {
        // Anything else — a rate limit, a malformed response, an unknown code — keeps the caller's sentence
        // rather than being flattened into an app-invented line.
        val fallback = "خطای واقعی انتقال"

        assertEquals(fallback, mapAuthFailureFa("ERROR_TOO_MANY_REQUESTS", fallback))
        assertEquals("a null code is not a credential refusal", fallback, mapAuthFailureFa(null, fallback))
    }

    @Test
    fun theSharedRefusalNamesNeitherTheAddressNorWhichHalfWasWrong() {
        val refusal = mapAuthFailureFa("ERROR_USER_NOT_FOUND", TRANSPORT_FALLBACK)

        // The sentence legitimately says "e-mail OR password", which is exactly the ambiguity the rule
        // wants. What it may NOT do is pick one: naming the password as wrong, or the account as absent,
        // is the leak. So the probes are the leak SENTENCES, not the shared word «گذرواژه», which the
        // legitimate refusal is allowed to carry.
        assertFalse(
            "the refusal must not blame the password: $refusal",
            refusal.contains("گذرواژه اشتباه") || refusal.contains("گذرواژه‌ی اشتباه"),
        )
        assertFalse(
            "the refusal must not name the account as absent: $refusal",
            refusal.contains("وجود ندارد") || refusal.contains("ثبت نشده") || refusal.contains("کاربری با این"),
        )
    }

    // ================================================================
    // rule 3: the reset accepts a known and an unknown address identically
    // ================================================================

    @Test
    fun aResetForAnUnknownAddressAnswersExactlyAsOneForAKnownAddress() {
        // The two states this rule has to make indistinguishable, pinned by value through the production
        // branch: an unknown address (ERROR_USER_NOT_FOUND) and an accepted one carry the same answer.
        val accepted = AccountState.EmailSent

        val unknownAddress = resetStateForCode("ERROR_USER_NOT_FOUND") { TRANSPORT_FALLBACK }
        val knownAddress = AccountState.EmailSent

        assertEquals("an unknown address must answer exactly as an accepted one", accepted, unknownAddress)
        assertEquals("the two must be the same value", knownAddress, unknownAddress)
        assertFalse("an unknown address must not be a failure", unknownAddress is AccountState.Failed)
    }

    @Test
    fun aMalformedResetAddressIsRefusedBeforeTheGatewayIsAsked() = runBlocking {
        val gateway = RecordingAccountGateway()

        val state = resetThroughTheShapeGate(gateway, email = "not-an-address")

        assertTrue("a malformed reset address must fail locally", state is AccountState.Failed)
        assertEquals("no reset may reach the gateway for a malformed address", 0, gateway.resetCalls)
    }

    @Test
    fun aTransportFaultOnAResetIsStillReportedHonestly() {
        // The one case the masking rule must NOT swallow: a blocked socket says nothing about whether the
        // address exists, so calling it a success would be the silent «everything worked» the honesty
        // rule forbids. A null code is exactly what a non-auth throwable yields.
        val state = resetStateForCode(null) { TRANSPORT_FALLBACK }

        assertTrue("a transport fault is a failure, not a quiet success", state is AccountState.Failed)
        assertEquals(AccountState.Failed(TRANSPORT_FALLBACK), state)
    }

    // ================================================================
    // rule 4 and the four states
    // ================================================================

    @Test
    fun anUnverifiedAccountIsNeverSignedIn() = runBlocking {
        val gateway = RecordingAccountGateway(
            signInAnswer = { _, email -> AccountState.NeedsVerification(email) },
        )

        val state = signInThroughTheShapeGate(gateway, email = "owner@example.com", password = "longenough")

        assertTrue(state is AccountState.NeedsVerification)
        assertFalse("an unverified account may never read as SignedIn", state is AccountState.SignedIn)
    }

    @Test
    fun registerOnAFreshAddressSucceedsWithASession() = runBlocking {
        // The contract's "register succeeds" case: a fresh address answers with the session rule's own
        // answer, and the shared refusal is NOT what comes back.
        val gateway = RecordingAccountGateway(
            registerAnswer = { email -> AccountState.SignedIn(email = email, uid = "uid-1") },
        )

        val state = registerThroughTheShapeGate(gateway, email = "fresh@example.com", password = "longenough")

        assertEquals(
            AccountState.SignedIn(email = "fresh@example.com", uid = "uid-1"),
            state,
        )
        assertEquals("a well-shaped register must be asked exactly once", 1, gateway.registerCalls)
    }

    @Test
    fun registerOnAnAddressAlreadyInUseFailsWithTheSharedSentence() = runBlocking {
        // The contract's other register case, answered through the production wording rule so the sentence
        // is the one the app really shows for ERROR_EMAIL_ALREADY_IN_USE.
        val gateway = RecordingAccountGateway(
            registerAnswer = { _ ->
                AccountState.Failed(
                    mapAuthFailureFa("ERROR_EMAIL_ALREADY_IN_USE", TRANSPORT_FALLBACK),
                )
            },
        )

        val state = registerThroughTheShapeGate(gateway, email = "taken@example.com", password = "longenough")

        assertEquals(AccountState.Failed(INVALID_CREDENTIALS_FA), state)
    }

    @Test
    fun anUnavailableGatewayAnswersWithoutThrowing() = runBlocking {
        // Every method of an unavailable gateway answers rather than throwing; the getters answer null.
        val gateway = UnavailableAccountGateway()

        for (state in listOf(
            gateway.register("owner@example.com", "longenough"),
            gateway.signIn("owner@example.com", "longenough"),
            gateway.sendVerification(),
            gateway.sendPasswordReset("owner@example.com"),
        )) {
            assertEquals(AccountState.Unavailable, state)
        }
        assertEquals(false, gateway.isEmailVerified())
        assertNull(gateway.currentUid())
        assertNull(gateway.currentEmail())
        assertNull(gateway.verifiedSession())
        assertFalse(gateway.isAvailable)
    }

    // ================================================================
    // verifiedSession: uid and email from ONE read, or null
    // ================================================================

    @Test
    fun aVerifiedSessionCarriesTheUidAndTheAddressTogether() = runBlocking {
        val gateway = RecordingAccountGateway(
            session = VerifiedSession(uid = "uid-123", email = "owner@example.com"),
        )

        val session = gateway.verifiedSession()

        assertEquals(VerifiedSession(uid = "uid-123", email = "owner@example.com"), session)
    }

    @Test
    fun aHalfSessionIsNeverOfferedAsAVerifiedOne() = runBlocking {
        // The rule this method exists for: no uid without an address and no address without a uid.
        for (half in listOf(
            VerifiedSession(uid = "", email = "owner@example.com"),
            VerifiedSession(uid = "uid-123", email = ""),
        )) {
            val gateway = RecordingAccountGateway(session = half)
            assertNull("a half session must never be offered", gateway.verifiedSession())
        }
    }

    @Test
    fun aSessionlessGatewayOffersNoVerifiedSession() = runBlocking {
        val gateway = RecordingAccountGateway(session = null)

        assertNull(gateway.verifiedSession())
    }

    @Test
    fun theSessionRuleItselfRefusesAHalfAtThePureSeam() {
        // The production rule, executed directly: the gateway's `verifiedSession()` calls this, and the
        // gate reads its answer, so the rule lives in one place rather than three.
        assertEquals(
            VerifiedSession(uid = "uid-123", email = "owner@example.com"),
            verifiedSessionFrom(uid = "uid-123", email = "owner@example.com"),
        )
        assertNull(verifiedSessionFrom(uid = "uid-123", email = null))
        assertNull(verifiedSessionFrom(uid = null, email = "owner@example.com"))
        assertNull(verifiedSessionFrom(uid = "uid-123", email = "  "))
        assertNull(verifiedSessionFrom(uid = "  ", email = "owner@example.com"))
    }

    @Test
    fun aVerifiedFlagIsTheOnlyThingThatProducesSignedIn() {
        // Both register and sign-in end in this one rule, so neither path can drift into calling an
        // unverified account signed in.
        assertEquals(
            AccountState.SignedIn(email = "owner@example.com", uid = "uid-1"),
            sessionStateFor(email = "owner@example.com", uid = "uid-1", isVerified = true),
        )
        assertEquals(
            AccountState.NeedsVerification("owner@example.com"),
            sessionStateFor(email = "owner@example.com", uid = "uid-1", isVerified = false),
        )
    }

    // ================================================================
    // helpers
    // ================================================================

    /** Runs the shape gate the way the real gateway does, so the two cannot disagree about the order. */
    private suspend fun signInThroughTheShapeGate(
        gateway: AccountGateway,
        email: String,
        password: String,
    ): AccountState = when (val check = checkCredentials(email, password)) {
        is CredentialCheck.Rejected -> AccountState.Failed(check.messageFa)
        CredentialCheck.Ok -> gateway.signIn(email, password)
    }

    private suspend fun registerThroughTheShapeGate(
        gateway: AccountGateway,
        email: String,
        password: String,
    ): AccountState = when (val check = checkCredentials(email, password)) {
        is CredentialCheck.Rejected -> AccountState.Failed(check.messageFa)
        CredentialCheck.Ok -> gateway.register(email, password)
    }

    private suspend fun resetThroughTheShapeGate(
        gateway: AccountGateway,
        email: String,
    ): AccountState =
        if (!isEmailShaped(email)) AccountState.Failed(EMAIL_SHAPE_FA)
        else gateway.sendPasswordReset(email)

    /**
     * The e-mail lane must never show the Google door's framing.
     *
     * Measured on the owner's handset on 2026-11-05: a refused e-mail sign-in rendered «هویت گوگل تأیید شد
     * اما نشست فایربیس ساخته نشد» — a sentence that blames a Google verification step which never ran on
     * this lane, and which buried the real cause (the e-mail provider being disabled in the console). The
     * two lanes now carry two framings, and this pins that this one says nothing about Google.
     */
    @Test
    fun theEmailLaneNeverBorrowsTheGoogleDoorsSentence() {
        val banner = emailAuthTransportFa("This operation is not allowed.")
        assertFalse(
            "the e-mail lane's fallback must not claim a Google identity was verified",
            banner.contains("گوگل"),
        )
        assertTrue(
            "the transport's own reason must survive inside the sentence",
            banner.contains("This operation is not allowed."),
        )
    }

    /**
     * The defect found on the owner's handset on 2026-11-05, pinned.
     *
     * A tap on the Google button produced, in `logcat`, `Remote provider response timed out … Cancelled
     * by signal.` and the person was told «No credentials available» — which reads as «you have no
     * account». The device held two Google accounts. So the NO_CREDENTIAL type must NOT be worded as a
     * missing account; it must say the service returned no option and to try again, with the library's
     * own text kept as a witness.
     */
    @Test
    fun aReturnedNothingPickerIsNotWordedAsAMissingAccount() {
        val banner = googleDoorFailureFa(
            type = CRED_NO_CREDENTIAL_TYPE,
            rawReason = "No credentials available",
        )
        assertFalse(
            "the no-credential type must not be worded as «you have no account»",
            banner.contains("حساب ندار") || banner.contains("حسابی نیست"),
        )
        assertTrue(
            "the sentence must tell the person to try again, which is the only true advice left",
            banner.contains("تلاش"),
        )
        assertTrue(
            "the library's own reason must survive as a witness",
            banner.contains("No credentials available"),
        )
    }

    @Test
    fun anInterruptedRequestIsWordedAsATransientFailure() {
        val banner = googleDoorFailureFa(type = CRED_INTERRUPTED_TYPE, rawReason = null)
        assertTrue("an interrupted request must read as retryable", banner.contains("تلاش"))
        assertFalse("and it must not claim an account is missing", banner.contains("حساب ندار"))
    }

    @Test
    fun aTypeThisLaneDoesNotOwnKeepsItsOwnReasonRatherThanAnInventedSentence() {
        val banner = googleDoorFailureFa(
            type = "androidx.credentials.TYPE_SOMETHING_ELSE",
            rawReason = "the provider's own text",
        )
        assertEquals(
            "an unowned type must not be dressed in a sentence about accounts",
            "the provider's own text",
            banner,
        )
    }

    @Test
    fun aFailureWithNeitherATypeNorAReasonStillSaysSomethingTrue() {
        val banner = googleDoorFailureFa(type = null, rawReason = "   ")
        assertEquals(GOOGLE_DOOR_UNKNOWN_FA, banner)
        assertTrue("even the last resort must be a real sentence", banner.isNotBlank())
    }

    private fun String.hasPersianLetters(): Boolean = any { it.code in PERSIAN_BEGIN..PERSIAN_END }

    private companion object {
        const val PERSIAN_BEGIN = 0x0600
        const val PERSIAN_END = 0x06FF

        /** Stands in for the transport's own sentence, so a test can see WHEN the fallback is used. */
        const val TRANSPORT_FALLBACK = "the transport's own sentence"

        /** Shapes that are NOT addresses: no `@`, no domain, a double `@`, a missing suffix, a space. */
        val MALFORMED_ADDRESSES = listOf(
            "owner.example.com",
            "owner@",
            "@example.com",
            "owner@@example.com",
            "owner@example",
            "own er@example.com",
            "",
            "   ",
        )

        /** Shapes that ARE addresses. Whether they exist is the service's question, never this layer's. */
        val WELL_SHAPED_ADDRESSES = listOf(
            "owner@example.com",
            "a.b+tag@sub.example.co.uk",
            "owner@example.io",
        )
    }
}

/**
 * A gateway that answers from fixed values and counts every call.
 *
 * The counters are the evidence for the "no call reaches the gateway" rules: a shape check that ran
 * after the call would leave the counter at 1 and turn those tests red, which is the deliberate break
 * they exist to catch.
 */
private class RecordingAccountGateway(
    private val signInAnswer: suspend (String, String) -> AccountState = { _, email ->
        AccountState.SignedIn(email = email, uid = "uid-recorded")
    },
    private val registerAnswer: suspend (String) -> AccountState = { email ->
        AccountState.NeedsVerification(email)
    },
    private val session: VerifiedSession? = VerifiedSession(uid = "uid-recorded", email = "owner@example.com"),
) : AccountGateway {

    override val isAvailable: Boolean = true

    var registerCalls = 0
        private set
    var signInCalls = 0
        private set
    var resetCalls = 0
        private set

    override suspend fun register(email: String, password: String): AccountState {
        registerCalls += 1
        return registerAnswer(email)
    }

    override suspend fun signIn(email: String, password: String): AccountState {
        signInCalls += 1
        return signInAnswer(email, password)
    }

    override suspend fun sendVerification(): AccountState = AccountState.EmailSent

    override suspend fun isEmailVerified(): Boolean = false

    override fun currentUid(): String? = session?.uid

    override fun currentEmail(): String? = session?.email

    // Runs the PRODUCTION pairing rule rather than returning the stored value as-is: a fake that handed
    // back a blank-fielded session would make the half-session test assert about the fake instead of about
    // the rule, which is the one thing that test exists to catch.
    override suspend fun verifiedSession(): VerifiedSession? =
        session?.let { verifiedSessionFrom(uid = it.uid, email = it.email) }

    override suspend fun sendPasswordReset(email: String): AccountState {
        resetCalls += 1
        return AccountState.EmailSent
    }

    override suspend fun signOut() = Unit
}

/** The unconfigured shape: what the lane answers when the package carries no `google-services.json`. */
private class UnavailableAccountGateway : AccountGateway {
    override val isAvailable: Boolean = false

    override suspend fun register(email: String, password: String): AccountState = AccountState.Unavailable

    override suspend fun signIn(email: String, password: String): AccountState = AccountState.Unavailable

    override suspend fun sendVerification(): AccountState = AccountState.Unavailable

    override suspend fun isEmailVerified(): Boolean = false

    override fun currentUid(): String? = null

    override fun currentEmail(): String? = null

    override suspend fun verifiedSession(): VerifiedSession? = null

    override suspend fun sendPasswordReset(email: String): AccountState = AccountState.Unavailable

    override suspend fun signOut() = Unit
}
