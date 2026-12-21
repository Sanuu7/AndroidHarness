package com.androidharness.app.data.env

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClangToolchainTest {
    /** bin/x86_64-linux-android-clang from Termux clang 21, after extraction pointed its shebang at the shell-tier copy. */
    private val body = "if [ \"\$1\" != \"-cc1\" ]; then\n" +
        "\"\$(dirname \$0)/clang\" --target=\"x86_64-linux-android24\" \"\$@\"\n" +
        "else\n# Target is already an argument.\n\"\$(dirname \$0)/clang\" \"\$@\"\nfi\n"
    private val extracted = "#!/data/local/tmp/androidharness/com.androidharness.app/linux/bin/bash\n$body"

    @Test fun `target-named compiler wrappers run under the system shell`() {
        assertEquals("#!/system/bin/sh\n$body", ClangToolchain.rewriteWrapper("x86_64-linux-android-clang", extracted))
        assertEquals("#!/system/bin/sh\n$body", ClangToolchain.rewriteWrapper("aarch64-linux-android-clang++", extracted))
        assertEquals("#!/system/bin/sh\n$body", ClangToolchain.rewriteWrapper("armv7a-linux-androideabi-gcc", extracted))
        assertEquals("#!/system/bin/sh\n$body", ClangToolchain.rewriteWrapper("i686-linux-android-cpp", extracted))
    }

    @Test fun `a rewritten wrapper is left alone`() {
        assertNull(ClangToolchain.rewriteWrapper("x86_64-linux-android-clang", "#!/system/bin/sh\n$body"))
    }

    @Test fun `other scripts keep their shebang`() {
        assertNull(ClangToolchain.rewriteWrapper("x86_64-linux-android-ld", extracted))
        assertNull(ClangToolchain.rewriteWrapper("clang", extracted))
        assertNull(ClangToolchain.rewriteWrapper("x86_64-linux-android-clang", "#!/bin/bash\necho no target here\n"))
        assertNull(ClangToolchain.rewriteWrapper("x86_64-linux-android-clang", "\u007fELF --target="))
    }

    @Test fun `the config points the sysroot at links back into the prefix`() {
        assertTrue(ClangToolchain.CONFIG.lines().contains("--sysroot=<CFGDIR>/../${ClangToolchain.SYSROOT}"))
        // Links resolve from share/harness-sysroot/usr to the prefix root, and never into share/ itself.
        ClangToolchain.SYSROOT_LINKS.forEach { (path, target) ->
            val resolved = java.io.File("/p/${ClangToolchain.SYSROOT}/$path").parentFile!!.resolve(target).normalize().path
            assertEquals("/p/${path.removePrefix("usr/")}", resolved)
        }
        assertTrue(ClangToolchain.isConfigFile("clang++.cfg"))
        assertFalse(ClangToolchain.isConfigFile("clang"))
    }
}
