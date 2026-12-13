package com.kyrope.ahr.ui.chat

/**
 * Composer file attachments. Text-like files ride inline in the message as
 * fenced blocks the model reads directly; every file is also copied into this
 * chat's own uploads folder, where it stays for the whole conversation and
 * disappears with the chat. The same object folds those blocks back into
 * compact chips for display, so a user bubble never renders a wall of raw file
 * content.
 */
object FileAttachments {

    /** Inline text above this many characters falls back to a workspace copy. */
    const val INLINE_CHAR_LIMIT = 32_000

    /** Images are decoded in memory, so they keep a cap; workspace copies stream and have none. */
    const val IMAGE_BYTE_LIMIT = 64L * 1024 * 1024

    data class Block(val name: String, val mime: String, val sizeLabel: String)

    private val headerRegex = Regex("^\\[Attached file: (.+?) \\((.+?), (.+?)\\)]")

    fun header(name: String, mime: String, sizeLabel: String) =
        "[Attached file: $name ($mime, $sizeLabel)]"

    /** The full inline block for a text attachment: header plus fenced body. */
    fun inlineBlock(name: String, mime: String, sizeLabel: String, content: String, lang: String?): String =
        buildString {
            appendLine(header(name, mime, sizeLabel))
            append("```")
            appendLine(lang ?: "")
            appendLine(content.trimEnd('\n'))
            append("```")
        }

    /** One-line note for a binary attachment copied into the chat's uploads folder. */
    fun workspaceNote(name: String, mime: String, sizeLabel: String, path: String): String =
        "${header(name, mime, sizeLabel)} saved in this chat's uploads folder at $path; " +
            "read it with the read_chat_file tool whenever you need the file."

    /**
     * The note for a file whose text already rides in the message. It carries no
     * attachment header, so the bubble shows one chip for the file, not two.
     */
    fun uploadNote(path: String): String =
        "[The full file is also saved in this chat's uploads folder at $path; read it with the read_chat_file tool.]"

    /** The note that names a file's copy in the uploads folder. */
    private val uploadNoteRegex = Regex("^\\[The full file is also saved in this chat's uploads folder at .+; read it with the read_chat_file tool\\.]$")

    /** Appends every attachment as model-readable blocks after the user's text. */
    fun buildMessageSuffix(files: List<FileAttachment>): String = files.joinToString("\n\n", transform = ::block)

    /**
     * The model-readable block for one attachment.
     *
     * A text-like file rides inline in the message, and its original is kept in
     * the chat's uploads folder too, so the model can read the whole file later
     * with the read_chat_file tool.
     */
    fun block(file: FileAttachment): String = when {
        file.inlineText != null && !file.workspacePath.isNullOrBlank() ->
            inlineBlock(file.name, file.mime, file.sizeLabel, file.inlineText, langFor(file.name)) +
                "\n\n" + uploadNote(file.workspacePath)
        file.inlineText != null -> inlineBlock(file.name, file.mime, file.sizeLabel, file.inlineText, langFor(file.name))
        else -> workspaceNote(file.name, file.mime, file.sizeLabel, file.workspacePath.orEmpty())
    }

    /**
     * Splits a user message into the visible text plus one chip per attached
     * file: inline fenced bodies collapse into the chip, binary notes become
     * a chip as well.
     */
    fun splitForDisplay(text: String): Pair<String, List<Block>> =
        splitForEdit(text).let { (cleaned, files) -> cleaned to files.map { it.block } }

    /** A file block of a sent message, kept verbatim so an edit resends exactly what the model saw. */
    data class SentFile(val block: Block, val raw: String)

    /** Like [splitForDisplay], but each file keeps its raw block for [rejoin]. */
    fun splitForEdit(text: String): Pair<String, List<SentFile>> {
        val files = mutableListOf<SentFile>()
        val cleaned = StringBuilder()
        val lines = text.lines()
        var i = 0
        while (i < lines.size) {
            // No end anchor: binary notes continue with " saved into…" text.
            val match = headerRegex.find(lines[i])
            if (match == null) {
                cleaned.appendLine(lines[i])
                i++
                continue
            }
            val (name, mime, size) = match.destructured
            val start = i
            // Inline blocks carry a fenced body; skip past its closing fence.
            if (i + 1 < lines.size && lines[i + 1].startsWith("```")) {
                var j = i + 2
                while (j < lines.size && lines[j] != "```") j++
                i = if (j < lines.size) j + 1 else lines.size
            } else {
                i++
            }
            // The note that names the file's copy in the uploads folder belongs to
            // the file, so it folds into the same chip instead of showing as prose.
            // It sits after a blank line, which the block takes with it.
            var note = i
            if (note < lines.size && lines[note].isBlank()) note++
            if (note < lines.size && uploadNoteRegex.matches(lines[note].trim())) i = note + 1
            files += SentFile(Block(name, mime, size), lines.subList(start, i).joinToString("\n"))
        }
        return cleaned.toString().trimEnd() to files
    }

