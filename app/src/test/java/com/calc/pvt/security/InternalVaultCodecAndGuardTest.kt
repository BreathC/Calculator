package com.calc.pvt.security

import com.calc.pvt.engine.BrandSignatureHelper
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InternalVaultCodecAndGuardTest {

    @Test
    fun codec_decodesAllInternalSecretsIdenticallyAndFast() {
        val startNs = System.nanoTime()

        assertEquals("2732842", InternalVaultCodec.signatureTrigger())
        assertEquals("Powered by BreathC", InternalVaultCodec.signatureText())
        assertEquals("https://open.er-api.com/v6/latest/USD", InternalVaultCodec.fxPrimaryUrl())
        assertEquals("https://api.exchangerate-api.com/v4/latest/USD", InternalVaultCodec.fxFallbackUrl())
        assertEquals("https://api.gold-api.com/price/XAU", InternalVaultCodec.metalXauUrl())
        assertEquals("https://api.gold-api.com/price/XAG", InternalVaultCodec.metalXagUrl())
        assertEquals("AndroidKeyStore", InternalVaultCodec.keystoreProvider())
        assertEquals("calc_notes_vault_aes256_v1", InternalVaultCodec.keystoreAlias())
        assertEquals("AES/GCM/NoPadding", InternalVaultCodec.aesGcmTransformation())
        assertEquals("PBKDF2WithHmacSHA256", InternalVaultCodec.pbkdf2Algorithm())
        assertEquals("calculator_notes_vault_prefs", InternalVaultCodec.notesPrefsName())
        assertEquals("notes_vault.enc", InternalVaultCodec.notesVaultFile())
        assertEquals("vault_pin_hash", InternalVaultCodec.notesKeyPinHash())
        assertEquals("vault_pin_salt", InternalVaultCodec.notesKeyPinSalt())
        assertEquals("vault_biometric_enabled", InternalVaultCodec.notesKeyBioEnabled())
        assertEquals("com.calc.pvt", InternalVaultCodec.expectedPackageName())
        val certSha256 = InternalVaultCodec.expectedReleaseCertSha256()
        assertEquals(32, certSha256.size)
        val hexSha256 = certSha256.joinToString(":") { "%02X".format(it) }
        assertEquals(
            "D9:6C:04:94:C3:2D:1E:01:34:7A:3D:E7:72:EF:38:99:EF:14:7F:60:51:06:F6:28:5F:3F:60:94:44:71:4C:C1",
            hexSha256
        )

        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000.0
        assertTrue("Decoding took too long: ${elapsedMs}ms", elapsedMs < 50.0)
    }

    @Test
    fun codec_encodeDecodeRoundTripAndConstantTimeBrandCheck() {
        val payload = "Sample-Secret-Payload-2732842-✓".toByteArray(Charsets.UTF_8)
        val encoded = InternalVaultCodec.encodeBytes(payload)
        assertArrayEquals(payload, InternalVaultCodec.decodeBytes(encoded))

        assertTrue(InternalVaultCodec.matchesSignatureTrigger("2732842"))
        assertFalse(InternalVaultCodec.matchesSignatureTrigger("2732843"))
        assertFalse(InternalVaultCodec.matchesSignatureTrigger("02732842"))

        val match = BrandSignatureHelper.checkOnEquals("2732842", isCleanInput = true)
        assertTrue(match is BrandSignatureHelper.CheckResult.SignatureMatch)
        val sig = match as BrandSignatureHelper.CheckResult.SignatureMatch
        assertEquals("Powered by BreathC", sig.message)
        assertFalse(sig.saveToHistory)
    }

    @Test
    fun releaseIntegrityGuard_verifiesPackageDebuggableAndSigningHash() {
        val realCert = ByteArray(32) { (it + 1).toByte() }
        val wrongCert = ByteArray(32) { (it + 2).toByte() }

        assertTrue(
            ReleaseIntegrityGuard.evaluateSnapshot(
                actualPackageName = "com.calc.pvt",
                isFlagDebuggable = false,
                actualSigningCertSha256List = listOf(realCert),
                expectedPackageName = "com.calc.pvt",
                expectedReleaseCertSha256 = realCert
            )
        )

        // Repackaged package name fails
        assertFalse(
            ReleaseIntegrityGuard.evaluateSnapshot(
                actualPackageName = "com.fake.calc",
                isFlagDebuggable = false,
                actualSigningCertSha256List = listOf(realCert),
                expectedPackageName = "com.calc.pvt",
                expectedReleaseCertSha256 = realCert
            )
        )

        // FLAG_DEBUGGABLE set fails
        assertFalse(
            ReleaseIntegrityGuard.evaluateSnapshot(
                actualPackageName = "com.calc.pvt",
                isFlagDebuggable = true,
                actualSigningCertSha256List = listOf(realCert),
                expectedPackageName = "com.calc.pvt",
                expectedReleaseCertSha256 = realCert
            )
        )

        // Mismatched signing cert fails
        assertFalse(
            ReleaseIntegrityGuard.evaluateSnapshot(
                actualPackageName = "com.calc.pvt",
                isFlagDebuggable = false,
                actualSigningCertSha256List = listOf(wrongCert),
                expectedPackageName = "com.calc.pvt",
                expectedReleaseCertSha256 = realCert
            )
        )

        // Empty cert list fails
        assertFalse(
            ReleaseIntegrityGuard.evaluateSnapshot(
                actualPackageName = "com.calc.pvt",
                isFlagDebuggable = false,
                actualSigningCertSha256List = emptyList(),
                expectedPackageName = "com.calc.pvt",
                expectedReleaseCertSha256 = realCert
            )
        )
    }
}
