package com.rialkhan.app.auth

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The identity seam on its own: what the backup route does with a source that has nothing to give,
 * and with a stub that has a token.
 *
 * [GoogleDriveSyncManager] cannot be built off-device — it wants a Context and a Room database — so
 * [uploadPlanWith] restates the two steps `uploadToDrive` takes before its first socket: ask the
 * source for the app-data scope, then let the protocol choose between create and replace. A null
 * plan is where that method returns [DriveBackupProtocol.noTokenOutcome] instead.
 */
class DriveTokenSourceStubTest {

    private suspend fun uploadPlanWith(
        source: DriveTokenSource,
        existingFileId: String? = null,
    ): DriveBackupProtocol.UploadPlan? {
        val token = source.accessToken(DriveBackupProtocol.APP_DATA_SCOPE)
        if (token.isNullOrBlank()) return null
        return DriveBackupProtocol.uploadPlan(existingFileId)
    }

    @Test
    fun anUnwiredSourceOffersNeitherAnAccountNorAToken() = runBlocking {
        assertNull(NoDriveTokenSource.currentAccountName)
        assertNull(NoDriveTokenSource.accessToken(DriveBackupProtocol.APP_DATA_SCOPE))
    }

    /** The honest default: no identity means a skip the screen can render, never a green upload. */
    @Test
    fun noTokenStopsBeforeTheUploadAndCanNeverProduceACloudSuccess() = runBlocking {
        val plan = uploadPlanWith(NoDriveTokenSource)
        assertNull("without a token there is no request to send", plan)

        val outcome: SyncOutcome = if (plan == null) {
            DriveBackupProtocol.noTokenOutcome()
        } else {
            SyncOutcome.CloudPushed(DriveBackupProtocol.BACKUP_FILE_NAME, 1L, 0, 0, 0)
        }

        assertTrue(outcome is SyncOutcome.Skipped)
        assertFalse(outcome is SyncOutcome.CloudPushed)
        assertFalse(outcome is SyncOutcome.Restored)
        assertFalse(outcome is SyncOutcome.Failed)
        assertTrue((outcome as SyncOutcome.Skipped).reasonFa.contains("توکن"))
    }

    @Test
    fun aStubWithoutATokenIsRefusedTheSameWayThePlatformRefuses() = runBlocking {
        val source = StubDriveTokenSource("owner@gmail.com", null)

        assertNull("a blank token is as unusable as a missing one", uploadPlanWith(source))
        val outcome = DriveBackupProtocol.noTokenOutcome()
        assertTrue(outcome is SyncOutcome.Skipped)
        assertFalse(outcome is SyncOutcome.CloudPushed)
    }

    @Test
    fun aStubHoldingATokenLetsTheProtocolBuildTheCreatePost() = runBlocking {
        val source = StubDriveTokenSource("owner@gmail.com", "ya29.a0AfB_byC")
        assertEquals("owner@gmail.com", source.currentAccountName)

        val plan = uploadPlanWith(source)

        assertTrue("a token-bearing source must not fall into the no-token branch", plan != null)
        plan as DriveBackupProtocol.UploadPlan
        assertEquals("POST", plan.method)
        assertTrue(plan.createsNewFile)
        assertEquals(DriveBackupProtocol.createUploadUrl(), plan.url)
        assertTrue(plan.url.contains("uploadType=multipart"))
    }

    @Test
    fun aTokenAlsoLetsTheProtocolReplaceTheFileAlreadyInTheAccount() = runBlocking {
        val source = StubDriveTokenSource("owner@gmail.com", "ya29.a0AfB_byC")
        val existingId = "1AbcD_-xyz.001"

        val plan = uploadPlanWith(source, existingFileId = existingId)

        assertTrue("a second backup is a replace, not a duplicate", plan?.createsNewFile == false)
        plan as DriveBackupProtocol.UploadPlan
        assertEquals("PATCH", plan.method)
        assertEquals(DriveBackupProtocol.updateUploadUrl(existingId), plan.url)
        assertTrue("the patch has to target the id the appData listing returned",
            plan.url.contains("/$existingId?"))
    }

    @Test
    fun theScopeTheCallerAsksForIsTheScopeThatReachesTheProvider() = runBlocking {
        val source = StubDriveTokenSource("owner@gmail.com", "ya29.a0AfB_byC")

        assertEquals("a token is returned for whatever scope was asked, unchanged",
            "ya29.a0AfB_byC", source.accessToken(DriveBackupProtocol.APP_DATA_SCOPE))
        assertEquals(DriveBackupProtocol.APP_DATA_SCOPE, source.lastRequestedScope)
        assertEquals("https://www.googleapis.com/auth/drive.appdata", DriveBackupProtocol.APP_DATA_SCOPE)
    }
}
