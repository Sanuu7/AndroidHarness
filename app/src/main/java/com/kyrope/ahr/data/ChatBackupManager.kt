package com.kyrope.ahr.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.withTransaction
import com.kyrope.ahr.data.db.AppDatabase
import com.kyrope.ahr.data.db.ChatAnswerVersionEntity
import com.kyrope.ahr.data.db.MessageEntity
import com.kyrope.ahr.data.db.SavedAnswerEntity
import com.kyrope.ahr.data.db.SessionEntity
import com.kyrope.ahr.data.db.UsageEventEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlin.coroutines.coroutineContext

/**
 * Backs chats up to, and restores them from, SAF documents. Export streams one chat at a time
 * into a [ChatBackupArchive], so a phone with hundreds of long coding chats never holds more than
 * one of them in memory. Restore reads the same way and saves each chat in its own transaction.
 * Older single-file JSON backups still restore.
 */
class ChatBackupManager(
    private val db: AppDatabase,
    private val appContext: Context,
    private val workspace: com.kyrope.ahr.workspace.WorkspaceManager = com.kyrope.ahr.workspace.WorkspaceManager(appContext, db.dao()),
) {
    data class ExportOptions(
        val chatIds: Set<String>? = null,
        val memories: Boolean = true,
        val snippets: Boolean = true,
        val images: Boolean = true,
        val usage: Boolean = true,
    )
    data class ExportResult(val sessions: Int, val messages: Int, val memories: Int = 0, val snippets: Int = 0, val images: Int = 0)
    data class ImportResult(
        val sessions: Int,
        val messages: Int,
        val skipped: Int,
        val memories: Int = 0,
        val snippets: Int = 0,
        val images: Int = 0,
        val copies: Int = 0,
    )

    private val dao get() = db.dao()
    private val imagesDir get() = File(appContext.filesDir, "images")

    /** Every chat, newest first, with message totals for the picker. */
    suspend fun chatsForExport(): List<BackupChatInfo> = withContext(Dispatchers.IO) {
        val counts = dao.messageCounts().associate { it.sessionId to it.count }
        dao.allSessions().map { it.info(counts[it.id] ?: 0) }.sortedByDescending { it.updatedAt }
    }

    suspend fun exportTo(
        uri: Uri,
        options: ExportOptions = ExportOptions(),
        onProgress: (BackupProgress) -> Unit = {},
    ): ExportResult = withContext(Dispatchers.IO) {
        try {
            write(uri, options, onProgress)
        } catch (e: Throwable) {
            // A half-written backup looks restorable but is not, so never leave one behind.
            withContext(NonCancellable) {
                runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, uri) }
            }
            if (e is OutOfMemoryError) {
                throw ChatBackupException("This phone ran out of memory. Try backing up fewer chats at a time.")
            }
            throw e
        }
    }

    private suspend fun write(uri: Uri, options: ExportOptions, onProgress: (BackupProgress) -> Unit): ExportResult {
        val resolver = appContext.contentResolver
        val out = runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull() ?: resolver.openOutputStream(uri)
            ?: throw ChatBackupException("Could not open the file for writing")
        out.use { return writeArchive(it, options, onProgress) }
    }

    /**
     * The same backup as [exportTo], in memory instead of a file. A single chat
     * archive is what one chat's sync upload carries.
     */
    suspend fun archiveBytes(
        options: ExportOptions = ExportOptions(),
        onProgress: (BackupProgress) -> Unit = {},
    ): ByteArray = withContext(Dispatchers.IO) {
        val buffer = java.io.ByteArrayOutputStream()
        buffer.use {
            writeArchive(it, options, onProgress)
            it.toByteArray()
        }
    }

    private suspend fun writeArchive(out: OutputStream, options: ExportOptions, onProgress: (BackupProgress) -> Unit): ExportResult {
        val counts = dao.messageCounts().associate { it.sessionId to it.count }
        val sessions = dao.allSessions().filter { options.chatIds == null || it.id in options.chatIds }
        val memories = if (options.memories) dao.allMemories().toBackupMemories(dao.memoryFolders()) else emptyList()
        val snippets = if (options.snippets) dao.allSnippets().map { it.toBackupSnippet() } else emptyList()
        val manifest = BackupManifest(
            exportedAt = System.currentTimeMillis(),
            chats = sessions.map { it.info(counts[it.id] ?: 0) },
            workspaces = dao.projectsFlow().first().filter { it.kind != "CHAT" }.map { BackupWorkspace(it.id, it.name) },
            memories = memories.size,
            snippets = snippets.size,
            memoryProjects = memories.filter { it.scope == MemoryScope.PROJECT.name }
                .mapNotNull { it.projectId?.takeIf(String::isNotBlank) }.distinct(),
        )
        var messages = 0
        var images = 0
        ChatBackupArchive.Writer(out).use { archive ->
            archive.manifest(manifest)
            val wanted = LinkedHashSet<String>()
            sessions.forEachIndexed { index, session ->
                coroutineContext.ensureActive()
                onProgress(BackupProgress(index, sessions.size, session.title))
                val rows = dao.messages(session.id)
                messages += rows.size
                if (options.images) rows.forEach { wanted += ChatBackupArchive.imageNames(it.imagesJson) }
                archive.chat(session.toBackup(
                    rows,
                    usage = if (options.usage) dao.usageEvents(session.id) else emptyList(),
                    versions = dao.answerVersionsFor(session.id),
                    saved = dao.savedAnswersFor(session.id),
                ))
            }
            onProgress(BackupProgress(sessions.size, sessions.size))
            if (memories.isNotEmpty()) archive.memories(memories)
            if (snippets.isNotEmpty()) archive.snippets(snippets)
            for (name in wanted) {
                coroutineContext.ensureActive()
                val file = File(imagesDir, name).takeIf { it.isFile } ?: continue
                file.inputStream().use { archive.image(name, original = false, it) }
                images++
                File(File(imagesDir, "originals"), name).takeIf { it.isFile }
                    ?.inputStream()?.use { archive.image(name, original = true, it) }
            }
        }
        return ExportResult(sessions.size, messages, memories.size, snippets.size, images)
    }

    suspend fun prepareImport(uri: Uri): ChatImportPreview = withContext(Dispatchers.IO) {
        val existing = dao.allSessionIds().toSet()
        if (isArchive(uri)) {
            val manifest = open(uri).use { ChatBackupArchive.readManifest(it) }
            ChatImportPreview(uri, manifest.chats.map { ImportChat(it, it.id in existing) }, manifest.workspaces,
                manifest.exportedAt, manifest.memories, manifest.snippets, manifest.memoryProjects)
        } else {
            val file = open(uri).use { ChatBackupCodec.decode(it) }
            ChatImportPreview(
                uri,
                file.sessions.map { ImportChat(it.info(), it.id in existing) },
                file.workspaces,
                file.exportedAt,
                file.memories.size,
                file.snippets.size,
                file.memories.filter { it.scope == MemoryScope.PROJECT.name }
                    .mapNotNull { it.projectId?.takeIf(String::isNotBlank) }.distinct(),
                legacy = true,
            )
        }
    }

    /** Workspaces the chosen chats (and their memories) point at that this phone does not have. */
    suspend fun missingWorkspaces(
        preview: ChatImportPreview,
        selected: Set<String>,
        policy: DuplicatePolicy,
        extras: Boolean,
    ): List<BackupWorkspace> = withContext(Dispatchers.IO) {
        val available = dao.projectsFlow().first().map { it.id }.toSet()
        val chats = preview.chats.filter { it.info.id in selected && (!it.exists || policy == DuplicatePolicy.KEEP_BOTH) }
        (chats.flatMap { ChatRestoreMapping.referenced(it.info.projectId, it.info.workspaceSelectionJson) } +
            if (extras) preview.memoryProjects else emptyList())
            .distinct().filterNot { it in available }
            .map { id ->
                BackupWorkspace(id, preview.workspaces.firstOrNull { it.id == id }?.name
                    ?: if (id == ChatRestoreMapping.UNASSIGNED) "Chats without a workspace" else
                        chats.firstOrNull { it.info.projectId == id }?.info?.title?.let { "Workspace for $it" } ?: "Restored workspace")
            }
    }

    suspend fun importPrepared(
        preview: ChatImportPreview,
        workspaceMapping: Map<String, String>,
        selected: Set<String> = preview.chats.map { it.info.id }.toSet(),
        policy: DuplicatePolicy = DuplicatePolicy.SKIP,
        extras: Boolean = true,
        onProgress: (BackupProgress) -> Unit = {},
    ): ImportResult = withContext(Dispatchers.IO) {
        require(missingWorkspaces(preview, selected, policy, extras).all { !workspaceMapping[it.id].isNullOrBlank() }) {
            "Choose a workspace for each restored project before importing."
        }
        val job = coroutineContext[Job]
        val total = preview.chats.count { it.info.id in selected }
        var done = 0
        var sessions = 0
        var messages = 0
        var skipped = 0
        var copies = 0
        var images = 0
        var memories = emptyList<BackupMemory>()
        var snippets = emptyList<BackupSnippet>()
        val wanted = HashSet<String>()
        val available = dao.projectsFlow().first().map { it.id }.toSet()

        suspend fun restoreChat(incoming: BackupSession) {
            job?.ensureActive()
            if (incoming.id !in selected) return
            onProgress(BackupProgress(done, total, incoming.title))
            val exists = dao.session(incoming.id) != null
            if (exists && policy == DuplicatePolicy.SKIP) { skipped++; done++; return }
            val session = ChatRestoreMapping.remap(if (exists) incoming.asCopy() else incoming, workspaceMapping)
            require(ChatRestoreMapping.referenced(session).all { it in available }) {
                "A chosen workspace is no longer available. Review the restored projects again."
            }
            session.workspaceSelectionJson?.let {
                workspace.validateSelection(com.kyrope.ahr.workspace.ChatWorkspaceSelection.decode(it))
            }
            db.withTransaction {
                val entity = session.toEntity()
                dao.insertSession(entity)
                session.messages.map { it.toEntity(session.id) }.takeIf { it.isNotEmpty() }
                    ?.chunked(500)?.forEach { dao.insertImportedMessages(it) }
                // A chat deleted and then restored still has the request rows it left behind. The
                // backup's rows replace the ones it covers, so nothing counts twice; requests made
                // after the backup stay and are added to the totals.
                val events = session.usage.map { it.toEntity(session.id) }
                if (events.isNotEmpty()) {
                    dao.deleteUsageEventsUpTo(session.id, events.maxOf { it.createdAt })
                    dao.insertUsageEvents(events)
                }
                val rows = dao.usageEvents(session.id)
                val input = rows.sumOf { it.inputTokens }
                val output = rows.sumOf { it.outputTokens }
                val cached = rows.sumOf { it.cachedTokens }
                val cacheWrite = rows.sumOf { it.cacheWriteTokens }
                val requests = rows.size.toLong()
                if (input > entity.totalInputTokens || output > entity.totalOutputTokens ||
                    cached > entity.totalCachedTokens || cacheWrite > entity.totalCacheWriteTokens ||
                    requests > entity.requestCount) {
                    dao.setUsageTotals(session.id, maxOf(input, entity.totalInputTokens),
                        maxOf(output, entity.totalOutputTokens), maxOf(cached, entity.totalCachedTokens),
                        maxOf(cacheWrite, entity.totalCacheWriteTokens), maxOf(requests, entity.requestCount))
                }
                session.answerVersions.map { ChatAnswerVersionEntity(it.id, session.id, it.groupKey, it.messagesJson, it.createdAt) }
                    .takeIf { it.isNotEmpty() }?.let { dao.insertImportedAnswerVersions(it) }
                session.savedAnswers.map { SavedAnswerEntity(it.messageId, session.id, it.text, it.answeredAt, it.savedAt) }
                    .takeIf { it.isNotEmpty() }?.let { dao.insertImportedSavedAnswers(it) }
            }
            session.messages.forEach { wanted += ChatBackupArchive.imageNames(it.imagesJson) }
            sessions++
            messages += session.messages.size
            if (exists) copies++
            done++
        }

        val uri = preview.uri
        if (preview.legacy) {
            val file = open(uri).use { ChatBackupCodec.decode(it) }
            file.sessions.forEach { restoreChat(it) }
            memories = file.memories
            snippets = file.snippets
        } else open(uri).use { input ->
            ChatBackupArchive.read(input, object : ChatBackupArchive.Visitor {
                override suspend fun chat(session: BackupSession) = restoreChat(session)
                override suspend fun memories(found: List<BackupMemory>) { memories = found }
                override suspend fun snippets(found: List<BackupSnippet>) { snippets = found }
                override suspend fun image(name: String, original: Boolean, input: InputStream) {
                    job?.ensureActive()
                    if (name !in wanted) return
                    val target = if (original) File(File(imagesDir, "originals"), name) else File(imagesDir, name)
                    if (target.exists()) return
                    target.parentFile?.mkdirs()
                    val temp = File(target.parentFile, ".restore-${UUID.randomUUID()}")
                    try {
                        temp.outputStream().use { input.copyTo(it, 64 * 1024) }
                        if (!temp.renameTo(target)) error("Could not save a restored image")
                        if (!original) images++
                    } finally { temp.delete() }
                }
            })
        }
        onProgress(BackupProgress(total, total))

        var restoredMemories = 0
        var restoredSnippets = 0
        if (extras && (memories.isNotEmpty() || snippets.isNotEmpty())) db.withTransaction {
            val memoryPlan = MemoryBackupMerge.plan(dao.allMemories(), memories) { id -> id?.let { workspaceMapping[it] ?: it } }
            val now = System.currentTimeMillis()
            val known = dao.memoryFolders().map { it.name } + dao.allMemories().mapNotNull { it.folder }
            MemoryBackupMerge.newFolders(memoryPlan, known, now).forEach { dao.insertMemoryFolder(it) }
            memoryPlan.forEach { dao.upsertMemory(MemoryBackupMerge.entity(it, now)) }
            restoredMemories = memoryPlan.size
            val snippetPlan = SnippetBackupMerge.plan(dao.allSnippets(), snippets)
            snippetPlan.forEach { dao.insertSnippet(SnippetBackupMerge.entity(it)) }
            restoredSnippets = snippetPlan.size
        }
        ImportResult(sessions, messages, skipped, restoredMemories, restoredSnippets, images, copies)
    }

    /**
     * Merges one chat that arrived from another device. A chat
     * the phone does not have is added; a chat it has is replaced only when the
     * incoming copy changed later, and nothing is ever deleted. [images] carries
     * the archive's photo files under imagesDir, written only when missing.
     * Returns true when a chat was written.
     */
    suspend fun restoreRemoteSession(session: BackupSession, images: Map<String, ByteArray> = emptyMap()): Boolean =
        withContext(Dispatchers.IO) {
            val existing = dao.session(session.id)
            if (existing != null && session.updatedAt <= existing.updatedAt) return@withContext false
            images.forEach { (name, bytes) ->
                runCatching {
                    val target = if (name.startsWith("originals/")) {
                        File(File(imagesDir, "originals"), name.removePrefix("originals/"))
                    } else {
                        File(imagesDir, name)
                    }
                    if (!target.exists()) {
                        target.parentFile?.mkdirs()
                        target.writeBytes(bytes)
                    }
                }
            }
            // The export never carries chat-owned workspaces; give the restored chat a fresh private one.
            val ownedProjectId = session.projectId.takeIf { it != null && dao.project(it) != null }
                ?: runCatching { workspace.ensureForSession(session.id, session.title) }.getOrNull()
            db.withTransaction {
                if (existing != null) dao.deleteMessages(session.id)
                val entity = session.toEntity()
                dao.insertSession(entity.copy(projectId = ownedProjectId))
                session.messages.map { it.toEntity(session.id) }.takeIf { it.isNotEmpty() }
                    ?.chunked(500)?.forEach { dao.insertImportedMessages(it) }
                val events = session.usage.map { it.toEntity(session.id) }
                if (events.isNotEmpty()) {
                    dao.deleteUsageEventsUpTo(session.id, events.maxOf { it.createdAt })
                    dao.insertUsageEvents(events)
                }
                val rows = dao.usageEvents(session.id)
                dao.setUsageTotals(session.id, rows.sumOf { it.inputTokens }, rows.sumOf { it.outputTokens },
                    rows.sumOf { it.cachedTokens }, rows.sumOf { it.cacheWriteTokens }, rows.size.toLong())
                session.answerVersions.map { ChatAnswerVersionEntity(it.id, session.id, it.groupKey, it.messagesJson, it.createdAt) }
                    .takeIf { it.isNotEmpty() }?.let { dao.insertImportedAnswerVersions(it) }
                session.savedAnswers.map { SavedAnswerEntity(it.messageId, session.id, it.text, it.answeredAt, it.savedAt) }
                    .takeIf { it.isNotEmpty() }?.let { dao.insertImportedSavedAnswers(it) }
            }
            true
        }

    private fun open(uri: Uri): InputStream =
        appContext.contentResolver.openInputStream(uri) ?: throw ChatBackupException("Could not open the file")

    private fun isArchive(uri: Uri): Boolean = open(uri).use { input ->
        val header = ByteArray(4)
        var read = 0
        while (read < 4) { val n = input.read(header, read, 4 - read); if (n < 0) break; read += n }
        ChatBackupArchive.isArchive(header.copyOf(read))
    }
}

