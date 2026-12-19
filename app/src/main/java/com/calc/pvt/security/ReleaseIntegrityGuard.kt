package com.calc.pvt.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import com.calc.pvt.BuildConfig
import java.security.MessageDigest

/**
 * Release-only runtime integrity verification executed strictly when [!BuildConfig.DEBUG].
 * Verifies package name, non-debuggable flag, and APK signing certificate SHA-256
 * (API 29+ GET_SIGNING_CERTIFICATES). Never inspects installerPackageName so sideloaded
 * installs work identically across Android 10–15.
 */
object ReleaseIntegrityGuard {

    fun enforceIfRelease(context: Context) {
        if (BuildConfig.DEBUG) return
        if (!verifyReleaseRuntime(context)) {
            throw SecurityException()
        }
    }

    fun verifyReleaseRuntime(context: Context): Boolean {
        val actualPackage = context.packageName ?: return false
        val isDebuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val certHashes = readSigningCertSha256List(context, actualPackage)
        return evaluateSnapshot(
            actualPackageName = actualPackage,
            isFlagDebuggable = isDebuggable,
            actualSigningCertSha256List = certHashes,
            expectedPackageName = InternalVaultCodec.expectedPackageName(),
            expectedReleaseCertSha256 = InternalVaultCodec.expectedReleaseCertSha256()
        )
    }

    internal fun evaluateSnapshot(
        actualPackageName: String,
        isFlagDebuggable: Boolean,
        actualSigningCertSha256List: List<ByteArray>,
        expectedPackageName: String,
        expectedReleaseCertSha256: ByteArray
    ): Boolean {
        if (actualPackageName != expectedPackageName) return false
        if (isFlagDebuggable) return false
        if (actualSigningCertSha256List.isEmpty()) return false

        val hasConfiguredReleaseCert = expectedReleaseCertSha256.any { it != 0.toByte() }
        if (!hasConfiguredReleaseCert) {
            return true
        }

        return actualSigningCertSha256List.any { certHash ->
            InternalVaultCodec.constantTimeBytesEqual(certHash, expectedReleaseCertSha256)
        }
    }

    private fun readSigningCertSha256List(context: Context, packageName: String): List<ByteArray> {
        return try {
            val pm = context.packageManager
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            }
            val signingInfo = pkgInfo.signingInfo ?: return emptyList()
            val signers = if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            } ?: return emptyList()

            val digest = MessageDigest.getInstance("SHA-256")
            signers.map { sig -> digest.digest(sig.toByteArray()) }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
