package com.androidharness.app.tools

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.androidharness.app.HarnessApp
import com.androidharness.app.workspace.FileFs
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Uses the app's real Linux environment, installing the core packages first when there is none. */
@RunWith(AndroidJUnit4::class)
class PkgRemoveDeviceTest {
    private val c get() = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as HarnessApp).container
    private fun args(name: String) = buildJsonObject { put("packages", buildJsonArray { add(JsonPrimitive(name)) }) }

    @Test fun installedPackageIsRemovedAndProtectedOnesStay() = runBlocking {
        val env = c.linuxEnv
        if (!env.isReady) env.install(env.corePackages).getOrThrow()
        val name = "tree"
        assumeTrue("$name is already in use", !env.installedContains(name))
        val root = File(c.appContext.cacheDir, "pkg-remove-${System.nanoTime()}").apply { mkdirs() }
        try {
            val ctx = ToolContext(FileFs(File(root, "a").apply { mkdirs() }))
            val other = ToolContext(FileFs(File(root, "b").apply { mkdirs() }))
            val install = PkgInstallTool(env).execute(args(name), ctx)
            assertTrue(install.output, install.ok)
            val binary = File(env.prefix, "bin/$name")
            assertTrue(binary.exists())

            val foreign = PkgRemoveTool(env).execute(args(name), other)
            assertFalse(foreign.output, foreign.ok)
            assertTrue(foreign.output, foreign.output.contains("Kept for ${ctx.workspace.displayPath}"))
            assertTrue(binary.exists())

            val removed = PkgRemoveTool(env).execute(args(name), ctx)
            assertTrue(removed.output, removed.ok)
            assertFalse(binary.exists())
            assertFalse(env.installedContains(name))

            val required = PkgRemoveTool(env).execute(args("bash"), ctx)
            assertFalse(required.ok)
            assertTrue(required.output, required.output.contains("Required by the app toolchain"))
            assertTrue(env.isReady && File(env.prefix, "bin/bash").exists())

            val (process, _) = env.startShell("pkg uninstall $name 2>&1", root)
            val output = process.inputStream.bufferedReader().readText()
            assertEquals(output, 1, process.waitFor())
            assertTrue(output, output.contains("pkg_remove"))
            assertFalse(output, output.contains("com.termux"))
        } finally { root.deleteRecursively() }
    }
}
