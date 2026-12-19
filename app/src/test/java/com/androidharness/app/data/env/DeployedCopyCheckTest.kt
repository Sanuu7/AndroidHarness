package com.androidharness.app.data.env

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Runs the real shell fragments with the host's /bin/sh (#189). */
class DeployedCopyCheckTest {

    @get:Rule val tmp = TemporaryFolder()

    private data class Run(val exit: Int, val stdout: String, val stderr: String)

    private fun sh(script: String, env: Map<String, String> = emptyMap()): Run {
        val pb = ProcessBuilder("/bin/sh", "-c", script)
        pb.environment().apply {
            remove("HARNESS_TMP_LIB")
            remove("HARNESS_TMP_BIN")
            remove("LD_LIBRARY_PATH")
            put("PATH", "/usr/bin:/bin")
            putAll(env)
        }
        val p = pb.start()
        val out = p.inputStream.bufferedReader().readText()
        val err = p.errorStream.bufferedReader().readText()
        return Run(p.waitFor(), out, err)
    }

    private fun probe(linux: File, name: String, body: String) {
        File(linux, "bin").mkdirs()
        File(linux, "bin/$name").apply {
            writeText("#!/bin/sh\n$body\n")
            setExecutable(true)
        }
    }

    @Test
    fun `a copy whose probes start passes`() {
        val linux = tmp.newFolder("linux")
        probe(linux, "bash", "echo 'GNU bash'; exit 0")
        probe(linux, "mkdir", "echo 'mkdir (GNU coreutils)'; exit 0")

        val r = sh("${DeployedCopyCheck.script(linux.path)} && echo OK")

        assertEquals(0, r.exit)
        assertEquals("OK", r.stdout.trim())
    }

    @Test
    fun `a probe that cannot link fails the check and names the library`() {
        val linux = tmp.newFolder("linux")
        probe(linux, "bash", "exit 0")
        probe(
            linux, "mkdir",
            "echo 'CANNOT LINK EXECUTABLE \"mkdir\": library \"libandroid-support.so\" not found' >&2; exit 1",
        )

        val r = sh("${DeployedCopyCheck.script(linux.path)} && echo OK")

        assertEquals(3, r.exit)
        assertTrue(r.stdout.isEmpty())
        val failure = DeployedCopyCheck.failure(r.stderr)!!
        assertTrue(failure, failure.startsWith("bin/mkdir: CANNOT LINK EXECUTABLE"))
        assertTrue(failure, "libandroid-support.so" in failure)
    }

    @Test
    fun `probes get the copy's own lib directory`() {
        val linux = tmp.newFolder("with space's")
        probe(linux, "bash", "[ \"\$LD_LIBRARY_PATH\" = '${linux.path.replace("'", "'\\''")}/lib' ] || { echo wrong >&2; exit 1; }")

        assertEquals(0, sh(DeployedCopyCheck.script(linux.path)).exit)
    }

    @Test
    fun `missing probes are skipped`() {
        val linux = tmp.newFolder("linux")
        probe(linux, "bash", "exit 0")

        assertEquals(0, sh(DeployedCopyCheck.script(linux.path)).exit)
    }

    @Test
    fun `failure is null without the mark`() {
        assertNull(DeployedCopyCheck.failure("tar: short read"))
        assertNull(DeployedCopyCheck.failure(null))
    }

    @Test
    fun `a request without deployed paths keeps the stock PATH and library path`() {
        val wrapper = "${ToolchainPathExports.ld()}; ${ToolchainPathExports.bin()}; " +
            "echo \"\$PATH|\${LD_LIBRARY_PATH:-unset}\""

        assertEquals("/usr/bin:/bin|unset", sh(wrapper).stdout.trim())
    }

    @Test
    fun `a toolchain request gets the deployed bin and lib first`() {
        val wrapper = "${ToolchainPathExports.ld()}; ${ToolchainPathExports.bin()}; " +
            "echo \"\$PATH|\$LD_LIBRARY_PATH\""
        val env = mapOf("HARNESS_TMP_LIB" to "/d/linux/lib", "HARNESS_TMP_BIN" to "/d/linux/bin", "LD_LIBRARY_PATH" to "/x")

        assertEquals("/d/linux/bin:/usr/bin:/bin|/x:/d/linux/lib", sh(wrapper, env).stdout.trim())
    }
}
