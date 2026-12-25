package com.androidharness.app.plugins

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.io.File
import java.util.UUID

/**
 * A command-line tool a plugin's skills run, built from the plugin's own source: a Python project with
 * [project.scripts] or an npm package with bin entries. [source] is the folder inside the bundle that holds it.
 */
data class PluginTool(val name: String, val runtime: String, val source: String, val commands: List<String>) {
    /** Linux packages the tool needs before it can install. */
    val packages: List<String> get() = if (runtime == "python") listOf("python", "python-pip") else listOf("nodejs", "npm")
    val runtimeLabel: String get() = if (runtime == "python") "Python" else "Node.js"
}

/** Where one tool of an installed plugin stands. [state] is one of the [PluginToolStatus] constants. */
@Serializable
data class PluginToolStatus(val name: String, val state: String, val message: String = "", val checkedAt: Long = 0) {
    val ready get() = state == READY
    companion object {
        const val READY = "ready"
        const val FAILED = "failed"
        const val MISSING = "missing"
        /** The plugin updated by itself; the tool still runs the version installed before. */
        const val OUTDATED = "outdated"
    }
}

/** Finds the tools a skill collection's skills call, from the packaging files next to them. */
object PluginToolDetector {
    private val commandName = Regex("[A-Za-z0-9_][A-Za-z0-9_.-]{0,63}")
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * A tool is offered only when [texts] (the skills and instructions the agent reads) name one of its commands,
     * so a repository's development tooling is never installed by accident.
     */
    fun detect(root: File, texts: List<String>): List<PluginTool> {
        val found = listOfNotNull(python(root), node(root))
        return found.mapNotNull { tool ->
            val used = tool.commands.filter { command -> texts.any { mentions(it, command) } }
            if (used.isEmpty()) null else tool.copy(commands = (used + (tool.commands - used.toSet())).distinct())
        }
    }

    internal fun mentions(text: String, command: String): Boolean =
        Regex("(?<![A-Za-z0-9_.-])" + Regex.escape(command) + "(?![A-Za-z0-9_-])").containsMatchIn(text)

    internal fun python(root: File): PluginTool? {
        val file = root.resolve("pyproject.toml").takeIf { it.isFile && it.length() <= 512 * 1024 } ?: return null
        val sections = toml(runCatching { file.readText() }.getOrNull() ?: return null)
        val name = sections["project"]?.get("name") ?: sections["tool.poetry"]?.get("name") ?: return null
        val commands = (sections["project.scripts"]?.keys.orEmpty() + sections["tool.poetry.scripts"]?.keys.orEmpty())
            .filter(commandName::matches).distinct()
        if (commands.isEmpty()) return null
        return PluginTool(PluginAdapter.sanitizeName(name, "tool"), "python", ".", commands)
    }

    internal fun node(root: File): PluginTool? {
        val file = root.resolve("package.json").takeIf { it.isFile && it.length() <= 1024 * 1024 } ?: return null
        val pkg = runCatching { json.parseToJsonElement(file.readText()).jsonObject }.getOrNull() ?: return null
        val name = (pkg["name"] as? JsonPrimitive)?.contentOrNull ?: return null
        val commands = when (val bin = pkg["bin"]) {
            is JsonPrimitive -> listOf(name.substringAfterLast('/'))
            is JsonObject -> bin.keys.toList()
            else -> emptyList()
        }.filter(commandName::matches).distinct()
        if (commands.isEmpty()) return null
        return PluginTool(PluginAdapter.sanitizeName(name, "tool"), "node", ".", commands)
    }

    /** The string values of a TOML file by section. Arrays, tables in lines and multi-line strings are skipped. */
    internal fun toml(text: String): Map<String, Map<String, String>> {
        val sections = linkedMapOf<String, LinkedHashMap<String, String>>()
        var current = ""
        val header = Regex("^\\[\\s*([A-Za-z0-9_.\"-]+)\\s*]\\s*(#.*)?$")
        val pair = Regex("^(\"[^\"]+\"|'[^']+'|[A-Za-z0-9_.-]+)\\s*=\\s*(\"((?:[^\"\\\\]|\\\\.)*)\"|'([^']*)')\\s*(#.*)?$")
        text.lineSequence().map(String::trim).forEach { line ->
            header.find(line)?.let { current = it.groupValues[1].replace("\"", ""); return@forEach }
            val match = pair.find(line) ?: return@forEach
            val key = match.groupValues[1].trim('"', '\'')
            val value = match.groupValues[3].ifEmpty { match.groupValues[4] }
            sections.getOrPut(current) { linkedMapOf() }[key] = value
        }
        return sections
    }

