package com.androidharness.app.data.env

import android.os.Build
import java.io.File

/**
 * Starts a command in its own session through Android's `setsid`.
 *
 * Android 11's version makes itself a group leader first, so its setsid() call always fails: it forks, and the
 * process the app started exits at once with code 0. A slow command then looked finished, successful and empty
 * (#155). There `-w` keeps that process waiting for the real command and passes its exit code on. The command
 * still runs one process further down, in a session of its own, which [Session] finds so Stop can reach it.
 */
internal object SetsidLaunch {
    fun forks(sdk: Int = Build.VERSION.SDK_INT): Boolean = sdk == Build.VERSION_CODES.R

    fun argv(setsid: String, sdk: Int = Build.VERSION.SDK_INT): List<String> =
        if (forks(sdk)) listOf(setsid, "-w") else listOf(setsid)

    /** The child of [launcher] that leads its own session, or null while it has not started or after it ended. */
    fun innerSession(launcher: Int, proc: File = File("/proc")): Int? =
        proc.list().orEmpty().firstNotNullOfOrNull { name ->
            val pid = name.toIntOrNull()?.takeIf { it > 1 && it != launcher } ?: return@firstNotNullOfOrNull null
            // After "pid (name)": state, parent, group, session.
            val fields = runCatching { File(proc, "$name/stat").readText() }.getOrNull()
                ?.substringAfterLast(") ")?.split(' ') ?: return@firstNotNullOfOrNull null
            pid.takeIf { fields.getOrNull(1)?.toIntOrNull() == launcher && fields.getOrNull(3)?.toIntOrNull() == pid }
        }

    /** Every process group a started command owns. Call [poll] while it runs: the inner one is gone once it ends. */
    class Session(private val launcher: Int?, private val forks: Boolean = forks()) {
        private var inner: Int? = null

        /** Whether [poll] still has something to find. */
        val pending: Boolean get() = forks && inner == null && launcher != null

        fun poll() { if (pending) inner = innerSession(launcher!!) }

        /** The inner session first: killing the launcher first would orphan it. */
        fun groups(): List<Int> { poll(); return listOfNotNull(inner, launcher).filter { it > 1 } }
    }
}
