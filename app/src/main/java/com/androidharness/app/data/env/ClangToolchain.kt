package com.androidharness.app.data.env

import android.system.Os
import java.io.File

/**
 * Relocation for the Termux clang package, so C and C++ compile and link inside this app's prefix.
 *
 * Termux builds clang with its sysroot at bin/../.. and looks for headers and libraries under
 * <sysroot>/usr, which is the Termux layout. Here the prefix is files/linux, so clang found
 * neither stdio.h nor the crt objects. A clang config file beside the binary points --sysroot at a
 * small folder whose usr/include and usr/lib link back to the prefix's own folders. Config files
 * and links are both relative, so the shell-tier copy under /data/local/tmp works unchanged.
 *
 * Python asks for the compiler by its target name (x86_64-linux-android-clang). Termux ships those
 * names as bash wrapper scripts, and extraction points their shebang at the shell-tier copy, which
 * the app UID cannot open. They only pass --target to clang, so they run under /system/bin/sh,
 * which both tiers can run.
 */
internal object ClangToolchain {
    const val PACKAGE = "clang"
    const val SYSROOT = "share/harness-sysroot"
    private const val SYSTEM_SH = "#!/system/bin/sh"

    /** clang reads <driver>.cfg from its own folder: cc and gcc load clang.cfg, g++ clang++.cfg, cpp clang-cpp.cfg. */
    val CONFIG_FILES = listOf("clang.cfg", "clang++.cfg", "clang-cpp.cfg")
    const val CONFIG = "# Written by AndroidHarness: the prefix is not at Termux's sysroot.\n--sysroot=<CFGDIR>/../$SYSROOT\n"

    /** usr/<name> inside the sysroot links to <prefix>/<name>. Neither folder contains share/, so the links make no loop. */
    val SYSROOT_LINKS = mapOf("usr/include" to "../../../include", "usr/lib" to "../../../lib")

    private val wrapperName = Regex("[a-z0-9_]+-linux-android(eabi)?-(clang|clang\\+\\+|cpp|gcc|g\\+\\+)")

    fun isConfigFile(name: String): Boolean = name in CONFIG_FILES

    /** The wrapper with a /system/bin/sh shebang, or null when [name] is no target-named compiler wrapper or needs no change. */
    fun rewriteWrapper(name: String, text: String): String? {
        if (!wrapperName.matches(name) || !text.startsWith("#!") || !text.contains("--target=")) return null
        val first = text.substringBefore('\n').trim()
        if (first == SYSTEM_SH || !text.contains('\n')) return null
        return SYSTEM_SH + "\n" + text.substringAfter('\n')
    }

    /**
     * Brings the prefix in line with [installed]: writes the config, sysroot links and wrapper
     * shebangs while clang is installed, and removes the config and sysroot once it is not.
     * Returns the prefix-relative paths it changed: callers re-stage the shell-tier copy when any
     * changed, and re-record the wrappers, which belong to the clang package.
     */
    fun repair(prefix: File, installed: Collection<String>): List<String> {
        val bin = File(prefix, "bin")
        val sysroot = File(prefix, SYSROOT)
        val changed = mutableListOf<String>()
        if (PACKAGE !in installed || !File(bin, "clang").exists()) {
            CONFIG_FILES.filter { File(bin, it).isFile && File(bin, it).delete() }.forEach { changed += "bin/$it" }
            SYSROOT_LINKS.keys.filter { isLink(File(sysroot, it)) && File(sysroot, it).delete() }.forEach { changed += "$SYSROOT/$it" }
            if (sysroot.isDirectory) { File(sysroot, "usr").delete(); sysroot.delete() }
            return changed
        }
        CONFIG_FILES.forEach { name ->
            val file = File(bin, name)
            if (runCatching { file.readText() }.getOrNull() != CONFIG) {
                file.writeText(CONFIG)
                changed += "bin/$name"
            }
        }
        SYSROOT_LINKS.forEach { (path, target) ->
            val link = File(sysroot, path)
            if (runCatching { Os.readlink(link.absolutePath) }.getOrNull() == target) return@forEach
            link.parentFile?.mkdirs()
            if (isLink(link) || link.exists()) link.delete()
            Os.symlink(target, link.absolutePath)
            changed += "$SYSROOT/$path"
        }
        bin.listFiles().orEmpty().filter { wrapperName.matches(it.name) && it.isFile && it.length() < 4096 }.forEach { file ->
            val repaired = rewriteWrapper(file.name, file.readText()) ?: return@forEach
            file.writeText(repaired)
            changed += "bin/${file.name}"
        }
        return changed
    }

    private fun isLink(file: File): Boolean = runCatching { Os.readlink(file.absolutePath) }.isSuccess
}
