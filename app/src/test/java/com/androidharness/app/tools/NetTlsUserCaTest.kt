package com.androidharness.app.tools

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Issue #169 made the app trust the CA certificates a user installs. The shell
 * tier reads its own PEM bundle instead of the platform store, so curl, git,
 * python and node there would still reject a private CA unless those anchors
 * are merged into that bundle.
 */
class NetTlsUserCaTest {
    private val asset = "-----BEGIN CERTIFICATE-----\nAAAA\n-----END CERTIFICATE-----\n"
    private val first = "-----BEGIN CERTIFICATE-----\nBBBB\n-----END CERTIFICATE-----"
    private val second = "-----BEGIN CERTIFICATE-----\nCCCC\n-----END CERTIFICATE-----"

    private fun prefix() = kotlin.io.path.createTempDirectory("nettls-user-ca").toFile()

    private fun bundle(prefix: File): String = File(prefix, NetTls.BUNDLE_RELATIVE_PATH).readText()

    @Test
    fun `user anchors follow the bundled ones`() {
        val prefix = prefix()
        try {
            NetTls.ensureInstalled(prefix, { asset.byteInputStream() }, { first })
            assertEquals(asset + "\n" + first + "\n", bundle(prefix))
        } finally {
            prefix.deleteRecursively()
        }
    }

    @Test
    fun `repeated installs never duplicate anchors`() {
        val prefix = prefix()
        try {
            repeat(3) { NetTls.ensureInstalled(prefix, { asset.byteInputStream() }, { first }) }
            assertEquals(2, bundle(prefix).split("BBBB").size)
        } finally {
            prefix.deleteRecursively()
        }
    }

    @Test
    fun `a removed certificate leaves the bundle`() {
        val prefix = prefix()
        try {
            NetTls.ensureInstalled(prefix, { asset.byteInputStream() }, { first })
            NetTls.ensureInstalled(prefix, { asset.byteInputStream() }, { second })
            val text = bundle(prefix)
            assertFalse("stale anchor must be gone", text.contains("BBBB"))
            assertTrue(text.contains("CCCC"))
            assertEquals(asset + "\n" + second + "\n", text)
        } finally {
            prefix.deleteRecursively()
        }
    }

    @Test
    fun `no user certificates keeps the asset byte for byte`() {
        val prefix = prefix()
        try {
            NetTls.ensureInstalled(prefix, { asset.byteInputStream() }, { "  " })
            assertEquals(asset, bundle(prefix))
        } finally {
            prefix.deleteRecursively()
        }
    }

    @Test
    fun `a device without that certificate store degrades to the bundled anchors`() {
        // Plain JVM has no AndroidCAStore; the merge must not throw or invent anchors.
        assertEquals("", NetTls.userCertificatesPem())
    }
}
