package com.androidharness.app.data

import com.androidharness.app.data.db.CheckpointEntity
import com.androidharness.app.data.db.HarnessDao
import com.androidharness.app.data.db.TurnFirstPojo
import com.androidharness.app.workspace.WorkspaceFs
import java.util.UUID

/**
 * Stores pre-modification file snapshots so a turn can be rewound.
 * Snapshots are text-based (what the agent reads/writes is text).
 */
class CheckpointStore(private val dao: HarnessDao, val history: WorkspaceFileHistory? = null) {

    suspend fun saveVersion(sessionId: String, workspace: WorkspaceFs, path: String, reason: String, recordMissing: Boolean = false) {
        history?.record(sessionId, workspace, path, reason, recordMissing)
    }

    /** Capture the "before" state of [relPath] in [sessionId]'s workspace. */
    suspend fun snapshot(
        sessionId: String,
        turnId: String,
        workspace: WorkspaceFs,
        relPath: String,
    ) {
        saveVersion(sessionId, workspace, relPath, WorkspaceFileHistory.BEFORE_EDIT)
        // one snapshot per (turn, path), keep the earliest (pre-turn) state
        val existing = dao.checkpointsForTurn(sessionId, turnId)
        if (existing.any { it.relPath == relPath }) return

        val node = workspace.resolve(relPath)
        dao.insertCheckpoint(
            CheckpointEntity(
                id = UUID.randomUUID().toString(),
                sessionId = sessionId,
                turnId = turnId,
                relPath = relPath,
                contentB64 = if (node.exists && node.isFile) {
                    android.util.Base64.encodeToString(
                        node.readText().toByteArray(),
                        android.util.Base64.NO_WRAP,
                    )
                } else "",
                existedBefore = node.exists,
                wasDirectory = node.isDirectory,
                createdAt = System.currentTimeMillis(),
            )
        )
    }

    suspend fun turnsWithCheckpoints(sessionId: String): Set<String> =
        dao.turnsWithCheckpoints(sessionId).toSet()

    /** Checkpointed turns in chronological order (earliest snapshot first). */
    suspend fun turnsOrdered(sessionId: String): List<TurnFirstPojo> =
        dao.checkpointTurnsOrdered(sessionId)

    /**
     * Checkpointed turns from [from] on, oldest first. Turns deleted from the chat have no messages
     * left to place them, so their first snapshot does.
     */
    suspend fun turnsFrom(sessionId: String, messages: List<com.androidharness.app.core.ChatMessage>, from: Int): List<String> {
        val present = messages.mapNotNullTo(HashSet()) { it.turnId }
        val later = messages.drop(from).mapNotNullTo(HashSet()) { it.turnId }
        return turnsOrdered(sessionId).filter {
            it.turnId in later || it.turnId !in present && !isUndo(it.turnId) && it.firstAt >= messages[from].createdAt
        }.map { it.turnId }
    }

    /** All checkpoints for the given turns (any order). */
    suspend fun entitiesForTurns(sessionId: String, turnIds: List<String>): List<CheckpointEntity> =
        turnIds.flatMap { dao.checkpointsForTurn(sessionId, it) }

    /** Files that undoing [turnIds] would put back although something other than this chat has changed them. */
    suspend fun changedOutside(sessionId: String, turnIds: List<String>, workspace: WorkspaceFs): List<String> {
        val oldest = entitiesForTurns(sessionId, turnIds).filterNot { it.wasDirectory }
            .groupBy { com.androidharness.app.workspace.normalizeRelPath(it.relPath) }
            .mapValues { (_, saved) -> saved.minOf { it.createdAt } }
        return if (oldest.isEmpty()) emptyList() else history?.changedOutside(sessionId, workspace, oldest).orEmpty()
    }

    /**
     * Restore the workspace to its state before [turnId]: replay that turn's
     * snapshots, then drop only those restored successfully. Returns how many paths restored cleanly and
     * how many failed (failures were previously silent, the UI now reports
     * them so "undo" can't quietly lie). [RewindResult.paths] lists every
     * restored relPath so callers can refresh derived state. Paths in [keep] stay as they are on
     * disk, along with the folders holding them; their snapshots are dropped.
     */
    suspend fun rewind(sessionId: String, turnId: String, workspace: WorkspaceFs, keep: Set<String> = emptySet()): RewindResult {
        val (kept, checkpoints) = dao.checkpointsForTurn(sessionId, turnId).partition { cp ->
            val path = com.androidharness.app.workspace.normalizeRelPath(cp.relPath)
            path in keep || keep.any { it.startsWith("$path/") }
        }
        // Back up every current file before consuming any original checkpoint.
        // A failed backup must leave the entire turn untouched.
        checkpoints.forEach { saveVersion(sessionId, workspace, it.relPath, "before rewind") }
        var restored = 0
        var failed = 0
        val paths = LinkedHashSet<String>()
        val ordered = checkpoints.sortedWith(compareBy<com.androidharness.app.data.db.CheckpointEntity> {
            when { it.wasDirectory -> 0; !it.existedBefore && workspace.resolve(it.relPath).isDirectory -> 2; else -> 1 }
        }.thenByDescending { it.relPath.count { c -> c == '/' } })
        ordered.forEach { cp ->
            val ok = runCatching {
                val node = workspace.resolve(cp.relPath)
                when {
                    !cp.existedBefore -> if (node.exists) {
                        // Never recursively delete untracked work added to an
                        // agent-created directory by a shell or another chat.
                        check(!node.isDirectory || node.list().isEmpty()) { "Directory contains untracked files: ${cp.relPath}" }
                        check(node.delete()) { "Could not delete ${cp.relPath}" }
                    }
                    !cp.wasDirectory -> {
                        val text = String(java.util.Base64.getDecoder().decode(cp.contentB64), Charsets.UTF_8)
                        node.writeText(text)
                    }
                    // Directory the agent removed comes back (empty).
                    cp.wasDirectory -> {
                        if (!node.exists) node.mkdirs()
                        check(node.isDirectory) { "Could not restore directory ${cp.relPath}" }
                    }
                }
                saveVersion(sessionId, workspace, cp.relPath, "after rewind", recordMissing = true)
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.isSuccess
            if (ok) {
                dao.deleteCheckpoint(cp)
                restored++
                paths += cp.relPath
            } else {
                failed++
            }
        }
        if (failed == 0) kept.forEach { dao.deleteCheckpoint(it) }
        return RewindResult(restored, failed, paths)
    }

    data class RewindResult(
        val restored: Int,
        val failed: Int,
        val paths: Set<String> = emptySet(),
    )

    suspend fun clearSession(sessionId: String) {
        dao.deleteCheckpoints(sessionId)
    }

    companion object {
        private const val UNDO_PREFIX = "undo-"

        /** Id for the snapshot taken before a single file or section is undone. It never belonged to a chat turn. */
        fun newUndoId(): String = UNDO_PREFIX + UUID.randomUUID()
        fun isUndo(turnId: String): Boolean = turnId.startsWith(UNDO_PREFIX)
    }
}