internal fun SessionEntity.info(messages: Int) = BackupChatInfo(id, title, createdAt, updatedAt, messages, projectId, workspaceSelectionJson)

internal fun BackupSession.info() = BackupChatInfo(id, title, createdAt, updatedAt, messages.size, projectId, workspaceSelectionJson)

/** A second copy beside a chat already on this phone: fresh ids, so nothing collides or overwrites. */
internal fun BackupSession.asCopy(): BackupSession {
    val ids = messages.associate { it.id to UUID.randomUUID().toString() }
    return copy(
        id = UUID.randomUUID().toString(),
        title = "$title (copy)",
        messages = messages.map { it.copy(id = ids.getValue(it.id)) },
        // Versions embed whole message rows with the original ids, so a copy starts without them.
        answerVersions = emptyList(),
        savedAnswers = savedAnswers.mapNotNull { saved -> ids[saved.messageId]?.let { saved.copy(messageId = it) } },
    )
}

private fun SessionEntity.toBackup(
    rows: List<MessageEntity>,
    usage: List<UsageEventEntity>,
    versions: List<ChatAnswerVersionEntity>,
    saved: List<SavedAnswerEntity>,
) = BackupSession(
    id = id,
    title = title,
    createdAt = createdAt,
    updatedAt = updatedAt,
    totalInputTokens = totalInputTokens,
    totalOutputTokens = totalOutputTokens,
    totalCachedTokens = totalCachedTokens,
    totalCacheWriteTokens = totalCacheWriteTokens,
    requestCount = requestCount,
    lastInputTokens = lastInputTokens,
    projectId = projectId,
    compactionSummary = compactionSummary,
    compactionBefore = compactionBefore,
    modelSelectionJson = modelSelectionJson,
    workspaceSelectionJson = workspaceSelectionJson,
    conversationJson = conversationJson,
    messages = rows.map { m ->
        BackupMessage(
            id = m.id,
            role = m.role,
            text = m.text,
            toolCallsJson = m.toolCallsJson,
            toolCallId = m.toolCallId,
            toolName = m.toolName,
            isError = m.isError,
            thinking = m.thinking,
            thinkingMs = m.thinkingMs,
            outputTokens = m.outputTokens,
            generationMs = m.generationMs,
            firstTokenMs = m.firstTokenMs,
            streamMs = m.streamMs,
            generationJson = m.generationJson,
            imagesJson = m.imagesJson,
            artifactJson = m.artifactJson,
            turnId = m.turnId,
            createdAt = m.createdAt,
        )
    },
    usage = usage.map {
        BackupUsage(it.providerName, it.model, it.inputTokens, it.outputTokens, it.cachedTokens, it.cacheWriteTokens,
            it.createdAt, it.turnId, it.cacheReported, it.inputPrice, it.cacheReadPrice, it.cacheWritePrice)
    },
    answerVersions = versions.map { BackupAnswerVersion(it.id, it.groupKey, it.messagesJson, it.createdAt) },
    savedAnswers = saved.map { BackupSavedAnswer(it.messageId, it.text, it.answeredAt, it.savedAt) },
)