    /** The tools a manifest declares, checked the same way for generated and hand-written manifests. */
    fun read(root: File, manifest: com.androidharness.app.config.ConfigValue): List<PluginTool> {
        val field = manifest["tools"] ?: return emptyList()
        require(field.json is JsonArray) { "tools must be an array." }
        return field.items.map { item ->
            val name = item["name"]?.string().orEmpty()
            val runtime = item["runtime"]?.string().orEmpty()
            val source = item["source"]?.string()?.ifBlank { "." } ?: "."
            val commands = item["commands"]?.items.orEmpty().mapNotNull { it.string() }
            require(Regex("[a-z0-9][a-z0-9-]{0,63}").matches(name)) { "A plugin tool needs a lowercase name: $name" }
            require(runtime == "python" || runtime == "node") { "Plugin tool $name needs the python or node runtime." }
            require(commands.isNotEmpty() && commands.all(commandName::matches)) { "Plugin tool $name needs command names." }
            val folder = if (source == ".") root else PluginManifest.path(root, source)
            require(folder.isDirectory) { "Plugin tool $name has no source folder: $source" }
            PluginTool(name, runtime, source, commands.distinct())
        }.distinctBy { it.name }
    }

    fun toJson(tools: List<PluginTool>): JsonArray = buildJsonArray {
        tools.forEach { tool -> add(buildJsonObject {
            put("name", tool.name); put("runtime", tool.runtime); put("source", tool.source)
            put("commands", buildJsonArray { tool.commands.forEach { add(it) } })
        }) }
    }
}

/**
 * Installs a plugin's tools into their own folder, outside the plugin's checked files, and puts a small launcher
 * for each command in a bin folder the agent's shell adds to PATH. Each tool installs from a copy of the plugin's
 * source, so the build never writes into the plugin, and replaces the previous install only once it succeeded.
 */
object PluginTools {
    const val TIMEOUT_MINUTES = 20L
    /**
     * The Linux environment's Python names its compiler x86_64-linux-android-clang (or the aarch64 one), which the
     * clang package does not install. Plain clang is the same compiler, so native dependencies build when it exists.
     */
    private val BUILD_ENVIRONMENT = mapOf("CC" to "clang", "CXX" to "clang++")
    private const val CHECK_SECONDS = 60L
    private fun quote(value: String) = PluginInstallers.quote(value)

    /** The folder one plugin's tools live in. Plugin names are already lowercase letters, digits and '-'. */
    fun folder(root: File, plugin: String): File = root.resolve(PluginAdapter.sanitizeName(plugin, "plugin"))

