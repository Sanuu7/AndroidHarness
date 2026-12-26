package com.androidharness.app.data.env

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageRepositoriesTest {

    private val x11List = """
        # The x11 termux repository, with cloudflare cache
        deb https://packages-cf.termux.dev/apt/termux-x11/ x11 main
        # The x11 termux repository, without cloudflare cache
        # deb https://packages.termux.dev/apt/termux-x11/ x11 main
    """.trimIndent()

    @Test
    fun `x11 repo list enables termux-x11`() {
        val sources = AptSources.parse(x11List)
        assertEquals(1, sources.size)
        val source = sources.single()
        assertEquals("https://packages-cf.termux.dev/apt/termux-x11", source.baseUrl)
        assertEquals("termux-x11", source.id)
        assertEquals("x11", source.suite)
        assertEquals("main", source.component)
        assertTrue(PackageRepositories.isTrusted(source))
        assertEquals(
            "dists/x11/main/binary-aarch64/Packages",
            source.indexPath("aarch64"),
        )
    }

    @Test
    fun `root and glibc repo lists parse their suites`() {
        val root = AptSources.parse("deb https://packages-cf.termux.dev/apt/termux-root/ root stable").single()
        assertEquals("termux-root", root.id)
        assertEquals("root", root.suite)
        assertEquals("stable", root.component)
        assertTrue(PackageRepositories.isTrusted(root))

        val glibc = AptSources.parse("deb https://packages.termux.dev/apt/termux-glibc/ glibc stable").single()
        assertEquals("termux-glibc", glibc.id)
        assertTrue(PackageRepositories.isTrusted(glibc))
    }

    @Test
    fun `sources from other hosts and unknown repos are not trusted`() {
        assertFalse(PackageRepositories.isTrusted(AptSource("https://evil.example/apt/termux-x11", "x11", "main")))
        assertFalse(PackageRepositories.isTrusted(AptSource("https://packages.termux.dev/apt/termux-hacked", "x11", "main")))
        assertFalse(PackageRepositories.isTrusted(AptSource("https://packages.termux.dev/apt/termux-main", "stable", "main")))
        assertTrue(AptSources.parse("deb http://packages.termux.dev/apt/termux-x11 x11 main").isEmpty())
        assertTrue(AptSources.parse("deb-src https://packages.termux.dev/apt/termux-x11 x11 main").isEmpty())
    }

    @Test
    fun `deb options and comments are skipped`() {
        val source = AptSources.parse("deb [arch=arm64] https://packages.termux.dev/apt/termux-x11 x11 main # comment").single()
        assertEquals("termux-x11", source.id)
        assertEquals("x11", source.suite)
    }

    @Test
    fun `issue 219 chromium is found once the x11 index is merged`() {
        val main = PackageIndex.parse(
            """
            Package: x11-repo
            Version: 8.4-1
            Depends: termux-keyring
            Filename: pool/main/x/x11-repo/x11-repo_8.4-1_all.deb
            Size: 1204
            SHA256: aa
            Description: Package repository containing X11 programs and libraries
            """.trimIndent()
        )
        assertTrue(PackageIndex.search(main, "chromium").isEmpty())

        val x11 = PackageIndex.parse(
            """
            Package: chromium
            Version: 159.0.8154.112
            Depends: atk, gtk3
            Filename: pool/main/c/chromium/chromium_159.0.8154.112_aarch64.deb
            Size: 163569276
            SHA256: bb
            Description: Chromium web browser

            Package: gtk3
            Version: 3.24
            Filename: pool/main/g/gtk3/gtk3_3.24_aarch64.deb
            Size: 1000
            SHA256: cc
            Description: Gtk+ 3
            """.trimIndent(),
            repository = "termux-x11",
        )

        val merged = PackageIndex.merge(main, listOf(x11))
        val hits = PackageIndex.search(merged, "chromium")
        assertEquals(listOf("chromium"), hits.map { it.name })
        assertEquals("termux-x11", hits.single().repository)
        assertEquals("termux-main", merged["x11-repo"]?.repository)
    }

    @Test
    fun `merge keeps termux-main entries when an extra repository lists the same name`() {
        val main = PackageIndex.parse(block("openssl", "3.5.0", "pool/main/o/openssl/openssl.deb"))
        val x11 = PackageIndex.parse(block("openssl", "3.4.0", "pool/main/o/openssl/openssl.deb"), repository = "termux-x11")
        val x11Only = PackageIndex.parse(block("chromium", "159", "pool/main/c/chromium/chromium.deb"), repository = "termux-x11")

        val merged = PackageIndex.merge(main, listOf(x11, x11Only))
        assertEquals("3.5.0", merged["openssl"]?.version)
        assertEquals("termux-main", merged["openssl"]?.repository)
        assertEquals("termux-x11", merged["chromium"]?.repository)
    }

    @Test
    fun `repo marker packages map to their repositories and official hosts`() {
        assertEquals("termux-x11", PackageRepositories.repositoryForMarker("x11-repo"))
        assertEquals("termux-root", PackageRepositories.repositoryForMarker("root-repo"))
        assertEquals("termux-glibc", PackageRepositories.repositoryForMarker("glibc-repo"))
        assertNull(PackageRepositories.repositoryForMarker("ripgrep"))
        assertEquals(
            listOf(
                "https://packages-cf.termux.dev/apt/termux-x11",
                "https://packages.termux.dev/apt/termux-x11",
            ),
            PackageRepositories.hosts("termux-x11"),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `an unknown repository has no hosts`() {
        PackageRepositories.hosts("termux-unknown")
    }

    @Test
    fun `search ranks an exact name before prefix matches`() {
        val index = PackageIndex.parse(
            """
            Package: carbonyl-host-tools
            Version: 1
            Filename: pool/main/c/carbonyl-host-tools.deb
            Size: 10
            SHA256: a
            Description: Host tools for carbonyl

            Package: carbonyl
            Version: 2
            Filename: pool/main/c/carbonyl.deb
            Size: 10
            SHA256: b
            Description: Chromium based browser
            """.trimIndent()
        )
        val hits = PackageIndex.search(index, "carbonyl")
        assertEquals(listOf("carbonyl", "carbonyl-host-tools"), hits.map { it.name })
    }

    private fun block(name: String, version: String, file: String) = """
        Package: $name
        Version: $version
        Filename: $file
        Size: 100
        SHA256: abc
        Description: $name package
    """.trimIndent()
}