private fun BackupSession.toEntity() = SessionEntity(
    id = id,
    title = title,
    createdAt = createdAt,
    updatedAt = updatedAt,
    totalInputTokens = totalInputTokens,
    totalOutputTokens = totalOutputTokens,
    totalCachedTokens = totalCachedTokens,
    totalCacheWriteTokens = totalCacheWriteTokens,
    requestCount = requestCount,
    lastInputTokens = lastInputTokens,
    projectId = projectId,
    compactionSummary = compactionSummary,
    compactionBefore = compactionBefore,
    modelSelectionJson = modelSelectionJson,
    workspaceSelectionJson = workspaceSelectionJson,
    conversationJson = conversationJson,
)

private fun BackupMessage.toEntity(sessionId: String) = MessageEntity(
    id = id,
    sessionId = sessionId,
    role = role,
    text = text,
    toolCallsJson = toolCallsJson,
    toolCallId = toolCallId,
    toolName = toolName,
    isError = isError,
    thinking = thinking,
    thinkingMs = thinkingMs,
    outputTokens = outputTokens,
    generationMs = generationMs,
    firstTokenMs = firstTokenMs,
    streamMs = streamMs,
    generationJson = generationJson,
    imagesJson = imagesJson,
    artifactJson = artifactJson,
    turnId = turnId,
    createdAt = createdAt,
)

private fun BackupUsage.toEntity(sessionId: String) = UsageEventEntity(
    sessionId = sessionId,
    providerName = providerName,
    model = model,
    inputTokens = inputTokens,
    outputTokens = outputTokens,
    cachedTokens = cachedTokens,
    cacheWriteTokens = cacheWriteTokens,
    createdAt = createdAt,
    turnId = turnId,
    cacheReported = cacheReported,
    inputPrice = inputPrice,
    cacheReadPrice = cacheReadPrice,
    cacheWritePrice = cacheWritePrice,
)