    /** The launcher folders of a plugin's installed tools, for the agent's PATH. */
    fun bins(root: File, plugin: String, tools: List<String>? = null): List<String> =
        folder(root, plugin).listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith('.') && (tools == null || it.name in tools) }
            .sortedBy { it.name }.map { it.resolve("bin") }.filter { it.isDirectory && it.listFiles().orEmpty().isNotEmpty() }.map { it.absolutePath }

    /** The install command, shown before installing and then run. [source] and [target] are paths. */
    fun command(tool: PluginTool, source: String, target: String): String = when (tool.runtime) {
        "python" -> "python3 -m pip install --disable-pip-version-check --no-input --no-warn-script-location --target ${quote("$target/lib")} ${quote(source)}"
        else -> "npm install --prefix ${quote(target)} --install-links --omit=dev --no-audit --no-fund --no-update-notifier ${quote(source)}"
    }
    /** How the preview names the command before any folder exists. */
    fun preview(tool: PluginTool): String = command(tool, if (tool.source == ".") "<plugin>" else "<plugin>/${tool.source}", "<tools>/${tool.name}")
        .replace("'", "")

    /**
     * Installs [tool] from [bundle] for [plugin] and checks that its first command runs. Never throws for an install
     * that failed: the returned status says why. Only cancellation escapes.
     */
    suspend fun install(runtime: PluginRuntime, root: File, plugin: String, bundle: File, tool: PluginTool, output: (String) -> Unit = {}): PluginToolStatus {
        val now = System.currentTimeMillis()
        val home = folder(root, plugin).apply { mkdirs() }
        val staging = home.resolve(".staging-${UUID.randomUUID()}")
        try {
            val source = if (tool.source == ".") bundle else PluginManifest.path(bundle, tool.source)
            require(source.isDirectory) { "The tool's source folder is missing." }
            val copy = staging.resolve("source")
            PluginArchives.copyLocal(source, copy)
            val target = staging.resolve("tool").apply { mkdirs() }
            val work = staging.resolve("work").apply { mkdirs() }
            output("Installing ${tool.name}")
            val result = PluginInstallers.execute(runtime, command(tool, copy.absolutePath, target.absolutePath), work, TIMEOUT_MINUTES,
                environment = BUILD_ENVIRONMENT, output = output)
            if (result.code != 0) return PluginToolStatus(tool.name, PluginToolStatus.FAILED, failure(tool, result), now)
            // Only a finished install replaces the one the agent may be using.
            val final = home.resolve(tool.name)
            val previous = home.resolve(".old-${UUID.randomUUID()}")
            if (final.exists()) require(final.renameTo(previous)) { "The previous install of ${tool.name} could not be replaced." }
            require(target.renameTo(final)) { "The tool could not be moved into place." }
            previous.deleteRecursively()
            val written = launchers(tool, final)
            if (written.isEmpty()) return PluginToolStatus(tool.name, PluginToolStatus.FAILED,
                "${tool.name} installed, but none of its commands (${tool.commands.joinToString(", ")}) were found.", now)
            output("Checking ${tool.commands.first()}")
            return verify(runtime, tool, final, staging, now)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { return PluginToolStatus(tool.name, PluginToolStatus.FAILED, e.message ?: e.javaClass.simpleName, now) }
        finally { staging.deleteRecursively() }
    }

    /** Runs the first command with --version, then --help, through its launcher. Either exiting 0 counts. */
    suspend fun verify(runtime: PluginRuntime, tool: PluginTool, folder: File, scratch: File, now: Long = System.currentTimeMillis()): PluginToolStatus {
        val launcher = folder.resolve("bin/${tool.commands.first()}")
        if (!launcher.isFile) return PluginToolStatus(tool.name, PluginToolStatus.FAILED, "The ${tool.commands.first()} command is missing.", now)
        var last: PluginInstallers.Execution? = null
        for (flag in listOf("--version", "--help")) {
            val result = PluginInstallers.execute(runtime, "sh ${quote(launcher.absolutePath)} $flag", folder, timeoutSeconds = CHECK_SECONDS,
                home = scratch.resolve("home"), cache = scratch.resolve("cache"))
            if (result.code == 0) {
                val first = result.log.lineSequence().map(String::trim).firstOrNull(String::isNotEmpty).orEmpty().take(200)
                return PluginToolStatus(tool.name, PluginToolStatus.READY, first, now)
            }
            last = result
        }
        return PluginToolStatus(tool.name, PluginToolStatus.FAILED,
            "${tool.commands.first()} installed but does not run on this phone.\n\n" + last?.log.orEmpty().trim().takeLast(1500), now)
    }

    private const val NO_COMPILER = " because the Linux environment has no working C compiler."
    internal fun failure(tool: PluginTool, result: PluginInstallers.Execution): String {
        val log = result.log.trim()
        // pip: "Failed to build brotli pycryptodomex", or one "Failed building wheel for x" line per package.
        val unbuilt = (Regex("(?m)^\\s*Failed to build ((?:[A-Za-z0-9_.-]+ ?)+)$").findAll(log).flatMap { it.groupValues[1].trim().split(' ') } +
            Regex("Failed building wheel for ([A-Za-z0-9_.-]+)").findAll(log).map { it.groupValues[1] }).distinct().toList()
        val compiling = Regex("(?i)running build_ext|fatal error:|\\.c -o |\\b(clang|gcc|cc1|c\\+\\+)\\b|gyp ERR").containsMatchIn(log)
        val noCompiler = Regex("(?i)(Permission denied|No such file or directory|not found): '?[A-Za-z0-9_.-]*(clang|gcc|cc|c\\+\\+)'?").containsMatchIn(log)
        val names = if (unbuilt.size == 1) unbuilt[0] else unbuilt.dropLast(1).joinToString(", ") + " and " + unbuilt.lastOrNull()
        val reason = when {
            result.code == null -> "The install did not finish within $TIMEOUT_MINUTES minutes."
            Regex("(?i)command not found|No such file or directory").containsMatchIn(log.lineSequence().take(3).joinToString("\n")) ->
                "${tool.runtimeLabel} is not installed in the Linux environment."
            compiling && unbuilt.isNotEmpty() -> "$names ${if (unbuilt.size == 1) "has" else "have"} to be compiled for this phone, and that failed" +
                (if (noCompiler) NO_COMPILER else ".")
            compiling -> "${tool.name} or one of its dependencies has to be compiled for this phone, and that failed" + (if (noCompiler) NO_COMPILER else ".")
            Regex("(?i)Temporary failure in name resolution|ENOTFOUND|Network is unreachable|ConnectionError|ECONNRESET").containsMatchIn(log) ->
                "The install could not reach the package registry. Check the connection and try again."
            Regex("(?i)No matching distribution|Could not find a version|ETARGET|notarget").containsMatchIn(log) ->
                "A dependency of ${tool.name} has no version that installs here."
            unbuilt.isNotEmpty() -> "$names could not be built."
            Regex("(?i)subprocess-exited-with-error|could not build wheels|Failed to build").containsMatchIn(log) -> "${tool.name} could not be built from its source."
            else -> "The install exited with code ${result.code}."
        }
        // The lines that say what went wrong, not the build chatter before them.
        val errors = log.lineSequence().map(String::trim).filter { Regex("(?i)^(error|ERROR|npm ERR!|gyp ERR!)|error:|Failed to build").containsMatchIn(it) }
            .distinct().toList().takeLast(8)
        val detail = errors.ifEmpty { log.lineSequence().toList().takeLast(8) }.joinToString("\n").takeLast(1500)
        return if (detail.isBlank()) reason else "$reason\n\n$detail"
    }

    /** Writes one launcher per command the install produced. Returns the commands written. */
    internal fun launchers(tool: PluginTool, folder: File): List<String> {
        val bin = folder.resolve("bin").apply { deleteRecursively(); mkdirs() }
        val scripts: Map<String, String> = when (tool.runtime) {
            "python" -> {
                val lib = folder.resolve("lib")
                lib.resolve("bin").listFiles().orEmpty().filter { it.isFile && Regex("[A-Za-z0-9_][A-Za-z0-9_.-]*").matches(it.name) }
                    .associate { script ->
                        val python = runCatching { script.bufferedReader().use { it.readLine() } }.getOrNull()?.let { it.startsWith("#!") && "python" in it } == true
                        script.name to ("PYTHONPATH=${quote(lib.absolutePath)}\${PYTHONPATH:+\":\$PYTHONPATH\"} exec " +
                            (if (python) "python3 " else "") + "${quote(script.absolutePath)} \"\$@\"")
                    }
            }
            else -> folder.resolve("node_modules/.bin").listFiles().orEmpty().filter { Regex("[A-Za-z0-9_][A-Za-z0-9_.-]*").matches(it.name) }
                .mapNotNull { link -> runCatching { link.canonicalFile }.getOrNull()?.takeIf { it.isFile }?.let { link.name to it } }
                .associate { (name, script) ->
                    val node = runCatching { script.bufferedReader().use { it.readLine() } }.getOrNull()?.let { !it.startsWith("#!") || "node" in it } != false
                    name to "exec ${if (node) "node " else ""}${quote(script.absolutePath)} \"\$@\""
                }
        }
        // The plugin's own commands come first; the rest are its dependencies' commands, which it may call itself.
        scripts.forEach { (name, line) -> bin.resolve(name).writeText("#!/bin/sh\n$line\n") }
        return tool.commands.filter { bin.resolve(it).isFile }
    }

    /** Deletes the tool folders of plugins that are no longer installed. */
    fun prune(root: File, installed: Set<String>) {
        val keep = installed.map { PluginAdapter.sanitizeName(it, "plugin") }.toSet()
        root.listFiles().orEmpty().filter { it.isDirectory && it.name !in keep }.forEach { it.deleteRecursively() }
    }

    /**
     * Statuses for [tools] when they were not installed this time. After an update a tool that was installed before
     * keeps running its old version, so it is [PluginToolStatus.OUTDATED]; any other is [PluginToolStatus.MISSING].
     */
    fun pending(tools: List<PluginTool>, previous: List<PluginToolStatus>): List<PluginToolStatus> = tools.map { tool ->
        val old = previous.firstOrNull { it.name == tool.name }
        if (old != null && old.state in setOf(PluginToolStatus.READY, PluginToolStatus.OUTDATED))
            old.copy(state = PluginToolStatus.OUTDATED, message = "The plugin updated. Install the tool again to match it. Until then the previous version runs.")
        else PluginToolStatus(tool.name, PluginToolStatus.MISSING, "Not installed yet.")
    }
}
