package com.androidharness.app.plugins

import com.androidharness.app.data.env.PackageInstallStatus
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.TimeUnit

/** The Linux environment as the plugin manager needs it: installing runtimes and running one command. */
interface PluginRuntime {
    val ready: Boolean
    /** Packages from [wanted] that the package repository actually offers. */
    suspend fun available(wanted: List<String>): List<String>
    suspend fun install(packages: List<String>, requester: String, progress: suspend (PackageInstallStatus) -> Unit)
    fun process(command: String): ProcessBuilder
}

/**
 * Runs an approved installer command (npx, uvx) in a throwaway folder with its own HOME and caches, then hands
 * the files it wrote to the bundle adapter. Only that folder is kept; the user's projects are not its working folder.
 */
object PluginInstallers {
    const val TIMEOUT_MINUTES = 10L

    fun quote(value: String): String =
        if (value.isNotEmpty() && value.all { it.isLetterOrDigit() || it in "@%+=:,./_-^~" }) value else "'" + value.replace("'", "'\\''") + "'"

    /** Linux packages an installer command needs before it can start. */
    fun runtimesFor(command: String): List<String> = PluginRuntimes.forCommand(command).ifEmpty { listOf("nodejs", "npm") }

    suspend fun run(runtime: PluginRuntime, command: String, workspace: File, output: (String) -> Unit = {}): File {
        val project = File(workspace, "project").apply { mkdirs() }
        val result = execute(runtime, command, project, TIMEOUT_MINUTES, home = File(workspace, "home"), cache = File(workspace, "cache"), output = output)
        when (result.code) {
            null -> error("The installer did not finish within $TIMEOUT_MINUTES minutes. Nothing was installed.")
            0 -> Unit
            else -> error("The installer exited with code ${result.code}. Nothing was installed.\n\n" + result.log.takeLast(2000))
        }
        listOf(".npm", ".cache", ".local/share/pnpm", ".bun").forEach { File(workspace, "home/$it").deleteRecursively() }
        return workspace
    }

    /** What one command printed and its exit code; a null [code] means it ran out of time and was stopped. */
    class Execution(val code: Int?, val log: String)

    /**
     * Runs [command] in [directory] with its own HOME and caches, so package managers neither prompt nor write
     * into the user's home. The caches are deleted afterwards; [home] defaults to a folder next to [directory].
     */
    suspend fun execute(runtime: PluginRuntime, command: String, directory: File, timeoutMinutes: Long = TIMEOUT_MINUTES,
        timeoutSeconds: Long = timeoutMinutes * 60, home: File = File(directory.parentFile, "home"), cache: File = File(directory.parentFile, "cache"),
        environment: Map<String, String> = emptyMap(), output: (String) -> Unit = {}): Execution = withContext(Dispatchers.IO) {
        home.mkdirs(); cache.mkdirs()
        val builder = runtime.process("cd ${quote(directory.absolutePath)} && $command")
        builder.directory(directory)
        builder.redirectErrorStream(true)
        builder.environment().apply {
            put("HOME", home.absolutePath); put("USERPROFILE", home.absolutePath)
            put("XDG_CONFIG_HOME", File(home, ".config").absolutePath); put("XDG_DATA_HOME", File(home, ".local/share").absolutePath)
            put("XDG_CACHE_HOME", cache.absolutePath); put("npm_config_cache", File(cache, "npm").absolutePath)
            put("UV_CACHE_DIR", File(cache, "uv").absolutePath); put("PIP_CACHE_DIR", File(cache, "pip").absolutePath)
            put("npm_config_yes", "true"); put("npm_config_update_notifier", "false"); put("npm_config_fund", "false"); put("npm_config_audit", "false")
            put("CI", "1"); put("NO_COLOR", "1"); put("TERM", "dumb"); put("FORCE_COLOR", "0")
            putAll(environment)
        }
        val process = builder.start()
        process.outputStream.close()
        val log = StringBuilder()
        val reader = launch {
            process.inputStream.bufferedReader().useLines { lines -> lines.forEach { line ->
                synchronized(log) { log.append(line).append('\n'); if (log.length > 16_000) log.delete(0, log.length - 12_000) }
                output(line.take(300))
            } }
        }
        try {
            val finished = runInterruptible { process.waitFor(timeoutSeconds, TimeUnit.SECONDS) }
            if (finished) reader.join()
            Execution(if (finished) process.exitValue() else null, synchronized(log) { log.toString() })
        } finally {
            if (process.isAlive) { process.destroy(); if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly() }
            reader.cancel()
            cache.deleteRecursively()
        }
    }
}
