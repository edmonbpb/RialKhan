package com.rialkhan.app.ui.viewmodel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudOffBackupTest {
    @Test fun `with the cloud lane off no cloud backup is allowed`() {
        assertFalse(cloudBackupAllowed(cloudEnabled = false))
    }

    @Test fun `with the cloud lane on cloud backup is allowed`() {
        assertTrue(cloudBackupAllowed(cloudEnabled = true))
    }
}
