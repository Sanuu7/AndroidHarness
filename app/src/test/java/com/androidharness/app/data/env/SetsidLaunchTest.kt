package com.androidharness.app.data.env

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

class SetsidLaunchTest {
    @Test fun `only android 11 waits for its forked command`() {
        assertEquals(listOf("/system/bin/setsid", "-w"), SetsidLaunch.argv("/system/bin/setsid", 30))
        for (sdk in listOf(26, 29, 31, 36)) assertEquals(listOf("setsid"), SetsidLaunch.argv("setsid", sdk))
    }

    /** util-linux `setsid -f` always forks, which is what Android 11's setsid does. */
    private fun forked(script: String): Pair<Process, Int> {
        val bin = File("/usr/bin/setsid")
        assumeTrue(bin.canExecute() && File("/proc/self/stat").exists())
        val process = ProcessBuilder(bin.path, "-f", "-w", "sh", "-c", script).start()
        // Android's Process has no pid(), the JVM running this test does.
        return process to (Process::class.java.getMethod("pid").invoke(process) as Long).toInt()
    }

    @Test fun `a slow forked command keeps its output and exit code`() {
        val (process, _) = forked("sleep 1; echo 1.6.0; exit 3")
        assertEquals("1.6.0", process.inputStream.bufferedReader().readText().trim())
        assertEquals(3, process.waitFor())
    }

    @Test fun `the forked session is found and killing the groups ends every process`() {
        val (process, pid) = forked("sleep 61 & sleep 62")
        val session = SetsidLaunch.Session(pid, forks = true)
        val deadline = System.currentTimeMillis() + 5_000
        while (session.pending && System.currentTimeMillis() < deadline) { session.poll(); Thread.sleep(5) }
        val groups = session.groups()
        assertEquals(2, groups.size)
        assertEquals("The launcher goes last", pid, groups.last())
        fun members() = File("/proc").list().orEmpty().filter { it.toIntOrNull() != null }.count { name ->
            val f = runCatching { File("/proc/$name/stat").readText() }.getOrNull()?.substringAfterLast(") ")?.split(' ')
            f != null && f[0] != "Z" && f[3] == groups.first().toString()
        }
        assertTrue(members() >= 2)
        ProcessBuilder("sh", "-c", "kill -9 -${groups.first()}").start().waitFor()
        assertTrue("The launcher ends with its command", process.waitFor(5, TimeUnit.SECONDS))
        Thread.sleep(100)
        assertEquals(0, members())
    }

    @Test fun `other versions track only the launcher`() {
        val session = SetsidLaunch.Session(4242, forks = false)
        assertFalse(session.pending)
        assertEquals(listOf(4242), session.groups())
        assertEquals(emptyList<Int>(), SetsidLaunch.Session(null, forks = true).groups())
    }
}
