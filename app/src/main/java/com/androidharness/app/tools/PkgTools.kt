package com.androidharness.app.tools

import com.androidharness.app.data.env.LinuxEnvironmentManager
import com.androidharness.app.data.env.PackageRepositories
import com.androidharness.app.data.env.PkgMeta
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

class PkgInstallTool(
    private val isReady: () -> Boolean,
    private val installedPackages: () -> List<String>,
    private val installPackages: suspend (List<String>) -> Unit,
    private val installForWorkspace: (suspend (List<String>, String) -> Unit)? = null,
    private val installWithProgress: (suspend (List<String>, String, suspend (com.androidharness.app.data.env.PackageInstallStatus) -> Unit) -> Unit)? = null,
    /** Which of the given packages are marked installed but missing files on disk. */
    private val brokenPackages: (List<String>) -> List<String> = { emptyList() },
    /** Extra repositories currently enabled by their installed marker packages, e.g. `termux-x11`. */
    private val enabledRepositories: () -> List<String> = { emptyList() },
) : Tool {

    constructor(linuxEnv: LinuxEnvironmentManager) : this(
        isReady = { linuxEnv.isReady },
        installedPackages = { linuxEnv.installedPackages() },
        installPackages = { linuxEnv.install(it).getOrThrow() },
        installWithProgress = { packages, workspace, progress ->
            linuxEnv.install(packages, workspace, progress).getOrThrow()
            check(linuxEnv.isReady && packages.all(linuxEnv::installedContains)) { "Package installation did not complete. Check the Linux environment status." }
        },
        brokenPackages = { linuxEnv.brokenPackages(it) },
        enabledRepositories = { linuxEnv.enabledRepositoryIds() },
    )

    override val name = "pkg_install"
    override val description =
        "Install one or more packages from the Linux toolchain repository (e.g. 'ripgrep', 'jq', 'clang', 'rust', 'tmux', 'curl', 'tree', 'openjdk-17'). " +
        "Extra repositories are enabled by installing their marker package with this tool: 'x11-repo' (chromium, gtk3, X11 apps), " +
        "'root-repo', 'glibc-repo'. " +
        "Dependencies are resolved and installed automatically. " +
        "NOTE: Asks the user for approval before downloading packages, except in Full access mode."

    override val parametersSchema = Schema.obj(
        mapOf(
            "packages" to Schema.array(
                Schema.string("Package name to install"),
                "List of package names to install, e.g. [\"ripgrep\", \"jq\"]."
            ),
            "reason" to Schema.string("Short explanation of why these packages are needed for the current task."),
        ),
        required = listOf("packages"),
    )
    override val isReadOnly = false

    override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
        val remote = ctx.workspace as? com.androidharness.app.workspace.SshFs
        if (remote == null && !isReady()) {
            return ToolResult(false, "Linux environment is not ready or not installed. The environment must be installed first.")
        }
        val pkgs = when (val p = args["packages"]) {
            is JsonArray -> p.mapNotNull { (it as? JsonPrimitive)?.content?.trim() }.filter { it.isNotEmpty() }
            else -> listOfNotNull((args["package"] as? JsonPrimitive)?.content?.trim()).filter { it.isNotEmpty() }
        }
        if (pkgs.isEmpty()) {
            return ToolResult(false, "Missing package name(s) to install.")
        }

        if (remote != null) {
            require(pkgs.all { it.matches(Regex("[A-Za-z0-9][A-Za-z0-9+_.-]*")) }) { "Invalid package name" }
            val names = pkgs.joinToString(" ") { com.androidharness.app.workspace.sshQuote(it) }
            val result = remote.run("if command -v pkg >/dev/null; then pkg install -y $names; elif command -v apt-get >/dev/null; then apt-get install -y -- $names; else echo 'Install these packages with the host package manager'; exit 1; fi", timeoutMs = 600_000)
            return ToolResult(result.exitCode == 0, result.rawOutput + result.rawStderr + "\n" + result.note.orEmpty())
        }
        return try {
            val previouslyInstalled = installedPackages().toSet()
            when {
                installWithProgress != null -> installWithProgress.invoke(pkgs, ctx.workspace.displayPath, ctx.onPackageProgress)
                installForWorkspace != null -> installForWorkspace.invoke(pkgs, ctx.workspace.displayPath)
                else -> installPackages(pkgs)
            }
            val installed = installedPackages().toSet()
            check(pkgs.all { it in installed }) { "Package installation did not complete." }
            // The marker alone is not proof: a package can stay listed after its files are gone.
            val broken = brokenPackages(pkgs)
            if (broken.isNotEmpty()) {
                return ToolResult(false, "Package installation failed: ${broken.joinToString(", ")} " +
                    "${if (broken.size == 1) "is" else "are"} marked installed, but files are still missing after the reinstall. " +
                    "Check the Linux environment in Settings, or report this.")
            }
            val newlyInstalled = pkgs.filter { it !in previouslyInstalled }
            val reused = pkgs.filter { it in previouslyInstalled }
            ToolResult(
                ok = true,
                output = buildList {
                    if (newlyInstalled.isNotEmpty()) add("Successfully installed: ${newlyInstalled.joinToString(", ")}.")
                    if (reused.isNotEmpty()) add("Already installed, files checked on disk: ${reused.joinToString(", ")}.")
                    if (newlyInstalled.any { PackageRepositories.repositoryForMarker(it) != null }) {
                        val enabled = enabledRepositories()
                        if (enabled.isNotEmpty()) {
                            add("Enabled repositories: ${enabled.joinToString(", ")}. " +
                                "pkg_search and pkg_install now include their packages.")
                        }
                    }
                }.joinToString(" ")
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ToolResult(false, "Package installation failed: ${e.message}")
        }
    }
}

