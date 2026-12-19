package com.androidharness.app.tools

/**
 * TLS trust for the shell tier (Bug 1): the Termux-prefix userspace has no
 * CA bundle wired up (/etc/ssl is empty and no env var points at one), so
 * curl/python/node stall on certificate verification while plain HTTP works.
 *
 * The app ships Mozilla's CA bundle as an APK asset. [ensureInstalled]
 * materializes it once per build into the toolchain prefix, where every
 * spawned shell can read it, and [envVars] returns the standard variables
 * that point each TLS stack at it:
 *
 *  - SSL_CERT_FILE / CURL_CA_BUNDLE: curl, OpenSSL-based tools
 *  - REQUESTS_CA_BUNDLE / SSL_CERT_FILE: python requests + urllib/ssl
 *  - GIT_SSL_CAINFO: git https clones
 *  - NODE_EXTRA_CA_CERTS: node
 *  - JAVAX_NET_SSL_TRUSTSTORE: java/jdk tools expecting a JKS keystore,
 *    provisioned separately by EnvStatusTool/bootstrap when a JDK exists
 *
 * The anchors a user installs (Settings > Security > Install a certificate)
 * are appended to the same file. The app trusts them at the platform level
 * through res/xml/network_security_config.xml (#169), and the shell tier reads
 * only this bundle, so without the merge `curl` and `git` keep failing on a
 * private CA that the app itself already accepts.
 */
object NetTls {

    /** Asset path of the PEM bundle inside the APK. */
    const val ASSET_PATH = "net/mozilla-ca-bundle.pem"

    /** On-device location inside the toolchain prefix. */
    const val BUNDLE_RELATIVE_PATH = "etc/tls/cacert.pem"

    /**
     * OpenSSL config shipped in the prefix. Termux builds bake
     * `/data/data/com.termux/...` into every OpenSSL-based tool, and when the
     * Termux app is installed that path is EACCES rather than missing, which
     * Node treats as a fatal startup error ("OpenSSL configuration error").
     * Exporting this keeps node, curl and friends on their own prefix copy.
     */
    const val OPENSSL_CONF_RELATIVE_PATH = "etc/tls/openssl.cnf"

    /**
     * Copies the bundled asset plus the user's own CA certificates into the
     * prefix when the result changed. Idempotent; safe to call from any thread
     * before shell launches. A certificate installed after this point shows up
     * in the shell tier on the next app start.
     */
    fun ensureInstalled(prefixDir: java.io.File, context: android.content.Context) {
        ensureInstalled(
            prefixDir,
            openAsset = { context.assets.open(ASSET_PATH) },
            userCertificates = { userCertificatesPem() },
        )
    }

    /**
     * Core implementation with injectable asset opener so JVM unit tests
     * can run it without an Android device. No user certificates are merged.
     */
    fun ensureInstalled(prefixDir: java.io.File, openAsset: () -> java.io.InputStream) {
        ensureInstalled(prefixDir, openAsset, userCertificates = { "" })
    }

    fun ensureInstalled(
        prefixDir: java.io.File,
        openAsset: () -> java.io.InputStream,
        userCertificates: () -> String,
    ) {
        val target = java.io.File(prefixDir, BUNDLE_RELATIVE_PATH)
        try {
            val asset = openAsset().use { it.readBytes() }
            // A certificate store that refuses to open must not cost the base
            // bundle: only the user anchors are skipped.
            val user = runCatching { userCertificates() }.getOrDefault("")
                .trim().takeIf { it.isNotEmpty() }
            // The asset already ends with a newline; keep one blank line
            // between the Mozilla block and the user's own anchors.
            val expected = if (user == null) asset else asset + "\n$user\n".toByteArray()
            if (target.isFile && target.length() == expected.size.toLong() &&
                checksumOf(target) == checksum(expected)
            ) return

            target.parentFile?.mkdirs()
            target.writeBytes(expected)
        } catch (_: Exception) {
            // No asset or unwritable prefix: leave whatever exists in place;
            // callers still export the vars and the system store may work.
        }
    }

    /**
     * PEM of every CA certificate the user installed on this device, or an
     * empty string when there are none (or the platform denies the store).
     * Aliases are sorted so the bundle is byte-stable between starts.
     */
    fun userCertificatesPem(): String = try {
        val store = java.security.KeyStore.getInstance("AndroidCAStore").apply { load(null, null) }
        store.aliases().toList()
            .filter { it.startsWith("user:") }
            .sorted()
            .mapNotNull { store.getCertificate(it) as? java.security.cert.X509Certificate }
            .joinToString("") { pem(it) }
    } catch (_: Exception) {
        ""
    }

    private fun pem(cert: java.security.cert.X509Certificate): String =
        java.util.Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(cert.encoded)
            .let { "-----BEGIN CERTIFICATE-----\n$it\n-----END CERTIFICATE-----\n" }

    private fun checksumOf(f: java.io.File): String = try {
        checksum(f.readBytes())
    } catch (_: Exception) {
        ""
    }

    private fun checksum(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    /**
     * Standard TLS variables pointing at [bundlePath]. Exported by every
     * shell tier so all clients verify against the same anchors by default.
     */
    fun envVars(bundlePath: String): Map<String, String> = mapOf(
        "SSL_CERT_FILE" to bundlePath,
        "CURL_CA_BUNDLE" to bundlePath,
        "REQUESTS_CA_BUNDLE" to bundlePath,
        "GIT_SSL_CAINFO" to bundlePath,
        "NODE_EXTRA_CA_CERTS" to bundlePath,
    )
}
