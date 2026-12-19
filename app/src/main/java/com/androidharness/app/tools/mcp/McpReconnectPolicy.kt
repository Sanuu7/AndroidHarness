package com.androidharness.app.tools.mcp

import kotlinx.coroutines.joinAll
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * Persisted marker that a server connected successfully at least once
 * (via a run, a Test, or an OAuth completion). Only app-side servers from
 * mcp-servers.json are ever recorded; workspace `.harness/mcp.json` servers
 * stay lazy on purpose so a cloned repo's config never spawns commands at
 * app start (security-battery D1).
 */
@Serializable
data class McpStoredStatus(
    val toolCount: Int = 0,
    val connectedAtMs: Long = 0,
)

/**
 * Pure decision logic for startup auto-reconnect: reconnect exactly the
 * enabled app-side servers that connected successfully before. A past
 * failure never disqualifies a server, networks come up after the app
 * does, and a fresh attempt each launch is the whole point.
 */
object McpReconnectPolicy {

    private val json = Json { ignoreUnknownKeys = true }
    private val mapSerializer = MapSerializer(String.serializer(), McpStoredStatus.serializer())

    const val FAILURE_COOLDOWN_MS = 30_000L

    /** How long a message waits for servers that were already connecting when it started. */
    const val CONNECT_GRACE_MS = 3_000L

    /**
     * Waits up to [graceMs] for connects already under way, so tools that are a moment
     * away (app just opened, server just enabled) still reach the message. Returns
     * whether they all finished; a slow or dead server never holds a message longer.
     */
    suspend fun awaitInFlight(jobs: Collection<kotlinx.coroutines.Job>, graceMs: Long = CONNECT_GRACE_MS): Boolean =
        jobs.isEmpty() || kotlinx.coroutines.withTimeoutOrNull(graceMs) { jobs.joinAll(); true } == true

    /** Enabled, previously-connected servers to reconnect at startup. */
    fun candidates(
        servers: List<McpServerConfig>,
        stored: Map<String, McpStoredStatus>,
    ): List<McpServerConfig> = servers.filter { it.enabled && stored.containsKey(it.name) }

    /**
     * Whether a disconnected global server should be reconnected in the background.
     * Servers awaiting OAuth stay paused until the user signs in, and recent failures
     * cool down so repeated prompts or app resumes do not hammer a down endpoint.
     */
    fun shouldAttemptBackgroundConnect(
        enabled: Boolean,
        isAlive: Boolean,
        statusState: String?,
        lastFailedAtMs: Long?,
        nowMs: Long,
        cooldownMs: Long = FAILURE_COOLDOWN_MS,
        force: Boolean = false,
    ): Boolean {
        if (!enabled || isAlive) return false
        if (force) return true
        if (statusState == "auth") return false
        if (lastFailedAtMs != null && nowMs - lastFailedAtMs < cooldownMs) return false
        return true
    }

    fun parseStored(text: String): Map<String, McpStoredStatus> =
        runCatching { json.decodeFromString(mapSerializer, text) }.getOrDefault(emptyMap())

    fun serializeStored(stored: Map<String, McpStoredStatus>): String =
        json.encodeToString(mapSerializer, stored)
}