class PkgRemoveTool(
    private val isReady: () -> Boolean,
    private val removePackages: suspend (List<String>, String) -> com.androidharness.app.data.env.PackageRemoval,
) : Tool {

    constructor(linuxEnv: LinuxEnvironmentManager) : this(
        isReady = { linuxEnv.isReady },
        removePackages = { packages, workspace -> linuxEnv.removePackages(packages, workspace) },
    )

    override val name = "pkg_remove"
    override val description =
        "Uninstall packages from the Linux toolchain. Use this instead of pkg/apt in the shell. " +
        "Packages needed by the app, another workspace or another package are kept, and the result says why. " +
        "Asks the user for approval, except in Full access mode."

    override val parametersSchema = Schema.obj(
        mapOf(
            "packages" to Schema.array(Schema.string("Package name to remove"), "Package names to remove, e.g. [\"bun\"]."),
            "reason" to Schema.string("Short explanation of why these packages should be removed."),
        ),
        required = listOf("packages"),
    )
    override val isReadOnly = false

    override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
        val pkgs = when (val p = args["packages"]) {
            is JsonArray -> p.mapNotNull { (it as? JsonPrimitive)?.content?.trim() }
            else -> listOfNotNull((p as? JsonPrimitive ?: args["package"] as? JsonPrimitive)?.content?.trim())
        }.filter { it.isNotEmpty() }.distinct()
        if (pkgs.isEmpty()) return ToolResult(false, "Missing package name(s) to remove.")

        (ctx.workspace as? com.androidharness.app.workspace.SshFs)?.let { remote ->
            require(pkgs.all { it.matches(Regex("[A-Za-z0-9][A-Za-z0-9+_.-]*")) }) { "Invalid package name" }
            val names = pkgs.joinToString(" ") { com.androidharness.app.workspace.sshQuote(it) }
            val result = remote.run("if command -v pkg >/dev/null; then pkg uninstall -y $names; elif command -v apt-get >/dev/null; then apt-get remove -y -- $names; else echo 'Remove these packages with the host package manager'; exit 1; fi", timeoutMs = 600_000)
            return ToolResult(result.exitCode == 0, result.rawOutput + result.rawStderr + "\n" + result.note.orEmpty())
        }
        if (!isReady()) return ToolResult(false, "Linux environment is not ready or not installed.")
        return try {
            val result = removePackages(pkgs, ctx.workspace.displayPath)
            ToolResult(result.kept.isEmpty(), buildList {
                if (result.removed.isNotEmpty()) add("Removed: ${result.removed.joinToString(", ")}. Dependencies that are no longer needed can be removed in Settings > Storage.")
                result.kept.forEach { (name, why) -> add("Not removed: $name. $why.") }
                if (result.kept.values.any { it.startsWith("Kept for") }) add("The user can release that requirement in Settings > Storage.")
            }.joinToString("\n"))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ToolResult(false, "Package removal failed: ${e.message}")
        }
    }
}

