package com.rialkhan.app.auth

/**
 * Where a `drive.appdata` bearer token comes from.
 *
 * The backup path used to reach into `AccountManager` directly, which tied cloud backup to the one
 * provider that demonstrably refuses to hand an app-data token to a third-party app on many
 * handsets. Behind this seam the token can come from the platform account store today and from a
 * Firebase session tomorrow without either sync call changing shape.
 *
 * [accessToken] is a call, not a stored value, and implementations must not cache. An OAuth token
 * for `drive.appdata` lives about an hour; a cached one is exactly how a backup that worked
 * yesterday starts answering 401 today with nothing in the app able to explain it. Re-fetching
 * costs one round trip the upload was going to make anyway, and the provider hands back a cached
 * token when it is still valid.
 */
interface DriveTokenSource {

    /** The account the user picked, or null when no identity is wired up. A label, never a secret. */
    val currentAccountName: String?

    /** A current token for [scope], or null when the provider refuses. Must not throw. */
    suspend fun accessToken(scope: String): String?
}

/**
 * The default while no identity exists: no account, no token, so the backup route says so and
 * stops instead of writing a file it cannot authenticate.
 */
object NoDriveTokenSource : DriveTokenSource {

    override val currentAccountName: String? get() = null

    override suspend fun accessToken(scope: String): String? = null
}

/**
 * A fixed answer, for JVM tests that have neither an AccountManager nor a socket.
 *
 * [lastRequestedScope] lets a test pin that the sync path asks for the app-data scope rather than
 * whatever string happens to be in reach.
 */
class StubDriveTokenSource(
    val accountName: String?,
    private val token: String?,
) : DriveTokenSource {

    override val currentAccountName: String? get() = accountName

    var lastRequestedScope: String? = null
        private set

    override suspend fun accessToken(scope: String): String? {
        lastRequestedScope = scope
        return token
    }
}
