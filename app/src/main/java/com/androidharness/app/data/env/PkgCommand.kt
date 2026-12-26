package com.androidharness.app.data.env

import java.io.File

/**
 * Replaces Termux's `pkg` script. It wraps apt with paths inside the Termux app, and apt has no record of the
 * packages this app unpacks itself, so it can only fail here (#199). The replacement says what to use instead.
 */
internal object PkgCommand {
    private const val MARKER = "# AndroidHarness pkg notice v2"

    val script = """
        #!/system/bin/sh
        $MARKER
        printf '%s\n' 'pkg and apt do not manage packages in AndroidHarness.' \
          'Ask the agent to install or remove a package (tools: pkg_search, pkg_install, pkg_remove, pkg_list).' \
          'Extra repositories such as x11-repo or root-repo are enabled by installing those packages with pkg_install.' \
          'You can also remove packages in Settings > Storage.' >&2
        exit 1
    """.trimIndent() + "\n"

    /** Only replaces a script that points into the Termux app. Returns whether the file changed. */
    fun ensureInstalled(prefix: File): Boolean {
        val command = File(prefix, "bin/pkg")
        if (!command.isFile || command.length() > 256 * 1024) return false
        val text = command.readText()
        if (text == script || ("/data/data/com.termux/" !in text && "# AndroidHarness pkg notice" !in text)) return false
        command.writeText(script)
        command.setExecutable(true, false)
        return true
    }
}