class PkgSearchTool(
    private val searcher: suspend (String) -> List<PkgMeta>,
    private val installedPackages: () -> List<String>,
) : Tool {

    constructor(linuxEnv: LinuxEnvironmentManager) : this(
        searcher = { linuxEnv.searchPackages(it) },
        installedPackages = { linuxEnv.installedPackages() },
    )

    override val name = "pkg_search"
    override val description =
        "Search the Linux toolchain repository for available packages by keyword or tool name. " +
        "Includes packages from enabled extra repositories such as termux-x11 (enabled by installing 'x11-repo') " +
        "and termux-root ('root-repo')."

    override val parametersSchema = Schema.obj(
        mapOf(
            "query" to Schema.string("Keyword or package name to search for."),
        ),
        required = listOf("query"),
    )
    override val isReadOnly = true

    override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
        val query = args["query"]?.jsonPrimitive?.content?.trim().orEmpty()
        if (query.isEmpty()) return ToolResult(false, "Query parameter is required.")

        (ctx.workspace as? com.androidharness.app.workspace.SshFs)?.let { remote ->
            val q = com.androidharness.app.workspace.sshQuote(query)
            val r = remote.run("if command -v apt-cache >/dev/null; then apt-cache search -- $q; else echo 'Use the host package manager to search'; exit 1; fi", timeoutMs = 30_000)
            return ToolResult(r.exitCode == 0, r.rawOutput + r.rawStderr)
        }
        return try {
            val matches = searcher(query).take(25)
            if (matches.isEmpty()) {
                ToolResult(true, "No packages found matching '$query'.")
            } else {
                val installed = installedPackages().toSet()
                val text = buildString {
                    append("Found ${matches.size} package(s):\n")
                    matches.forEach { meta ->
                        val tags = listOfNotNull(
                            "[installed]".takeIf { meta.name in installed },
                            "[${meta.repository}]".takeIf { meta.repository != PackageRepositories.MAIN },
                        ).joinToString(" ")
                        val sizeKb = (meta.size + 1023) / 1024
                        append("• ${meta.name} (${meta.version}) - ${sizeKb} KB $tags\n")
                        if (meta.description.isNotBlank()) {
                            append("  ${meta.description}\n")
                        }
                    }
                }
                ToolResult(true, text.trimEnd())
            }
        } catch (e: Exception) {
            ToolResult(false, "Package search failed: ${e.message}")
        }
    }
}

class PkgListTool(
    private val installedPackages: () -> List<String>,
) : Tool {

    constructor(linuxEnv: LinuxEnvironmentManager) : this(
        installedPackages = { linuxEnv.installedPackages() },
    )

    override val name = "pkg_list"
    override val description = "List all packages currently installed in the Linux environment."
    override val parametersSchema = Schema.obj(emptyMap())
    override val isReadOnly = true

    override suspend fun execute(args: JsonObject, ctx: ToolContext): ToolResult {
        (ctx.workspace as? com.androidharness.app.workspace.SshFs)?.let { remote ->
            val r = remote.run("if command -v dpkg-query >/dev/null; then dpkg-query -W; else echo 'Use the host package manager to list packages'; exit 1; fi", timeoutMs = 30_000)
            return ToolResult(r.exitCode == 0, r.rawOutput + r.rawStderr)
        }
        val installed = installedPackages()
        return if (installed.isEmpty()) {
            ToolResult(true, "No packages currently installed.")
        } else {
            ToolResult(true, "Installed packages (${installed.size}):\n" + installed.sorted().joinToString(", "))
        }
    }
}
