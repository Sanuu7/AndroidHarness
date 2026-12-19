package com.androidharness.app.skills

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.androidharness.app.data.storage.StorageDocuments

/** A skill read from storage, before it is copied into the user's skill folder. */
data class ImportedSkill(val raw: String, val files: Map<String, ByteArray> = emptyMap())

/** Reads a Markdown skill file or a skill folder chosen from device storage. */
object SkillImporter {
    const val MAX_SKILL_FILE_BYTES = 1L * 1024 * 1024
    const val MAX_SUPPORT_FILE_BYTES = 2L * 1024 * 1024
    const val MAX_SUPPORT_TOTAL_BYTES = 8L * 1024 * 1024
    const val MAX_SUPPORT_FILES = 256
    private const val MAX_DEPTH = 8

    fun readFile(context: Context, uri: Uri): ImportedSkill =
        ImportedSkill(StorageDocuments.readText(context.contentResolver, uri, MAX_SKILL_FILE_BYTES))

    fun readFolder(context: Context, uri: Uri): ImportedSkill {
        val root = DocumentFile.fromTreeUri(context, uri) ?: error("Could not open the selected folder.")
        require(root.exists() && root.isDirectory && root.canRead()) { "The selected folder cannot be read." }
        val children = root.listFiles()
        val skillFile = children.firstOrNull { it.isFile && it.name.equals("SKILL.md", ignoreCase = true) }
            ?: error("The selected folder does not contain SKILL.md.")
        val raw = StorageDocuments.readText(context.contentResolver, skillFile.uri, MAX_SKILL_FILE_BYTES)
        val files = linkedMapOf<String, ByteArray>()
        var total = 0L
        fun copyFolder(folder: DocumentFile, prefix: String, depth: Int) {
            require(depth <= MAX_DEPTH) { "The skill folder is nested too deeply." }
            folder.listFiles().forEach { child ->
                val name = child.name ?: return@forEach
                require(name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\\' !in name) {
                    "The skill folder contains an unsupported file name."
                }
                val relative = "$prefix/$name"
                when {
                    child.isDirectory -> copyFolder(child, relative, depth + 1)
                    child.isFile -> {
                        require(files.size < MAX_SUPPORT_FILES) { "The skill folder contains too many files." }
                        val bytes = StorageDocuments.readBytes(context.contentResolver, child.uri, MAX_SUPPORT_FILE_BYTES)
                        total += bytes.size
                        require(total <= MAX_SUPPORT_TOTAL_BYTES) { "The skill folder is too large." }
                        files[relative] = bytes
                    }
                }
            }
        }
        for (supportDir in SkillStore.SUPPORT_DIRS) {
            val folder = children.firstOrNull { it.isDirectory && it.name.equals(supportDir, ignoreCase = true) } ?: continue
            copyFolder(folder, supportDir, 0)
        }
        return ImportedSkill(raw, files)
    }
}
