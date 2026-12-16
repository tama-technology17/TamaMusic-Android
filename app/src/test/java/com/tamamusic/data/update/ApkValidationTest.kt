package com.tamamusic.data.update

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ApkValidationTest {

    private val installed = InstalledVersion(code = 14, name = "1.6.12")
    private val sha = "a".repeat(64)
    private val signer = "b".repeat(64)

    private fun update(
        versionCode: Long = 15,
        packageName: String = "com.tamamusic",
        signerSha256: String = signer,
        sizeBytes: Long = 3_000L,
        sha256: String = sha,
    ) = UpdateRelease(
        versionCode = versionCode,
        versionName = "1.6.13",
        packageName = packageName,
        apkAsset = "TamaMusic-1.6.13.apk",
        sizeBytes = sizeBytes,
        sha256 = sha256,
        signerSha256 = signerSha256,
        changelog = "Perbaikan.",
        publishedAt = "2026-12-16T10:00:00Z",
        downloadUrl = "https://github.com/tama-technology17/TamaMusic-Android/releases/download/v1.6.13/TamaMusic-1.6.13.apk",
        htmlUrl = null,
    )

    @Test
    fun sha256KnownVector() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            sha256Hex("abc".toByteArray()),
        )
    }

    @Test
    fun verifyApkFileAcceptsExactSizeAndChecksum() {
        val file = Files.createTempFile("tama-update", ".apk").toFile()
        try {
            file.writeBytes("abc".toByteArray())
            assertNull(
                verifyApkFile(
                    file = file,
                    expectedSize = 3L,
                    expectedSha256 = "BA7816BF8F01CFEA414140DE5DAE2223B00361A396177A9CB410FF61F20015AD",
                ),
            )
        } finally {
            file.delete()
        }
    }

    @Test
    fun verifyApkFileRejectsWrongSize() {
        val file = Files.createTempFile("tama-update", ".apk").toFile()
        try {
            file.writeBytes("abc".toByteArray())
            assertEquals(UpdateError.SIZE_MISMATCH, verifyApkFile(file, expectedSize = 4L, expectedSha256 = sha))
        } finally {
            file.delete()
        }
    }

    @Test
    fun verifyApkFileRejectsWrongChecksum() {
        val file = Files.createTempFile("tama-update", ".apk").toFile()
        try {
            file.writeBytes("abc".toByteArray())
            assertEquals(UpdateError.CHECKSUM_MISMATCH, verifyApkFile(file, expectedSize = 3L, expectedSha256 = sha))
        } finally {
            file.delete()
        }
    }

    @Test
    fun verifyApkFileRejectsMissingFile() {
        val missing = File(File(System.getProperty("java.io.tmpdir"), "tama-update-absent.kit"), "x.apk")
        assertEquals(UpdateError.SIZE_MISMATCH, verifyApkFile(missing, expectedSize = 3L, expectedSha256 = sha))
    }

    @Test
    fun validApkIdentityPasses() {
        val result = validateApkIdentity(
            identity = ApkIdentity("com.tamamusic", 15L, setOf(signer)),
            update = update(),
            installed = installed,
            installedSignerDigests = setOf(signer),
        )
        assertNull(result)
    }

    @Test
    fun differentPackageNameIsRejected() {
        assertEquals(
            UpdateError.PACKAGE_MISMATCH,
            validateApkIdentity(
                identity = ApkIdentity("com.other.app", 15L, setOf(signer)),
                update = update(),
                installed = installed,
                installedSignerDigests = setOf(signer),
            ),
        )
    }

    @Test
    fun versionMustBeHigherThanInstalledAndMatchMetadata() {
        assertEquals(
            UpdateError.VERSION_INVALID,
            validateApkIdentity(
                identity = ApkIdentity("com.tamamusic", 14L, setOf(signer)),
                update = update(),
                installed = installed,
                installedSignerDigests = setOf(signer),
            ),
        )
        assertEquals(
            UpdateError.VERSION_INVALID,
            validateApkIdentity(
                identity = ApkIdentity("com.tamamusic", 16L, setOf(signer)),
                update = update(versionCode = 15L),
                installed = installed,
                installedSignerDigests = setOf(signer),
            ),
        )
    }

    @Test
    fun signerMustMatchInstalledCertificateAndMetadata() {
        assertEquals(
            UpdateError.SIGNATURE_MISMATCH,
            validateApkIdentity(
                identity = ApkIdentity("com.tamamusic", 15L, setOf("c".repeat(64))),
                update = update(),
                installed = installed,
                installedSignerDigests = setOf(signer),
            ),
        )
        assertEquals(
            UpdateError.SIGNATURE_MISMATCH,
            validateApkIdentity(
                identity = ApkIdentity("com.tamamusic", 15L, setOf(signer)),
                update = update(signerSha256 = "d".repeat(64)),
                installed = installed,
                installedSignerDigests = setOf(signer),
            ),
        )
        assertEquals(
            UpdateError.SIGNATURE_MISMATCH,
            validateApkIdentity(
                identity = ApkIdentity("com.tamamusic", 15L, setOf(signer)),
                update = update(),
                installed = installed,
                installedSignerDigests = emptySet(),
            ),
        )
    }
}
