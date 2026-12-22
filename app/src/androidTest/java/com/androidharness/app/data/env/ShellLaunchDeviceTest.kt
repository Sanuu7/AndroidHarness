package com.androidharness.app.data.env

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.androidharness.app.HarnessApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Android 11's setsid used to end slow commands early with exit 0 and no output (#155). */
@RunWith(AndroidJUnit4::class)
class ShellLaunchDeviceTest {
    private val c get() = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as HarnessApp).container

    @Test fun slowCommandsKeepOutputAndExitCodeAndTimeoutsEndThem() = runBlocking {
        val dir = c.appContext.cacheDir
        val slow = c.shellRouter.run("sleep 2; echo late; exit 3", dir, 15_000, 4_000)
        assertEquals("late", slow.rawOutput.trim())
        assertEquals(3, slow.exitCode)
        assertFalse(slow.timedOut)

        val mark = java.io.File(dir, "shell-launch-${System.nanoTime()}")
        val stopped = c.shellRouter.run("sleep 3; touch '${mark.path}'", dir, 1_000, 4_000)
        assertTrue(stopped.timedOut)
        Thread.sleep(3_500)
        assertFalse("The timed-out command kept running", mark.exists())
    }
}
