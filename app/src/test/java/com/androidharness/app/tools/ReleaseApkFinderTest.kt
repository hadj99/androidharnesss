package com.androidharness.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ReleaseApkFinderTest {
    private fun touch(file: File, bytes: Int = 16, modifiedAt: Long = 0): File {
        file.parentFile.mkdirs()
        file.writeBytes(ByteArray(bytes))
        if (modifiedAt > 0) file.setLastModified(modifiedAt)
        return file
    }

    @Test fun `finds gradle release apks and the script apk, newest first`() {
        val root = Files.createTempDirectory("apk-find").toFile()
        try {
            val now = System.currentTimeMillis()
            val release = touch(File(root, "app/build/outputs/apk/release/app-release.apk"), modifiedAt = now - 1_000)
            val script = touch(File(root, "build/com.example.game.apk"), modifiedAt = now - 5_000)
            touch(File(root, "app/build/outputs/apk/debug/app-debug.apk"), modifiedAt = now)
            touch(File(root, "app/build/outputs/apk/release/app-release-unsigned.apk"), modifiedAt = now)
            touch(File(root, "src/main/random.apk"), modifiedAt = now)
            touch(File(root, ".git/evil.apk"), modifiedAt = now)
            touch(File(root, "deep/a/b/c/d/e/too-deep.apk"), modifiedAt = now)

            val found = ReleaseApkFinder.find(root)
            assertEquals(
                listOf(release.absolutePath, script.absolutePath),
                found.map { it.file.absolutePath },
            )
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun `freshest refuses files from before the build started`() {
        val root = Files.createTempDirectory("apk-fresh").toFile()
        try {
            val started = System.currentTimeMillis()
            val stale = touch(File(root, "build/outputs/apk/release/old.apk"), modifiedAt = started - 60_000)
            val candidates = listOf(ReleaseApkFinder.Candidate(stale, stale.length(), stale.lastModified()))
            assertEquals(null, ReleaseApkFinder.freshest(candidates, started))

            val fresh = touch(File(root, "build/outputs/apk/release/new.apk"), modifiedAt = started + 1_000)
            val withFresh = candidates + ReleaseApkFinder.Candidate(fresh, fresh.length(), fresh.lastModified())
            assertEquals(fresh.absolutePath, ReleaseApkFinder.freshest(withFresh, started)?.file?.absolutePath)

            // Zero-byte outputs never count as a built app.
            val empty = touch(File(root, "build/outputs/apk/release/empty.apk"), bytes = 0, modifiedAt = started + 2_000)
            val withEmpty = withFresh + ReleaseApkFinder.Candidate(empty, 0, empty.lastModified())
            assertEquals(fresh.absolutePath, ReleaseApkFinder.freshest(withEmpty, started)?.file?.absolutePath)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun `a missing root finds nothing instead of failing`() {
        assertTrue(ReleaseApkFinder.find(File("does/not/exist")).isEmpty())
    }

    @Test fun `receipt sizes format like the card shows them`() {
        assertEquals("512 B", BuildReleaseApkTool.formatBytes(512))
        assertEquals("2.5 KB", BuildReleaseApkTool.formatBytes(2_560))
        assertEquals("12.0 MB", BuildReleaseApkTool.formatBytes(12L * 1024 * 1024))
        assertEquals("12.0 MB", BuildReleaseApkTool.receiptSize("Release APK built (12.0 MB, SHA-256 abc)."))
    }
}
