package com.androidharness.app.llm

import java.io.IOException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The text a provider certificate failure produces, and the verdict the retry
 * policy reads. Issue #169: a private CA the device trusts showed up as
 * "Trust anchor for certification path not found" and was retried three times.
 */
class ProviderTlsTest {

    @Test
    fun `untrusted anchor names the setting that fixes it`() {
        val e = SSLHandshakeException(
            "java.security.cert.CertPathValidatorException: Trust anchor for certification path not found.",
        )
        assertEquals(ProviderTls.Verdict.UNTRUSTED, ProviderTls.verdict(e))
        val text = ProviderTls.failureMessage(e, "Connection failed")
        assertTrue(text, text.contains("CA certificate"))
        assertTrue(text, text.contains("not trusted on this device"))
    }

    @Test
    fun `hostname mismatch is its own verdict`() {
        val e = SSLHandshakeException(
            "Hostname api.internal.example not verified:\n    certificate: CN=intranet\n    DN: CN=api",
        )
        assertEquals(ProviderTls.Verdict.HOSTNAME, ProviderTls.verdict(e))
        assertTrue(ProviderTls.failureMessage(e, "Connection failed").contains("base URL"))
    }

    @Test
    fun `missing subject alternative name counts as a hostname mismatch`() {
        val e = SSLHandshakeException("No subject alternative DNS name matching api.local found.")
        assertEquals(ProviderTls.Verdict.HOSTNAME, ProviderTls.verdict(e))
    }

    @Test
    fun `expired certificate is reported as expired, not untrusted`() {
        val e = SSLHandshakeException(
            "java.security.cert.CertificateExpiredException: Certificate expired at Wed Jan 01 00:00:00 GMT 2025",
        )
        assertEquals(ProviderTls.Verdict.EXPIRED, ProviderTls.verdict(e))
        assertTrue(ProviderTls.failureMessage(e, "Connection failed").contains("expired"))
    }

    @Test
    fun `wrapped causes are unwrapped`() {
        val e = IOException("stream failed", SSLHandshakeException("Trust anchor for certification path not found"))
        assertEquals(ProviderTls.Verdict.UNTRUSTED, ProviderTls.verdict(e))
    }

    @Test
    fun `stream errors that lose the exception are explained from their text`() {
        assertEquals(
            ProviderTls.Verdict.UNTRUSTED,
            ProviderTls.verdict(null, "SSL handshake failed: Trust anchor for certification path not found"),
        )
    }

    @Test
    fun `an ordinary connection failure keeps its own words`() {
        val e = IOException("Connection reset by peer")
        assertNull(ProviderTls.verdict(e))
        assertEquals("Connection reset by peer", ProviderTls.failureMessage(e, "Connection failed"))
        assertEquals("Connection failed", ProviderTls.failureMessage(IOException(), "Connection failed"))
    }

    @Test
    fun `provider messages about expired credentials are not certificate verdicts`() {
        listOf(
            "jwt expired at 2026-12-01T10:00:00Z",
            "Your API key expired at midnight. Create a new key.",
            "This key is not yet valid for this model",
            "Session expired at 10:00, please sign in again",
        ).forEach { text ->
            assertNull(text, ProviderTls.verdict(null, text))
            assertNull(text, ProviderTls.explain(IOException(text)))
        }
    }

    @Test
    fun `a server reply is never blamed on the certificate`() {
        val e = ApiException(401, "Certificate expired at Wed Jan 01 00:00:00 GMT 2025")
        assertNull(ProviderTls.verdict(e))
        assertEquals(e.message, ProviderTls.failureMessage(e, "Connection failed"))
    }

    @Test
    fun `expired and not yet valid certificates are read from their exception types`() {
        val expired = SSLHandshakeException("handshake failed").apply {
            initCause(java.security.cert.CertificateExpiredException())
        }
        val early = SSLHandshakeException("handshake failed").apply {
            initCause(java.security.cert.CertificateNotYetValidException())
        }
        assertEquals(ProviderTls.Verdict.EXPIRED, ProviderTls.verdict(expired))
        assertEquals(ProviderTls.Verdict.EXPIRED, ProviderTls.verdict(early))
        assertEquals(ProviderTls.Verdict.EXPIRED, ProviderTls.verdict(null, "Certificate not valid until Fri Jan 01 2027"))
    }
}
