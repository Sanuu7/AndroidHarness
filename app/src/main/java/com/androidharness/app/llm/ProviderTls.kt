package com.androidharness.app.llm

import java.security.cert.CertificateExpiredException
import java.security.cert.CertificateNotYetValidException
import javax.net.ssl.SSLPeerUnverifiedException

/**
 * Turns the platform's certificate verdicts into words a person can act on.
 *
 * A provider behind a private CA fails the TLS handshake with
 * "Trust anchor for certification path not found". Apps targeting Android 7+
 * ignore the anchors a user installs unless the network security config opts in
 * (see res/xml/network_security_config.xml, #169), so this verdict is exactly
 * what that user meets. The bare class name says nothing about the fix, and the
 * retry policy treats every [java.io.IOException] as a dropped connection, so
 * the same hopeless handshake was attempted three more times before the text
 * reached the screen.
 */
object ProviderTls {
    enum class Verdict { UNTRUSTED, HOSTNAME, EXPIRED }

    // Every pattern names the certificate: "token expired at" or "key not yet
    // valid" from a provider is about credentials, not TLS.
    private val EXPIRED = Regex(
        "certificate (has )?expired|certificate (is )?not (yet )?valid|certificate not valid until|" +
            "timestamp check failed",
        RegexOption.IGNORE_CASE,
    )

    private val HOSTNAME = Regex(
        "hostname .*not verified|certificate .*does not match|certificate not valid for|" +
            "no subject alternative|no name matching",
        RegexOption.IGNORE_CASE,
    )

    private val UNTRUSTED = Regex(
        "trust anchor|certification path|pkix path building|unable to find valid certification|" +
            "certificate_unknown|self[- ]signed certificate",
        RegexOption.IGNORE_CASE,
    )

    /**
     * The certificate verdict behind [cause] (walking its cause chain) or
     * behind [message] alone, since several providers flatten a connection
     * failure into an in-stream error and drop the exception.
     */
    fun verdict(cause: Throwable?, message: String? = cause?.message): Verdict? {
        var c = cause
        var depth = 0
        while (c != null && depth++ < 8) {
            // The server answered, so the handshake already succeeded.
            if (c is ApiException) return null
            if (c is SSLPeerUnverifiedException) return Verdict.HOSTNAME
            if (c is CertificateExpiredException || c is CertificateNotYetValidException) return Verdict.EXPIRED
            text(c.message)?.let { return it }
            c = c.cause
        }
        return text(message)
    }

    private fun text(message: String?): Verdict? {
        val m = message ?: return null
        return when {
            EXPIRED.containsMatchIn(m) -> Verdict.EXPIRED
            HOSTNAME.containsMatchIn(m) -> Verdict.HOSTNAME
            UNTRUSTED.containsMatchIn(m) -> Verdict.UNTRUSTED
            else -> null
        }
    }

    fun explanation(verdict: Verdict): String = when (verdict) {
        Verdict.UNTRUSTED ->
            "TLS failed: the server's certificate is not trusted on this device. If the server uses a " +
                "private certificate authority, install that CA certificate in Settings > Security > " +
                "Encryption & credentials > Install a certificate > CA certificate, then try again."
        Verdict.HOSTNAME ->
            "TLS failed: the server's certificate does not cover the host in the base URL. Use the " +
                "name printed on the certificate, or issue a certificate for this address, then try again."
        Verdict.EXPIRED ->
            "TLS failed: the server's certificate has expired or is not valid yet. Renew it on the " +
                "server, then try again. Also check the device date and time."
    }

    /** A plain sentence for a certificate verdict, or null when the failure is something else. */
    fun explain(cause: Throwable?, message: String? = cause?.message): String? =
        verdict(cause, message)?.let(::explanation)

    /** Failure text for a settings check: the explanation first, the exception's own words otherwise. */
    fun failureMessage(cause: Throwable, fallback: String): String =
        explain(cause) ?: cause.message?.takeIf { it.isNotBlank() } ?: fallback
}
