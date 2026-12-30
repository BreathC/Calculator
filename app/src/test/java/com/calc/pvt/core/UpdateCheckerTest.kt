package com.calc.pvt.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun isNewerVersion_handlesSemanticAndZeroPaddedVersionsStrictly() {
        assertTrue(UpdateChecker.isNewerVersion("0.03", "0.02"))
        assertTrue(UpdateChecker.isNewerVersion("v0.03", "0.02"))
        assertTrue(UpdateChecker.isNewerVersion("V1.0", "0.09"))
        assertTrue(UpdateChecker.isNewerVersion("1.0.0", "0.09"))
        assertTrue(UpdateChecker.isNewerVersion("0.02.1", "0.02"))

        assertFalse(UpdateChecker.isNewerVersion("0.02", "0.02"))
        assertFalse(UpdateChecker.isNewerVersion("v0.02", "0.02"))
        assertFalse(UpdateChecker.isNewerVersion("0.02.0", "0.02"))
        assertFalse(UpdateChecker.isNewerVersion("0.01", "0.02"))
    }

    @Test
    fun isNewerVersion_rejectsBlankAndPrereleaseTags() {
        assertFalse(UpdateChecker.isNewerVersion("", "0.02"))
        assertFalse(UpdateChecker.isNewerVersion("   ", "0.02"))
        assertFalse(UpdateChecker.isNewerVersion("abc", "0.02"))
        assertFalse(UpdateChecker.isNewerVersion("beta", "0.02"))
        assertFalse(UpdateChecker.isNewerVersion("v0.03-beta", "0.02"))
        assertFalse(UpdateChecker.isNewerVersion("v0.03-rc1", "0.02"))
        assertFalse(UpdateChecker.isNewerVersion(null, "0.02"))
    }

    @Test
    fun sanitizeReleaseUrl_allowsOnlyRepoPrefixAndFallsBackOtherwise() {
        val validUrl = "https://github.com/BreathC/Calculator/releases/tag/v0.03"
        assertEquals(validUrl, UpdateChecker.sanitizeReleaseUrl(validUrl))
        assertEquals(validUrl, UpdateChecker.sanitizeReleaseUrl("  $validUrl  "))

        assertEquals(
            UpdateChecker.FALLBACK_RELEASES_URL,
            UpdateChecker.sanitizeReleaseUrl("https://evil.example.com/BreathC/Calculator")
        )
        assertEquals(
            UpdateChecker.FALLBACK_RELEASES_URL,
            UpdateChecker.sanitizeReleaseUrl("http://github.com/BreathC/Calculator/releases")
        )
        assertEquals(
            UpdateChecker.FALLBACK_RELEASES_URL,
            UpdateChecker.sanitizeReleaseUrl("")
        )
        assertEquals(
            UpdateChecker.FALLBACK_RELEASES_URL,
            UpdateChecker.sanitizeReleaseUrl(null)
        )
    }
}
