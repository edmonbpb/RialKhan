package com.rialkhan.app.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudFeaturesTest {
    @Test fun `the cloud lane ships off`() {
        assertFalse(CloudFeatures.ENABLED)
    }

    @Test fun `with the lane off the entry never shows the account gate`() {
        assertFalse(showsAccountGate(cloudEnabled = false))
    }

    @Test fun `with the lane on the entry still shows the account gate`() {
        assertTrue(showsAccountGate(cloudEnabled = true))
    }
}