    /** Puts an edited message back together: the text, then each raw file block, as a send lays them out. */
    fun rejoin(text: String, blocks: List<String>): String {
        val suffix = blocks.filter { it.isNotBlank() }.joinToString("\n\n")
        return when {
            suffix.isEmpty() -> text
            text.isBlank() -> suffix
            else -> "$text\n\n$suffix"
        }
    }

    // --- text detection -------------------------------------------------------

    private val textMimes = setOf(
        "application/json", "application/xml", "application/javascript",
        "application/x-yaml", "application/yaml", "application/toml",
        "application/sql", "application/x-sh", "image/svg+xml",
    )

    private val textExtensions = setOf(
        "kt", "kts", "java", "py", "js", "ts", "jsx", "tsx", "json", "md", "markdown",
        "txt", "csv", "tsv", "log", "xml", "yml", "yaml", "sh", "bash", "zsh",
        "gradle", "properties", "toml", "ini", "cfg", "conf", "sql", "html", "htm",
        "css", "scss", "rs", "c", "h", "cpp", "hpp", "go", "rb", "php", "swift",
        "dart", "lua", "pl", "bat", "ps1", "gitignore", "env", "lock",
    )

    fun isPdf(name: String, mime: String?): Boolean {
        if (mime == "application/pdf") return true
        return name.endsWith(".pdf", ignoreCase = true)
    }

    fun isTextLike(name: String, mime: String?): Boolean {
        if (mime != null) {
            if (mime.startsWith("text/")) return true
            if (mime in textMimes) return true
            if (mime.startsWith("image/") || mime.startsWith("audio/") || mime.startsWith("video/")) return false
            // application/octet-stream and unknown types fall through to the extension.
        }
        return name.substringAfterLast('.', "").lowercase() in textExtensions
    }

    fun langFor(name: String): String? {
        val ext = name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "pdf" -> "text"
            "kt", "kts" -> "kotlin"
            "py" -> "python"
            "js" -> "javascript"
            "ts" -> "typescript"
            "rb" -> "ruby"
            "rs" -> "rust"
            "sh", "bash", "zsh" -> "bash"
            "yml", "yaml" -> "yaml"
            "md", "markdown" -> "markdown"
            in setOf("java", "json", "xml", "html", "css", "go", "sql", "c", "cpp", "h") -> ext
            else -> null
        }
    }

    fun humanBytes(bytes: Long): String = when {
        bytes >= 1_000_000_000 -> "%.1f GB".format(bytes / 1e9)
        bytes >= 1_000_000 -> "%.1f MB".format(bytes / 1e6)
        bytes >= 1_000 -> "%.0f KB".format(bytes / 1e3)
        else -> "$bytes B"
    }
}

/** One file waiting in the composer to ride with the next message. */
data class FileAttachment(
    val name: String,
    val mime: String,
    val sizeLabel: String,
    /** Decoded content for text-like files; null when the file was copied to the workspace. */
    val inlineText: String?,
    /** Workspace-relative path for binary copies; null for inline attachments. */
    val workspacePath: String?,
)

/**
 * The trailing @path token in the composer text, as (tokenStartIndex, query),
 * or null. Mentions only trigger when @ is at the start of the text or after
 * whitespace (so email addresses never trigger), and only as the last thing
 * typed, since the composer is a plain String without cursor access.
 */
object MentionToken {

    fun parse(text: String): Pair<Int, String>? {
        val lastLine = text.substringAfterLast('\n')
        val match = Regex("(^|\\s)@([A-Za-z0-9._\\-/]*)$").find(lastLine) ?: return null
        val lineOffset = text.length - lastLine.length
        val tokenStart = lineOffset + lastLine.length - match.groupValues[2].length - 1
        return tokenStart to match.groupValues[2]
    }
}
