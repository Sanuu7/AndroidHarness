package com.androidharness.app.plugins

import com.androidharness.app.config.ConfigPlugin
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PluginToolsTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun file(root: File, path: String, text: String) = root.resolve(path).apply { parentFile.mkdirs(); writeText(text) }
    private fun skill(name: String, body: String) = "---\nname: $name\ndescription: Use this skill to read websites.\n---\n$body\n"
    private fun adapt(root: File): PluginContents {
        val result = PluginAdapter.adapt(root, PluginOrigin("github", "owner/repo"), "fallback")
        return PluginManifest.inspect(result.root)
    }
    private val pyproject = """
        [project]
        name = "Agent-Reach"  # the package
        version = "1.6.2"
        dependencies = [
            "requests>=2.28",
        ]

        [project.scripts]
        agent-reach = "agent_reach.cli:main"
        "agent-reach-dev" = 'agent_reach.dev:main'

        [tool.ruff]
        line-length = 100
    """.trimIndent()

    @Test fun `a skill that runs its repository's python command gets that tool`() {
        val root = tmp.newFolder()
        file(root, "pyproject.toml", pyproject)
        file(root, "agent_reach/cli.py", "def main(): pass\n")
        file(root, "agent_reach/skill/SKILL.md", skill("agent-reach", "Run `agent-reach read <url>` to read a page."))
        val contents = adapt(root)
        assertEquals(listOf("agent-reach"), contents.skills)
        val tool = contents.tools.single()
        assertEquals("agent-reach", tool.name)
        assertEquals("python", tool.runtime)
        assertEquals(".", tool.source)
        // The command the skill names comes first; it is the one that gets checked.
        assertEquals(listOf("agent-reach", "agent-reach-dev"), tool.commands)
        assertTrue(contents.runtimes.containsAll(listOf("python", "python-pip")))
    }

    @Test fun `packaging the skills never mention is not installed`() {
        val root = tmp.newFolder()
        file(root, "pyproject.toml", pyproject)
        file(root, "package.json", """{"name":"dev-tools","bin":{"lint-all":"bin/lint.js"}}""")
        file(root, "skills/reader/SKILL.md", skill("reader", "Use your own fetch tool. The agent-reach-like helpers are not needed."))
        assertTrue(adapt(root).tools.isEmpty())
    }

    @Test fun `npm bin entries become a node tool`() {
        val root = tmp.newFolder()
        file(root, "package.json", """{"name":"@scope/site-cli","version":"2.0.0","bin":"dist/cli.js"}""")
        file(root, "skills/site/SKILL.md", skill("site", "Call site-cli publish to deploy."))
        val tool = adapt(root).tools.single()
        assertEquals("site-cli", tool.name)
        assertEquals("node", tool.runtime)
        assertEquals(listOf("site-cli"), tool.commands)
        assertEquals(listOf("nodejs", "npm"), tool.packages)
    }

    @Test fun `a command is matched as a whole word`() {
        assertTrue(PluginToolDetector.mentions("run agent-reach channels", "agent-reach"))
        assertTrue(PluginToolDetector.mentions("`agent-reach`.", "agent-reach"))
        assertFalse(PluginToolDetector.mentions("run agent-reacher", "agent-reach"))
        assertFalse(PluginToolDetector.mentions("my-agent-reach tool", "agent-reach"))
    }

    @Test fun `toml values are read by section`() {
        val sections = PluginToolDetector.toml(pyproject)
        assertEquals("Agent-Reach", sections["project"]?.get("name"))
        assertEquals(setOf("agent-reach", "agent-reach-dev"), sections["project.scripts"]?.keys)
        assertNull(sections["project"]?.get("dependencies"))
    }

    @Test fun `a hand-written manifest's tools are checked`() {
        val root = tmp.newFolder()
        file(root, "skills/a/SKILL.md", skill("a", "Run thing."))
        file(root, "plugin.json", """{"name":"p","skills":["skills"],"tools":[{"name":"thing","runtime":"ruby","commands":["thing"]}]}""")
        val error = assertThrows(IllegalArgumentException::class.java) { PluginManifest.inspect(root) }
        assertTrue(error.message!!.contains("python or node"))
        file(root, "plugin.json", """{"name":"p","skills":["skills"],"tools":[{"name":"thing","runtime":"python","source":"../x","commands":["thing"]}]}""")
        assertThrows(IllegalArgumentException::class.java) { PluginManifest.inspect(root) }
        file(root, "plugin.json", """{"name":"p","skills":["skills"],"tools":[{"name":"thing","runtime":"python","commands":["thing"]}]}""")
        assertEquals("thing", PluginManifest.inspect(root).tools.single().name)
    }

    @Test fun `python launchers run each script with the tool's own packages`() {
        val folder = tmp.newFolder("agent-reach")
        file(folder, "lib/bin/agent-reach", "#!/data/x/bin/python3.12\nimport sys\n")
        file(folder, "lib/bin/yt-dlp", "#!/data/x/bin/python3.12\nimport sys\n")
        file(folder, "lib/bin/helper", "\u007fELF")
        val tool = PluginTool("agent-reach", "python", ".", listOf("agent-reach"))
        assertEquals(listOf("agent-reach"), PluginTools.launchers(tool, folder))
        val launcher = folder.resolve("bin/agent-reach").readText()
        assertTrue(launcher.startsWith("#!/bin/sh\n"))
        assertTrue(launcher.contains("PYTHONPATH=${folder.resolve("lib").absolutePath}"))
        assertTrue(launcher.contains("exec python3 ${folder.resolve("lib/bin/agent-reach").absolutePath} \"\$@\""))
        // A dependency's command is there too; a script that is not Python runs as itself.
        assertTrue(folder.resolve("bin/yt-dlp").isFile)
        assertFalse(folder.resolve("bin/helper").readText().contains("python3"))
        // The agent's shell runs the launcher with sh.
        assertEquals("sh", com.androidharness.app.tools.PluginBinPath.runner(folder.resolve("bin/agent-reach")))
    }

    @Test fun `a tool whose command did not install is reported`() {
        val folder = tmp.newFolder("t")
        file(folder, "lib/bin/other", "#!/usr/bin/python3\n")
        assertTrue(PluginTools.launchers(PluginTool("t", "python", ".", listOf("t")), folder).isEmpty())
    }

    @Test fun `only declared tools with launchers reach PATH, and uninstalled plugins lose theirs`() {
        val root = tmp.newFolder("tools")
        file(root, "reader/agent-reach/bin/agent-reach", "#!/bin/sh\n")
        file(root, "reader/old-tool/bin/old", "#!/bin/sh\n")
        root.resolve("reader/empty/bin").mkdirs()
        file(root, "reader/.staging-1/tool/bin/x", "#!/bin/sh\n")
        file(root, "gone/t/bin/t", "#!/bin/sh\n")
        assertEquals(listOf(root.resolve("reader/agent-reach/bin").absolutePath), PluginTools.bins(root, "reader", listOf("agent-reach", "empty")))
        PluginTools.prune(root, setOf("reader"))
        assertFalse(root.resolve("gone").exists())
        assertTrue(root.resolve("reader/agent-reach").exists())
    }

    @Test fun `an update in the background keeps a working tool but marks it older`() {
        val tools = listOf(PluginTool("a", "python", ".", listOf("a")), PluginTool("b", "node", ".", listOf("b")))
        val statuses = PluginTools.pending(tools, listOf(PluginToolStatus("a", PluginToolStatus.READY, "a 1.0", 5)))
        assertEquals(PluginToolStatus.OUTDATED, statuses[0].state)
        assertEquals(5L, statuses[0].checkedAt)
        assertEquals(PluginToolStatus.MISSING, statuses[1].state)
    }

    @Test fun `a failed build names the packages and the missing compiler`() {
        val log = """
            Building wheel for pycryptodomex (pyproject.toml): started
                  running build_ext
                  x86_64-linux-android-clang -fPIC -c src/MD2.c -o build/MD2.o
                  error: [Errno 13] Permission denied: 'x86_64-linux-android-clang'
                  [end of output]
              note: This error originates from a subprocess, and is likely not a problem with pip.
              ERROR: Failed building wheel for pycryptodomex
            Successfully built agent-reach pyyaml
            Failed to build brotli pycryptodomex
            error: failed-wheel-build-for-install
        """.trimIndent()
        val message = PluginTools.failure(PluginTool("agent-reach", "python", ".", listOf("agent-reach")), PluginInstallers.Execution(1, log))
        assertTrue(message, message.startsWith("brotli and pycryptodomex have to be compiled for this phone, and that failed because the Linux environment has no working C compiler."))
        assertTrue(message.contains("Failed to build brotli pycryptodomex"))
        assertFalse(message.contains("running build_ext"))
    }

    @Test fun `a source that does not build is not called a compile failure`() {
        val log = """
            error: subprocess-exited-with-error
            error: Multiple top-level packages discovered in a flat-layout: ['skills', 'hello_tool'].
            ERROR: Failed to build 'file:///data/tools/hello-tools/.staging-1/source' when getting requirements to build wheel
        """.trimIndent()
        val message = PluginTools.failure(PluginTool("hello-tools", "python", ".", listOf("hello-tool")), PluginInstallers.Execution(1, log))
        assertTrue(message, message.startsWith("hello-tools could not be built from its source.\n\n"))
        assertTrue(message.contains("Multiple top-level packages"))
        val offline = PluginTools.failure(PluginTool("t", "python", ".", listOf("t")), PluginInstallers.Execution(1,
            "error: subprocess-exited-with-error\nERROR: Could not install: Temporary failure in name resolution"))
        assertTrue(offline, offline.startsWith("The install could not reach the package registry."))
    }

        @Test fun `the preview shows the exact install command`() {
        assertEquals("python3 -m pip install --disable-pip-version-check --no-input --no-warn-script-location --target <tools>/agent-reach/lib <plugin>",
            PluginTools.preview(PluginTool("agent-reach", "python", ".", listOf("agent-reach"))))
        assertTrue(PluginTools.preview(PluginTool("cli", "node", "packages/cli", listOf("cli"))).startsWith("npm install --prefix <tools>/cli "))
    }

    @Test fun `a plugin owns the launchers of its tools for workspace trust`() {
        val plugin = ConfigPlugin("reader", "", emptySet(), root = "/data/plugins/packages/x", bins = listOf("/data/plugins/tools/reader/agent-reach/bin"))
        assertTrue(plugin.owns("/data/plugins/packages/x/bin"))
        assertTrue(plugin.owns("/data/plugins/tools/reader/agent-reach/bin"))
        assertFalse(plugin.owns("/data/plugins/tools/other/t/bin"))
    }
}
