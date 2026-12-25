package com.androidharness.app.data.env

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PkgCommandTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun `termux script is replaced once and points to the app tools`() {
        val command = tmp.newFolder("bin").resolve("pkg")
        command.writeText("#!/data/local/tmp/x/bin/bash\nsource \"/data/data/com.termux/files/usr/bin/termux-setup-package-manager\"\n")
        assertTrue(PkgCommand.ensureInstalled(tmp.root))
        assertFalse(PkgCommand.ensureInstalled(tmp.root))
        val process = ProcessBuilder("sh", command.path, "uninstall", "bun").redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(1, process.waitFor())
        assertTrue(output, output.contains("pkg_remove"))
        assertFalse(output, output.contains("com.termux"))
    }

    @Test fun `a user command is kept and a missing one is not created`() {
        assertFalse(PkgCommand.ensureInstalled(tmp.root))
        val command = tmp.newFolder("bin").resolve("pkg").apply { writeText("#!/bin/sh\necho mine\n") }
        assertFalse(PkgCommand.ensureInstalled(tmp.root))
        assertTrue(command.readText().contains("mine"))
    }
}
