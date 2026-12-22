package com.androidharness.app.data.storage

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SharedToolStoreTest {
    @get:Rule val temp = TemporaryFolder()
    private val prefix get() = File(temp.root, "linux").apply { mkdirs() }
    private val metadata get() = File(temp.root, "metadata")
    private suspend fun tool(name: String, dependencies: List<String> = emptyList()): ManagedTool {
        val file = File(prefix, "bin/$name").apply { parentFile!!.mkdirs(); writeText(name) }
        val stamp = StorageFiles.snapshot(prefix, file).single().copy(path = "bin/$name")
        return ManagedTool(name, "1", dependencies, listOf(stamp), true)
    }
    @Test fun `a package whose recorded files vanished is reported missing but docs and untracked packages are not`() = runBlocking {
        val store = SharedToolStore(metadata, prefix)
        val jar = File(prefix, "opt/gradle/lib/gradle.jar").apply { parentFile!!.mkdirs(); writeText("jar") }
        val doc = File(prefix, "share/doc/gradle/README").apply { parentFile!!.mkdirs(); writeText("doc") }
        val stamps = listOf(jar, doc).map { f -> StorageFiles.snapshot(prefix, f).single().copy(path = f.relativeTo(prefix).invariantSeparatorsPath) }
        store.put(ManagedTool("gradle", "1", emptyList(), stamps, true))
        store.put(tool("jq"))
        assertEquals(emptyList<String>(), store.missingFiles(listOf("gradle", "jq", "legacy")))
        doc.delete()
        assertEquals(emptyList<String>(), store.missingFiles(listOf("gradle", "jq")))
        jar.delete()
        assertEquals(listOf("gradle"), store.missingFiles(listOf("gradle", "jq", "legacy")))
    }
    @Test fun `payload count separates an empty install from docs-only and untracked packages`() = runBlocking {
        val store = SharedToolStore(metadata, prefix)
        store.put(ManagedTool("gradle", "1", emptyList(), emptyList(), false))
        val man = File(prefix, "share/man/man1/ls.1").apply { parentFile!!.mkdirs(); writeText("man") }
        store.put(ManagedTool("man-pages", "1", emptyList(), listOf(StorageFiles.snapshot(prefix, man).single().copy(path = "share/man/man1/ls.1")), true))
        assertEquals(0, store.payloadFileCount("gradle"))
        assertEquals(1, store.payloadFileCount("man-pages"))
        assertNull(store.payloadFileCount("legacy"))
    }
    @Test fun `one shared install remains protected until both workspace requirements are released`() = runBlocking {
        val store = SharedToolStore(metadata, prefix)
        store.put(tool("jq")); store.require(listOf("jq"), "Project A"); store.require(listOf("jq"), "Project B")
        val reloaded = SharedToolStore(metadata, prefix)
        assertEquals(setOf("Project A", "Project B"), reloaded.all()["jq"]!!.requirements)
        reloaded.release("jq", "Project A")
        assertNull(reloaded.preview("jq", setOf("jq"), emptySet()))
        assertTrue(reloaded.reason("jq", setOf("jq"), emptySet())!!.contains("Project B"))
        assertEquals("jq", File(prefix, "bin/jq").readText())
        reloaded.release("jq", "Project B")
        assertNotNull(reloaded.preview("jq", setOf("jq"), emptySet()))
    }
    @Test fun `app dependencies reverse dependencies unknown ownership and shared files are retained`() = runBlocking {
        val store = SharedToolStore(metadata, prefix)
        val lib = tool("lib"); store.put(lib); store.put(tool("tool", listOf("lib")))
        assertNotNull(store.reason("lib", setOf("lib", "tool"), emptySet()))
        assertNotNull(store.reason("lib", setOf("lib"), setOf("lib")))
        // A package installed before tracking no longer blocks others; it stays protected itself.
        assertNull(store.reason("lib", setOf("lib", "legacy"), emptySet()))
        assertEquals(PackageBlock.UNTRACKED, store.protection("legacy", setOf("lib", "legacy"), emptySet())!!.block)
        assertEquals(PackageBlock.DEPENDENTS, store.protection("lib", setOf("lib", "tool"), emptySet())!!.block)
        assertEquals(PackageBlock.REQUIRED, store.protection("lib", setOf("lib"), setOf("lib"))!!.block)
        store.put(ManagedTool("other", "1", emptyList(), lib.files, true))
        assertNotNull(store.reason("lib", setOf("lib", "other"), emptySet()))
        store.put(ManagedTool("incomplete", "1", emptyList()))
        assertNull(store.preview("incomplete", setOf("incomplete"), emptySet()))
    }
    @Test fun `stale requirement and changed package block deletion and do not change installed marker`() = runBlocking {
        val store = SharedToolStore(metadata, prefix); store.put(tool("jq"))
        val preview = requireNotNull(store.preview("jq", setOf("jq"), emptySet()))
        store.require(listOf("jq"), "Another project")
        var committed = false
        try { store.remove(preview, setOf("jq"), emptySet()) { committed = true }; fail() } catch (_: IllegalStateException) {}
        assertFalse(committed); assertTrue(File(prefix, "bin/jq").exists())
        store.release("jq", "Another project"); File(prefix, "bin/jq").writeText("changed")
        assertNull(store.preview("jq", setOf("jq"), emptySet()))
    }
    private fun link(path: String, target: String) = File(prefix, path).also {
        it.parentFile!!.mkdirs(); java.nio.file.Files.createSymbolicLink(it.toPath(), java.nio.file.Paths.get(target))
    }
    private fun File.isLink() = java.nio.file.Files.isSymbolicLink(toPath())
    @Test fun `a package with links from an older record is completed rolled back and removed without following them`() = runBlocking {
        val store = SharedToolStore(metadata, prefix)
        val outside = File(prefix, "share/LICENSES/GPL.txt").apply { parentFile!!.mkdirs(); writeText("license") }
        val valid = link("share/doc/tree/copyright", "../../LICENSES/GPL.txt")
        val dangling = link("lib/libtree.so", "libtree.so.1")
        val file = tool("tree")
        store.put(file.copy(complete = false, ownedPaths = listOf("bin/tree", "share/doc/tree/copyright", "lib/libtree.so")))
        assertEquals(PackageBlock.UNVERIFIED, store.protection("tree", setOf("tree"), emptySet())!!.block)
        store.adoptLinks("tree")
        assertEquals("A dangling link is present, not missing", emptyList<String>(), store.missingFiles(listOf("tree")))
        assertEquals("Links are not payload", 1, store.payloadFileCount("tree"))
        val preview = requireNotNull(store.preview("tree", setOf("tree"), emptySet()))
        try { store.remove(preview, setOf("tree"), emptySet()) { error("disk full") }; fail() } catch (_: IllegalStateException) {}
        assertTrue(valid.isLink() && dangling.isLink() && File(prefix, "bin/tree").exists())
        store.remove(requireNotNull(store.preview("tree", setOf("tree"), emptySet())), setOf("tree"), emptySet()) {}
        assertFalse(valid.isLink() || dangling.isLink() || File(prefix, "bin/tree").exists())
        assertEquals("license", outside.readText())
    }
    @Test fun `a record that lacks a real file stays unverified and a retargeted link blocks removal`() = runBlocking {
        val store = SharedToolStore(metadata, prefix)
        store.put(tool("a").copy(complete = false, ownedPaths = listOf("bin/a", "bin/lost")))
        store.adoptLinks("a")
        assertFalse(store.all()["a"]!!.complete)
        val alias = link("bin/alias", "b")
        store.put(tool("b").copy(complete = false, ownedPaths = listOf("bin/b", "bin/alias")))
        store.adoptLinks("b")
        assertNotNull(store.preview("b", setOf("b"), emptySet()))
        alias.delete(); link("bin/alias", "a")
        assertNull(store.preview("b", setOf("b"), emptySet()))
    }
    @Test fun `failed marker commit rolls all moved files back and successful removal is complete`() = runBlocking {
        val store = SharedToolStore(metadata, prefix); store.put(tool("jq"))
        val preview = requireNotNull(store.preview("jq", setOf("jq"), emptySet()))
        try { store.remove(preview, setOf("jq"), emptySet()) { error("disk full") }; fail() } catch (_: IllegalStateException) {}
        assertEquals("jq", File(prefix, "bin/jq").readText()); assertFalse(File(metadata, "removal.json").exists())
        val next = requireNotNull(store.preview("jq", setOf("jq"), emptySet()))
        var committed = false
        assertEquals(2L, store.remove(next, setOf("jq"), emptySet()) { committed = true })
        assertTrue(committed); assertFalse(File(prefix, "bin/jq").exists())
        assertFalse(File(metadata, "removing").exists())
    }
}
