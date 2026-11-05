package com.rialkhan.app.ui.account

import com.rialkhan.app.auth.account.AccountGateway
import com.rialkhan.app.auth.account.AccountState
import com.rialkhan.app.auth.account.VerifiedSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Wave 3 on a JVM: the ONE thing the account sign-out has to get right now that it reports back.
 *
 * The contract (docs/contracts/account-lane-contract.md, «Sign-out», 2026-11-06) makes
 * [AccountController.signOut] take a completion callback, because the gateway's sign-out is
 * asynchronous and the caller has to re-read the session AFTER the drop has landed. Two claims ride on
 * that shape and both are pinned here rather than read:
 *
 *  - the drop actually reaches the gateway, and the callback actually runs — a controller that
 *    swallowed either would leave the Settings row doing nothing;
 *  - the callback runs AFTER the gateway call and not before. The order is recorded as a list of the
 *    two steps, so a version that fired the callback first — which would let the gate re-read the
 *    still-live session and publish it back — turns the order assertion red.
 *
 * The callback also has a default, and that default is what keeps the pending screen's «back to
 * sign-in» call site compiling unchanged; the third test drives exactly that no-argument form.
 *
 * The fake here is deliberately local rather than the one in [AccountControllerTest]: that class's fake
 * is `private` to its own file, and this test needs one that records the ORDER of two steps, which is a
 * different instrument from a call counter.
 */
class AccountControllerSignOutTest {

    @Test
    fun signOutCallsTheGatewayAndInvokesTheCallback() {
        val gateway = OrderRecordingGateway()
        var callbackRan = false

        newController(gateway).signOut { callbackRan = true }

        assertEquals("the way out must actually drop the session at the gateway", 1, gateway.signOutCalls)
        assertEquals("the completion callback must run, or the caller never learns the drop landed", true, callbackRan)
    }

    /**
     * The ordering claim, and the reason the callback exists at all: the caller re-reads the session in
     * its callback, so the drop must be finished before the callback is entered.
     */
    @Test
    fun theCallbackFiresAfterTheGatewayCallAndNotBefore() {
        // ONE list for both steps. The first draft of this test had the fake record into its own
        // `steps` list while the callback recorded into `order`, so the expected ["gateway","callback"]
        // could never appear in `order` and the assertion could only ever fail — a test that proved
        // nothing about ordering. Sharing the list is what makes the order assertion mean anything.
        val order = mutableListOf<String>()
        val gateway = OrderRecordingGateway(order)

        newController(gateway).signOut { order += "callback" }

        assertEquals(
            "the callback must fire after the gateway drop, so a caller re-reading the session sees it gone",
            listOf("gateway", "callback"),
            order,
        )
    }

    /** The default keeps the existing call site compiling: no-argument sign-out still drops the session. */
    @Test
    fun signOutWithNoCallbackStillDropsTheSession() {
        val gateway = OrderRecordingGateway()

        newController(gateway).signOut()

        assertEquals("the no-argument form must still reach the gateway", 1, gateway.signOutCalls)
    }

    private fun newController(gateway: AccountGateway): AccountController = AccountController(
        gateway = gateway,
        googleLauncher = null,
        rememberedEmailStore = NoopRememberedEmailStore,
        // The fakes never truly suspend, so each launched body runs to completion before the call
        // returns — the same trick `AccountControllerTest` uses, and no scheduler to advance.
        scope = CoroutineScope(Dispatchers.Unconfined),
    )
}

/**
 * A gateway that answers the sign-out and records it as an ordered step, so the test can prove the drop
 * happened BEFORE the controller's completion callback rather than merely that both happened. Every
 * other member answers a fixed, harmless value: nothing here is about the rest of the lane.
 */
private class OrderRecordingGateway(
    private val order: MutableList<String> = mutableListOf(),
) : AccountGateway {

    var signOutCalls = 0
        private set

    override val isAvailable: Boolean = true

    override suspend fun register(email: String, password: String): AccountState = AccountState.EmailSent

    override suspend fun signIn(email: String, password: String): AccountState =
        AccountState.SignedIn(email = email, uid = "uid-fake")

    override suspend fun sendVerification(): AccountState = AccountState.EmailSent

    override suspend fun isEmailVerified(): Boolean = false

    override fun currentUid(): String? = null

    override fun currentEmail(): String? = null

    override suspend fun verifiedSession(): VerifiedSession? = null

    override suspend fun sendPasswordReset(email: String): AccountState = AccountState.EmailSent

    override suspend fun signOut() {
        signOutCalls += 1
        order += "gateway"
    }
}

/** The remember-me store as nothing at all; the sign-out path never reads or writes it. */
private object NoopRememberedEmailStore : RememberedEmailStore {

    override fun read(): String? = null

    override fun write(email: String) = Unit

    override fun clear() = Unit
}
