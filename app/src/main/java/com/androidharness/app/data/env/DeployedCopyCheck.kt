package com.androidharness.app.data.env

/**
 * Shell fragments that prove the deployed shell-tier copy actually runs.
 *
 * `test -x bin/bash` plus a matching hash only says the files arrived. A copy
 * whose libraries are missing or unreadable passes both, and from then on every
 * binary started in it dies with `CANNOT LINK EXECUTABLE ... library "..." not
 * found` while the copy is trusted as current (#189). Starting a few of its
 * binaries is the only check that catches that.
 */
internal object DeployedCopyCheck {
    /** Binaries every Linux environment ships that link the common Termux libraries. */
    val PROBES = listOf("bash", "mkdir")

    /** Marks the stderr line naming the binary that would not start. */
    const val FAILURE_MARK = "DEPLOYED_COPY_BROKEN"

    /**
     * A subshell that exits 0 when each probe in [linuxDir] that exists starts,
     * and 3 with a [FAILURE_MARK] line on stderr when one does not. It only uses
     * shell builtins, so it works with the stock PATH. Wrapped in parentheses so
     * it chains with `&&` without ending the caller's script.
     */
    fun script(linuxDir: String): String {
        val dir = shellQuote(linuxDir)
        return "(for b in ${PROBES.joinToString(" ")}; do " +
            "[ -e $dir/bin/\$b ] || continue; " +
            "out=\$(LD_LIBRARY_PATH=$dir/lib $dir/bin/\$b --version 2>&1 >/dev/null </dev/null) || " +
            "{ echo \"$FAILURE_MARK: bin/\$b: \$out\" >&2; exit 3; }; " +
            "done)"
    }

    /** The probe failure from a script's stderr, or null when it did not report one. */
    fun failure(stderr: String?): String? =
        stderr?.lineSequence()
            ?.firstOrNull { it.startsWith(FAILURE_MARK) }
            ?.removePrefix("$FAILURE_MARK: ")
            ?.take(300)

    private fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"
}
