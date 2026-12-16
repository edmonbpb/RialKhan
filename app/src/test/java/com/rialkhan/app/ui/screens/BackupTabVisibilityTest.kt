package com.rialkhan.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class BackupTabVisibilityTest {
    @Test fun `with the cloud lane off only the local card shows`() {
        assertEquals(listOf(BackupCard.Local), visibleBackupCards(cloudEnabled = false))
    }

    @Test fun `with the cloud lane on both cards show`() {
        assertEquals(listOf(BackupCard.Local, BackupCard.GoogleDrive), visibleBackupCards(cloudEnabled = true))
    }
}
