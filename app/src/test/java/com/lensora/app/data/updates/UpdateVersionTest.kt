package com.lensora.app.data.updates

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVersionTest {

    @Test
    fun `numeric components are compared, not strings`() {
        assertTrue(isNewerVersion("1.0.2", "1.0.10"))
        assertFalse(isNewerVersion("1.0.10", "1.0.2"))
    }

    @Test
    fun `shorter versions are padded with zeros`() {
        assertTrue(isNewerVersion("1.2", "1.2.1"))
        assertFalse(isNewerVersion("1.2.0", "1.2"))
    }

    @Test
    fun `equal versions are not newer`() {
        assertFalse(isNewerVersion("1.0.2", "1.0.2"))
    }
}
