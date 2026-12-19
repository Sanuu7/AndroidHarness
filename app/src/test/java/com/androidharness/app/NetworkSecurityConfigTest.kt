package com.androidharness.app

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element

/**
 * Apps targeting Android 7+ ignore CA certificates the user installs in Settings
 * unless the network security config opts in, which left on-premise providers
 * behind a private CA unreachable (#169). These checks fail if the opt-in is
 * dropped or the file stops being wired into the manifest.
 */
class NetworkSecurityConfigTest {
    private val config = File("src/main/res/xml/network_security_config.xml")
    private val manifest = File("src/main/AndroidManifest.xml")

    @Test
    fun manifestWiresTheNetworkSecurityConfig() {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(manifest)
        val application = doc.getElementsByTagName("application").item(0) as Element
        assertEquals(
            "@xml/network_security_config",
            application.getAttribute("android:networkSecurityConfig"),
        )
    }

    @Test
    fun userInstalledCertificatesAreTrustedAndCleartextStaysAllowed() {
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(config)
        val base = doc.getElementsByTagName("base-config").item(0) as Element
        assertEquals("true", base.getAttribute("cleartextTrafficPermitted"))

        val certificates = doc.getElementsByTagName("certificates")
        val anchors = (0 until certificates.length)
            .map { (certificates.item(it) as Element).getAttribute("src") }
            .toSet()
        assertEquals(setOf("system", "user"), anchors)
    }
}
