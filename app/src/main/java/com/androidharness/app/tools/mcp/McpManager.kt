package com.androidharness.app.tools.mcp

import android.content.Context
import android.net.Uri
import com.androidharness.app.data.KeyStoreManager
import com.androidharness.app.data.env.EnvState
import com.androidharness.app.data.env.LinuxEnvironmentManager
import com.androidharness.app.tools.Tool
import com.androidharness.app.tools.ToolFailure
import com.androidharness.app.workspace.WorkspaceFs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Global server list persisted to filesDir/mcp-servers.json, like BgProcessStore.
 * Supports stdio servers (spawned as app-tier children) and remote http/sse
 * servers, including the MCP OAuth 2.1 flow: a 401 during connect flips the
 * server to the "auth" state, [startAuthentication] runs discovery +
 * dynamic client registration and returns the browser URL, and
 * [completeAuthentication] finishes the PKCE exchange from the redirect.
 */
class McpManager(
    private val context: Context,
    private val linuxEnv: LinuxEnvironmentManager,
    private val keys: KeyStoreManager,
    private val codeGraph: com.androidharness.app.data.env.CodeGraphManager? = null,
    private val configuration: com.androidharness.app.config.HarnessConfigRepository? = null,
) {

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val storeFile = File(context.filesDir, "mcp-servers.json")
    private val ioLock = Mutex()
    private val httpClient = mcpHttpClient()

    private val _configTampered = MutableStateFlow(false)
    /**
     * True when mcp-servers.json failed its integrity check (edited out-of-band
     * or corrupted) and its contents were refused. Re-saving any server clears it.
     */
    val configTampered: StateFlow<Boolean> = _configTampered

    private val _servers = MutableStateFlow<List<McpServerConfig>>(loadServers())
    val servers: StateFlow<List<McpServerConfig>> = _servers

    private val _statuses = MutableStateFlow<Map<String, McpServerStatus>>(emptyMap())
    val statuses: StateFlow<Map<String, McpServerStatus>> = _statuses

    private val connections = HashMap<String, McpConnection>()
    private val workspaceLeases = HashMap<String, MutableSet<String>>()
    private val workspaceUsers = HashMap<String, Int>()

    /** Project command servers live only as long as runs that captured their exact definition. */
    fun releaseWorkspaceTools(leaseId: String) {
        synchronized(connections) {
            workspaceLeases.remove(leaseId).orEmpty().forEach { name ->
                val remaining = (workspaceUsers[name] ?: 1) - 1
                if (remaining > 0) workspaceUsers[name] = remaining
                else {
                    workspaceUsers.remove(name)
                    connections.remove(name)?.close()
                    _statuses.update { it - name }
                }
            }
        }
    }
    private fun retainWorkspaceTool(leaseId: String, name: String) {
        synchronized(connections) {
            if (workspaceLeases.getOrPut(leaseId) { mutableSetOf() }.add(name))
                workspaceUsers[name] = (workspaceUsers[name] ?: 0) + 1
        }
    }

    /** Serializes connection creation per server so a startup reconnect and
     * an early run cannot spawn two processes for the same name. */
    private val connectLocks = HashMap<String, Mutex>()
    private fun lockFor(name: String): Mutex =
        synchronized(connectLocks) { connectLocks.getOrPut(name) { Mutex() } }

    /** Background connects under way, one per server, so nudges never pile up and a message can wait briefly. */
    private val connectingInFlight = ConcurrentHashMap<String, Job>()
    /** Connects a message already waited on, so one slow attempt delays at most one message. */
    private val graceSpent = ConcurrentHashMap.newKeySet<Job>()
    /** Timestamp of each server's last failed connect attempt, for background backoff. */
    private val lastFailedAt = ConcurrentHashMap<String, Long>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    companion object {
        /** Tight handshake ceiling for remote HTTP/SSE MCP servers so down endpoints fail fast. */
        internal const val REMOTE_HANDSHAKE_TIMEOUT_MS = 10_000L
    }

    /** "Connected at least once" markers, kept so a restart can reconnect. */
    private val statusFile = File(context.filesDir, "mcp-status.json")
    private var storedStatuses: Map<String, McpStoredStatus> =
        runCatching { McpReconnectPolicy.parseStored(statusFile.readText()) }.getOrDefault(emptyMap())

    init {
        autoReconnect()
    }

    /** resource_metadata URLs from each server's last 401 challenge. */
    private val authChallenges = ConcurrentHashMap<String, String>()

    private data class PendingAuth(
        val serverName: String,
        val state: String,
        val verifier: String,
        val context: McpOAuthContext,
    )
    @Volatile private var pendingAuth: PendingAuth? = null
    private val oauthMutexes = HashMap<String, Mutex>()

    private fun loadServers(): List<McpServerConfig> {
        if (!storeFile.exists()) return emptyList()
        val text = runCatching { storeFile.readText() }.getOrNull() ?: return emptyList()
        val parsed = runCatching { json.decodeFromString<List<McpServerConfig>>(text) }.getOrNull()
        // Integrity: the .hmac sidecar is written only by the app alongside each
        // save. A mismatch means the file was edited out-of-band or corrupted,
        // refuse the contents loudly instead of spawning whatever it now defines.
        val expected = computeConfigHmac(text.toByteArray())
        val stored = runCatching { configHmacFile().readText().trim() }.getOrNull()
        if (expected != null && stored != null && stored != expected) {
            runCatching {
                storeFile.delete()
                configHmacFile().delete()
            }
            _configTampered.value = true
            return emptyList()
        }
        if (expected != null && stored == null) {
            // First launch after this change existed: adopt the current file.
            runCatching { configHmacFile().writeText(expected) }
        }
        return parsed ?: emptyList()
    }

    private suspend fun persist(list: List<McpServerConfig>) {
        _servers.value.filter { previous -> list.none { it == previous } }.forEach { disconnect(it.name) }
        _servers.value = list
        ioLock.withLock {
            withContext(Dispatchers.IO) {
                runCatching {
                    val tmp = File(storeFile.parentFile, storeFile.name + ".tmp")
                    tmp.writeText(json.encodeToString(list))
                    tmp.renameTo(storeFile)
                    computeConfigHmac(storeFile.readBytes())?.let {
                        configHmacFile().writeText(it)
                    }
                }
            }
        }
        // An app-side save re-establishes integrity after any tamper refusal.
        _configTampered.value = false
    }

    private fun configHmacFile() = File(storeFile.parentFile, storeFile.name + ".hmac")

    /**
     * HMAC-SHA256 over the config bytes, keyed by a non-exportable AndroidKeyStore
     * key. Null when Keystore is unavailable, verification then degrades to
     * accept, never to bricking the server list.
     */
    private fun computeConfigHmac(data: ByteArray): String? = runCatching {
        val key = runCatching {
            val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getKey("mcp_config_hmac", null) as? javax.crypto.SecretKey) ?: run {
                val gen = javax.crypto.KeyGenerator.getInstance("HmacSHA256", "AndroidKeyStore")
                gen.init(
                    android.security.keystore.KeyGenParameterSpec.Builder(
                        "mcp_config_hmac",
                        android.security.keystore.KeyProperties.PURPOSE_SIGN or
                            android.security.keystore.KeyProperties.PURPOSE_VERIFY,
                    ).setDigests(android.security.keystore.KeyProperties.DIGEST_SHA256).build(),
                )
                gen.generateKey()
            }
        }.getOrNull() ?: return@runCatching null
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(key)
        android.util.Base64.encodeToString(mac.doFinal(data), android.util.Base64.NO_WRAP)
    }.getOrNull()

    suspend fun importDisabledServers(configs: List<McpServerConfig>) = ioLock.withLock {
        withContext(Dispatchers.IO) {
            val names = _servers.value.map { it.name }.toMutableSet()
            val imported = configs.map { config ->
                var name = config.name + " (restored)"
                var suffix = 2
                while (name in names) name = config.name + " (restored ${suffix++})"
                names.add(name)
                config.copy(name = name, enabled = false)
            }
            val list = _servers.value + imported
            val bytes = json.encodeToString(list).toByteArray(Charsets.UTF_8)
            val signature = computeConfigHmac(bytes) ?: error("Cannot protect restored MCP configuration.")
            val atomic = android.util.AtomicFile(storeFile)
            val stream = atomic.startWrite()
            try {
                stream.write(bytes)
                atomic.finishWrite(stream)
            } catch (e: Exception) {
                atomic.failWrite(stream)
                throw e
            }
            configHmacFile().writeText(signature)
            _servers.value = list
            _configTampered.value = false
        }
    }

    suspend fun addServer(config: McpServerConfig) {
        persist(_servers.value.filterNot { it.name == config.name } + config)
        lastFailedAt.remove(config.name)
        if (config.enabled) connectInBackground(config, force = true)
    }

    suspend fun removeServer(name: String) {
        disconnect(name)
        lastFailedAt.remove(name)
        keys.removeMcpOAuthState(name)
        persist(_servers.value.filterNot { it.name == name })
        storedStatuses = storedStatuses - name
        runCatching { statusFile.writeText(McpReconnectPolicy.serializeStored(storedStatuses)) }
    }

    suspend fun setServerEnabled(name: String, enabled: Boolean) {
        persist(_servers.value.map { if (it.name == name) it.copy(enabled = enabled) else it })
        if (enabled) {
            lastFailedAt.remove(name)
            _servers.value.firstOrNull { it.name == name }?.let { connectInBackground(it, force = true) }
        }
    }

    fun disconnect(name: String) {
        synchronized(connections) { connections.remove(name) }?.close()
        _statuses.update { it - name }
    }

    private fun onConnectionLost(name: String) {
        synchronized(connections) { connections.remove(name) }?.close()
        lastFailedAt[name] = System.currentTimeMillis()
        _statuses.update { it + (name to McpServerStatus("failed", error = "Connection lost")) }
    }

    /** Returns the cached connection if alive, otherwise evicts any dead instance without blocking. */
    private fun liveConnection(name: String): McpConnection? {
        val stale = synchronized(connections) {
            val existing = connections[name] ?: return null
            if (existing.isAlive) return existing
            connections.remove(name)
        }
        stale?.close()
        _statuses.update { current ->
            if (current[name]?.state == "connected") current + (name to McpServerStatus("failed", error = "Connection lost"))
            else current
        }
        return null
    }

    fun disconnectAll() {
        synchronized(connections) { connections.values.toList() }.forEach { it.close() }
        synchronized(connections) { connections.clear() }
        _statuses.value = emptyMap()
    }

    /** Server status snapshot for Settings; entries exist once a connect was attempted. */
    fun statusFor(name: String): McpServerStatus? = _statuses.value[name]

    /** Per-workspace `.harness/mcp.json` configs (ecosystem-standard format). */
    fun configuration(workspace: WorkspaceFs): com.androidharness.app.config.HarnessConfig =
        configuration?.load(workspace) ?: com.androidharness.app.config.HarnessConfigLoader().load(workspace)

    fun workspaceConfigs(workspace: WorkspaceFs, snapshot: com.androidharness.app.config.HarnessConfig = configuration(workspace)): List<McpServerConfig> {
        val node = workspace.resolve(McpNames.WORKSPACE_CONFIG)
        val legacy = if (node.exists && node.isFile) McpConfigParser.parse(node.readText()) else emptyList()
        return legacy.filterNot { old -> snapshot.servers.any { it.name.equals(old.name, true) } } + snapshot.servers
    }

    fun workspaceConnectionName(workspace: WorkspaceFs, config: McpServerConfig): String =
        config.name + "_ws_" + sha256(workspace.displayPath + config.deviceLocal + json.encodeToString(McpServerConfig.serializer(), config)).take(12)

    // --- Workspace trust (security-battery D1) ----------------------------------

    /** Approvals from before per-item trust: workspace path plus a hash of all its config text. */
    private val approvalsFile = File(context.filesDir, "mcp-approvals.json")
    private val workspaceApprovals: Map<String, Long> =
        runCatching {
            json.decodeFromString<Map<String, Long>>(approvalsFile.readText())
        }.getOrDefault(emptyMap())

    private val trustFile = File(context.filesDir, "mcp-trust.json")
    private val trustLock = Any()
    private var trustRecords: Map<String, WorkspaceTrustRecord> =
        runCatching {
            json.decodeFromString<Map<String, WorkspaceTrustRecord>>(trustFile.readText())
        }.getOrDefault(emptyMap())
    private val _trustRevision = MutableStateFlow(0)
    /** Bumps whenever any workspace's trust mode or approvals change. */
    val trustRevision: StateFlow<Int> = _trustRevision

    private fun sha256(text: String): String = WorkspaceTrust.sha256(text)

    /** Stable key for a workspace's current config content: path plus content hash. */
    private fun approvalKey(workspace: WorkspaceFs, configText: String): String =
        "${trustKey(workspace)}:${sha256(configText)}"

    private fun trustKey(workspace: WorkspaceFs): String = workspace.shellRoot?.absolutePath ?: workspace.displayPath

    private fun workspaceConfigText(workspace: WorkspaceFs, snapshot: com.androidharness.app.config.HarnessConfig): String? {
        val node = workspace.resolve(McpNames.WORKSPACE_CONFIG)
        val legacy = if (node.exists && node.isFile) node.readText() else null
        if (!snapshot.present) return legacy
        // Bind resolved transport settings as well: changing a secret/file substitution invalidates approval.
        val transports = json.encodeToString(kotlinx.serialization.builtins.ListSerializer(McpServerConfig.serializer()), snapshot.servers)
        return legacy.orEmpty() + "\nHarness configuration\n" + snapshot.trustPayload + "\n" + sha256(transports)
    }

    private fun saveTrust(workspace: WorkspaceFs, record: WorkspaceTrustRecord) {
        synchronized(trustLock) {
            trustRecords = trustRecords + (trustKey(workspace) to record)
            runCatching {
                val tmp = File(trustFile.parentFile, trustFile.name + ".tmp")
                tmp.writeText(json.encodeToString(MapSerializer(String.serializer(), WorkspaceTrustRecord.serializer()), trustRecords))
                tmp.renameTo(trustFile)
            }
        }
        _trustRevision.update { it + 1 }
    }

    /** Everything this workspace can run: its servers, plugins, language servers and bin folders. */
    fun trustItems(workspace: WorkspaceFs, snapshot: com.androidharness.app.config.HarnessConfig = configuration(workspace)): List<TrustItem> =
        WorkspaceTrust.items(workspaceConfigs(workspace, snapshot), snapshot)

    /** The trust mode and approvals saved for this workspace. */
    fun trustRecord(workspace: WorkspaceFs, snapshot: com.androidharness.app.config.HarnessConfig = configuration(workspace)): WorkspaceTrustRecord {
        synchronized(trustLock) { trustRecords[trustKey(workspace)] }?.let { return it }
        // An approval from before per-item trust still covers today's exact config, so updating never asks again.
        val legacy = workspaceConfigText(workspace, snapshot)?.let { workspaceApprovals.containsKey(approvalKey(workspace, it)) } == true
        if (!legacy) return WorkspaceTrustRecord()
        return WorkspaceTrust.approve(WorkspaceTrustRecord(), trustItems(workspace, snapshot), System.currentTimeMillis())
            .also { saveTrust(workspace, it) }
    }

    /** Servers and plugins that are new or changed and wait for the user's answer. */
    fun pendingTrustItems(workspace: WorkspaceFs, snapshot: com.androidharness.app.config.HarnessConfig = configuration(workspace)): List<TrustItem> =
        WorkspaceTrust.pending(trustItems(workspace, snapshot), trustRecord(workspace, snapshot))

    /** True when nothing in this workspace waits for approval. */
    fun isWorkspaceApproved(workspace: WorkspaceFs, snapshot: com.androidharness.app.config.HarnessConfig = configuration(workspace)): Boolean =
        pendingTrustItems(workspace, snapshot).isEmpty()

    /** The configuration a run may use: only the servers, plugins, language servers and bin folders the user trusts. */
    fun approvedConfiguration(workspace: WorkspaceFs, snapshot: com.androidharness.app.config.HarnessConfig = configuration(workspace)): com.androidharness.app.config.HarnessConfig {
        val record = trustRecord(workspace, snapshot)
        val keys = trustItems(workspace, snapshot).filter { WorkspaceTrust.approved(it, record) }.map { it.key }.toSet()
        return WorkspaceTrust.restrict(snapshot, keys)
    }

    /** Changes whenever anything runnable in the workspace changes, so a stale dialog cannot approve newer code. */
    fun approvalFingerprint(workspace: WorkspaceFs, snapshot: com.androidharness.app.config.HarnessConfig = configuration(workspace)): String =
        WorkspaceTrust.fingerprint(trustItems(workspace, snapshot))

    /** Approves the items named by [keys] at their current content, or every item when [keys] is null. */
    fun approveWorkspace(workspace: WorkspaceFs, snapshot: com.androidharness.app.config.HarnessConfig = configuration(workspace), keys: Set<String>? = null) {
        val items = trustItems(workspace, snapshot).filter { keys == null || it.key in keys }
        saveTrust(workspace, WorkspaceTrust.approve(trustRecord(workspace, snapshot), items, System.currentTimeMillis()))
    }

    /** Remembers the items named by [keys] as not allowed, so they stop asking until they change. */
    fun declineWorkspace(workspace: WorkspaceFs, snapshot: com.androidharness.app.config.HarnessConfig = configuration(workspace), keys: Set<String>) {
        val items = trustItems(workspace, snapshot).filter { it.key in keys }
        if (items.isNotEmpty()) saveTrust(workspace, WorkspaceTrust.decline(trustRecord(workspace, snapshot), items, System.currentTimeMillis()))
    }

    /** Forgets every answer for this workspace, so each server and plugin asks again. The trust mode stays. */
    fun forgetWorkspaceAnswers(workspace: WorkspaceFs, snapshot: com.androidharness.app.config.HarnessConfig = configuration(workspace)) {
        val record = trustRecord(workspace, snapshot)
        saveTrust(workspace, WorkspaceTrust.forget(record, record.items.keys + record.declined.keys, System.currentTimeMillis()))
    }

    /** Pending items with whether each one is new or changed. */
    fun trustPrompts(workspace: WorkspaceFs, snapshot: com.androidharness.app.config.HarnessConfig = configuration(workspace)): List<TrustPrompt> {
        val record = trustRecord(workspace, snapshot)
        return WorkspaceTrust.pending(trustItems(workspace, snapshot), record).map { TrustPrompt(it, WorkspaceTrust.state(it, record)) }
    }

    fun setTrustMode(workspace: WorkspaceFs, mode: WorkspaceTrustMode, snapshot: com.androidharness.app.config.HarnessConfig = configuration(workspace)) {
        saveTrust(workspace, trustRecord(workspace, snapshot).copy(mode = mode, updatedAt = System.currentTimeMillis()))
    }

    /**
     * Tools for the next run: enabled global servers plus the workspace file's
     * servers (workspace wins on name collisions). Servers that fail to
     * connect are skipped with a recorded status; they never block the run.
     *
     * Workspace-file servers only connect after the user approved this exact
     * config content (security-battery D1): a cloned repo's mcp.json never
     * spawns commands until a chat dialog says so. Global servers are
     * unaffected by the gate.
     */
    suspend fun activeTools(workspace: WorkspaceFs, snapshot: com.androidharness.app.config.HarnessConfig = configuration(workspace), permissionMode: com.androidharness.app.agent.PermissionMode = com.androidharness.app.agent.PermissionMode.FULL_AUTO, leaseId: String? = null): List<Tool> {
        val global = _servers.value.filter { it.enabled }
        val record = trustRecord(workspace, snapshot)
        val items = trustItems(workspace, snapshot).associateBy { it.key }
        val (ws, held) = workspaceConfigs(workspace, snapshot).filter { it.enabled }
            .filter { ws -> global.none { it.name.equals(ws.name, ignoreCase = true) } }
            .partition { server -> items["server:${server.name}"]?.let { WorkspaceTrust.approved(it, record) } == true }
        // Record why a workspace tool is absent so Settings/health
        // surfaces the reason instead of a silent skip.
        held.forEach { server ->
            _statuses.update {
                it + (server.name to McpServerStatus(
                    "blocked",
                    error = if (record.mode == WorkspaceTrustMode.BLOCK_ALL) "This workspace is set to never run its own tools. Change it in Configuration settings."
                        else "Project tools need approval in chat or Configuration settings before they can run.",
                ))
            }
        }
        val configs = (global + ws).filter { server ->
            val startup = object : Tool {
                override val name = if (server.isRemote) "http_request" else "shell"
                override val description = "MCP startup"
                override val parametersSchema = kotlinx.serialization.json.JsonObject(emptyMap())
                override val isReadOnly = false
                override suspend fun execute(args: kotlinx.serialization.json.JsonObject, ctx: com.androidharness.app.tools.ToolContext) = error("Not executable")
            }
            val profile = snapshot.agents[snapshot.defaultAgent]
            val blocked = com.androidharness.app.config.ConfigToolPolicy.permission(snapshot, startup, permissionMode) == "deny" ||
                profile?.tools?.any { (rule, enabled) -> !enabled && com.androidharness.app.config.ConfigToolPolicy.matches(rule, startup) } == true
            if (blocked) _statuses.update { it + (server.name to McpServerStatus("blocked", error = "Project configuration blocks this server's startup.")) }
            !blocked
        }
        val tools = mutableListOf<Tool>()
        try {
            val automaticCommandsAllowed = permissionMode == com.androidharness.app.agent.PermissionMode.FULL_ACCESS ||
                snapshot.permissions.values.none { it in setOf("ask", "deny") }
            if (automaticCommandsAllowed) codeGraph?.agentTools(workspace)?.let { tools.addAll(it) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("CodeGraph", "MCP startup failed; keeping CLI tools available", e)
        }
        if (configs.isEmpty()) return tools

        val cwd = workspace.shellRoot ?: context.filesDir
        // Workspace-scoped and SSH-forwarded servers connect lazily on first use in parallel;
        // global app-side servers are maintained in the background so prompts never wait on them.
        data class LazyServer(
            val original: McpServerConfig,
            val config: McpServerConfig,
            val dir: File,
            val remote: com.androidharness.app.workspace.SshFs?,
        )
        val lazyServers = mutableListOf<LazyServer>()
        // Global servers that were already connecting when this message started (app launch,
        // resume, just enabled). Worth a short wait; a server that failed recently is never here.
        val connecting = mutableListOf<Pair<McpServerConfig, Job>>()
        for (original in configs) {
            val remote = (workspace as? com.androidharness.app.workspace.SshFs)?.takeUnless { original.isRemote || original.deviceLocal }
            val isProject = ws.any { it.name == original.name }
            // An approved attempt now has its workspace-specific status; retire the earlier approval notice.
            if (isProject) _statuses.update { it - original.name }
            val identity = if (!isProject && remote == null) original.name else workspaceConnectionName(workspace, original)
            val config = original.copy(name = identity)
            if (isProject && leaseId != null) retainWorkspaceTool(leaseId, config.name)

            if (!isProject && remote == null) {
                val conn = liveConnection(original.name)
                if (conn != null) {
                    tools += conn.tools.map { info ->
                        McpToolAdapter(original.name, info, conn) { onConnectionLost(original.name) }
                    }
                } else {
                    connectingInFlight[original.name]
                        ?.takeIf { original.isRemote || linuxEnv.state.value is EnvState.Ready }
                        ?.takeIf { graceSpent.add(it) }
                        ?.let { connecting += original to it }
                    // Otherwise not live: leave it out of this message and nudge a background reconnect.
                    connectInBackground(original, force = false)
                }
            } else {
                val existing = liveConnection(config.name)
                if (existing != null) {
                    tools += existing.tools.map { info ->
                        McpToolAdapter(original.name, info, existing) { disconnect(config.name) }
                    }
                } else {
                    lazyServers += LazyServer(original, config, if (original.deviceLocal) context.filesDir else cwd, remote)
                }
            }
        }
        if (connecting.isNotEmpty()) {
            McpReconnectPolicy.awaitInFlight(connecting.map { it.second })
            for ((original, _) in connecting) {
                val conn = liveConnection(original.name) ?: continue
                tools += conn.tools.map { info ->
                    McpToolAdapter(original.name, info, conn) { onConnectionLost(original.name) }
                }
            }
        }
        if (lazyServers.isNotEmpty()) {
            val connected = coroutineScope {
                lazyServers.map { target ->
                    async { target to connectionFor(target.config, target.dir, target.remote) }
                }.awaitAll()
            }
            for ((target, conn) in connected) {
                if (conn == null) continue
                tools += conn.tools.map { info ->
                    McpToolAdapter(target.original.name, info, conn) { disconnect(target.config.name) }
                }
            }
        }
        return tools
    }

    /** Live connection if healthy; otherwise fresh connect (single attempt for remote/SSH, one cold-start retry for local stdio). */
    private suspend fun connectionFor(config: McpServerConfig, cwd: File, remote: com.androidharness.app.workspace.SshFs? = null): McpConnection? =
        lockFor(config.name).withLock {
            synchronized(connections) { connections[config.name] }?.let { existing ->
                if (existing.isAlive) return@withLock existing
                synchronized(connections) { connections.remove(config.name) }
                existing.close()
            }
            tryConnect(config, cwd, remote)?.let { connected ->
                synchronized(connections) { connections[config.name] = connected }
                return@withLock connected
            }
            if (config.isRemote || remote != null) return@withLock null
            // One retry: local stdio server binaries sometimes crash once on a cold start.
            tryConnect(config, cwd)?.let { connected ->
                synchronized(connections) { connections[config.name] = connected }
                return@withLock connected
            }
            null
        }

    /**
     * Non-blocking background reconnect pass for enabled global servers. Safe to
     * call on app resume; respects per-server failure cooldown and skips servers
     * already connected, connecting, or awaiting OAuth.
     */
    fun reconnectBackground() {
        _servers.value.filter { it.enabled }.forEach { config ->
            connectInBackground(config, force = false)
        }
    }

    private fun connectInBackground(config: McpServerConfig, force: Boolean) {
        val alive = synchronized(connections) { connections[config.name]?.isAlive == true }
        val statusState = _statuses.value[config.name]?.state
        if (!McpReconnectPolicy.shouldAttemptBackgroundConnect(
                enabled = config.enabled,
                isAlive = alive,
                statusState = statusState,
                lastFailedAtMs = lastFailedAt[config.name],
                nowMs = System.currentTimeMillis(),
                force = force,
            )
        ) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                if (!config.isRemote) {
                    linuxEnv.state.first { it is EnvState.Ready }
                }
                val current = _servers.value.firstOrNull { it.name == config.name }
                if (current == null || !current.enabled) return@launch
                connectionFor(current, context.filesDir)
            } finally {
                connectingInFlight.remove(config.name, coroutineContext.job)
                graceSpent.remove(coroutineContext.job)
            }
        }
        if (connectingInFlight.putIfAbsent(config.name, job) != null) {
            job.cancel()
            return
        }
        job.start()
    }

    /**
     * Records that this server connected successfully, but only for app-side
     * servers: workspace `.harness/mcp.json` entries must never earn an
     * auto-reconnect (they would spawn commands at startup, the D1 vector).
     */
    private fun recordConnected(name: String, toolCount: Int) {
        if (_servers.value.none { it.name == name }) return
        storedStatuses = storedStatuses + (name to McpStoredStatus(toolCount, System.currentTimeMillis()))
        runCatching { statusFile.writeText(McpReconnectPolicy.serializeStored(storedStatuses)) }
    }

    /**
     * Startup auto-reconnect: servers that connected successfully before come
     * back on their own after the app dies or restarts, so MCP tools are
     * usable (and Settings shows real statuses) without a run or a manual
     * Test first. Remote servers connect immediately; stdio servers wait for
     * the toolchain to be Ready, because connecting before bash exists would
     * record a bogus failure.
     */
    private fun autoReconnect() {
        val candidates = McpReconnectPolicy.candidates(_servers.value, storedStatuses)
        candidates.forEach { config -> connectInBackground(config, force = true) }
    }

    private suspend fun tryConnect(config: McpServerConfig, cwd: File, remote: com.androidharness.app.workspace.SshFs? = null): McpConnection? {
        _statuses.update { it + (config.name to McpServerStatus("connecting")) }
        val conn = McpConnection(
            serverName = config.name,
            config = config,
            processFactory = { cwd2 ->
                if (remote == null) spawnStdio(config, cwd2) else {
                    val env = config.env.entries.joinToString(" ") { (k, v) ->
                        require(k.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) { "Invalid environment name" }
                        "$k=${v.shellQuoted()}"
                    }
                    val command = (listOf(config.command) + config.args).joinToString(" ") { it.shellQuoted() }
                    remote.connections.process(remote.location.connectionId, "env $env $command", remote.root)
                }
            },
            authHeader = { authHeaderFor(config.name) },
            handshakeTimeoutMs = if (config.isRemote) REMOTE_HANDSHAKE_TIMEOUT_MS else 15_000L,
            httpClient = httpClient,
        )
        try {
            conn.connect(cwd)
            lastFailedAt.remove(config.name)
            _statuses.update {
                it + (config.name to McpServerStatus("connected", toolCount = conn.tools.size))
            }
            recordConnected(config.name, conn.tools.size)
            return conn
        } catch (e: McpAuthRequiredException) {
            conn.close()
            lastFailedAt.remove(config.name)
            recordAuth(config.name, e)
            return null
        } catch (e: kotlinx.coroutines.CancellationException) {
            conn.close()
            throw e
        } catch (e: Exception) {
            conn.close()
            lastFailedAt[config.name] = System.currentTimeMillis()
            _statuses.update {
                it + (config.name to McpServerStatus("failed", error = e.message ?: "unknown error"))
            }
            return null
        }
    }

    /** Records an OAuth challenge so Settings shows the Authenticate button. */
    private fun recordAuth(name: String, e: McpAuthRequiredException) {
        // Metadata is optional on a 401; ConcurrentHashMap cannot store null.
        // Forget any earlier URL so discovery falls back to this server's URL.
        val metadataUrl = e.resourceMetadataUrl
        if (metadataUrl == null) authChallenges.remove(name)
        else authChallenges[name] = metadataUrl
        _statuses.update {
            it + (name to McpServerStatus(
                "auth",
                error = "Authorization required. Tap Authenticate to connect your account.",
                needsAuth = true,
            ))
        }
    }

    /**
     * Spawns a stdio server as an app-tier child via the same builder the
     * shell tool uses (linker-launched bash + Termux-prefix env), so plain
     * command names like `npx` or `python3` resolve. Stderr goes to a cache
     * log. Remote servers never touch this.
     */
    private fun spawnStdio(config: McpServerConfig, cwd: File): Process {
        if (linuxEnv.bashExecutable() == null) {
            throw ToolFailure(
                "The MCP server '${config.name}' needs node/python from the Linux environment. " +
                    "Install it in Settings → Terminal & environment first.",
            )
        }
        val commandLine = buildString {
            append(config.command.shellQuoted())
            config.args.forEach { append(' ').append(it.shellQuoted()) }
        }
        val pb = linuxEnv.shellProcessBuilder(commandLine)
        config.env.forEach { (k, v) -> pb.environment()[k] = v }
        pb.directory(cwd)
        pb.redirectError(ProcessBuilder.Redirect.appendTo(logFile(config.name)))
        return pb.start()
    }

    /**
     * Fresh connection for the Test-connection button. If the tested config matches
     * an enabled global server, the live connection is retained so chat can use it
     * immediately; otherwise it is closed when the test finishes.
     */
    suspend fun testConnection(config: McpServerConfig): Result<Int> = withContext(Dispatchers.IO) {
        lastFailedAt.remove(config.name)
        _statuses.update { it + (config.name to McpServerStatus("connecting")) }
        val conn = McpConnection(
            serverName = config.name,
            config = config,
            processFactory = { cwd -> spawnStdio(config, cwd) },
            authHeader = { authHeaderFor(config.name) },
            handshakeTimeoutMs = if (config.isRemote) REMOTE_HANDSHAKE_TIMEOUT_MS else 15_000L,
            httpClient = httpClient,
        )
        var retained = false
        try {
            conn.connect(context.filesDir)
            val toolCount = conn.tools.size
            if (_servers.value.any { it == config && it.enabled }) {
                lockFor(config.name).withLock {
                    if (_servers.value.any { it == config && it.enabled }) {
                        val previous = synchronized(connections) { connections.put(config.name, conn) }
                        previous?.close()
                        retained = true
                    }
                }
            }
            _statuses.update {
                it + (config.name to McpServerStatus("connected", toolCount = toolCount))
            }
            // A successful Test counts as "connected before", so this server
            // starts reconnecting on future launches too.
            recordConnected(config.name, toolCount)
            Result.success(toolCount)
        } catch (e: McpAuthRequiredException) {
            recordAuth(config.name, e)
            Result.failure(e)
        } catch (e: Exception) {
            lastFailedAt[config.name] = System.currentTimeMillis()
            _statuses.update {
                it + (config.name to McpServerStatus("failed", error = e.message ?: "unknown error"))
            }
            Result.failure(e)
        } finally {
            if (!retained) conn.close()
        }
    }

    // --- OAuth -------------------------------------------------------------------

    /**
     * Runs discovery + dynamic client registration and returns the browser
     * URL for the user to approve access. The PKCE verifier and state are
     * held in memory until [completeAuthentication] consumes the redirect.
     */
    suspend fun startAuthentication(name: String): Result<String> = withContext(Dispatchers.IO) {
        val config = _servers.value.firstOrNull { it.name == name }
            ?: return@withContext Result.failure(IllegalArgumentException("Unknown MCP server '$name'"))
        val url = config.url
            ?: return@withContext Result.failure(IllegalArgumentException(
                "Only remote (http/sse) MCP servers can be authenticated; stdio servers " +
                    "get credentials from their env config.",
            ))
        runCatching {
            val challenge = authChallenges[name]
            val ctx = McpOAuth.discover(httpClient, challenge, url)
                ?: throw McpOAuthException(
                    "The server did not advertise an OAuth provider. If it uses a static " +
                        "token instead, add it as a header (e.g. \"Authorization: Bearer …\") " +
                        "in the server's edit dialog.",
                )
            val registered = McpOAuth.registerClient(httpClient, ctx)
            val state = McpOAuth.createState()
            val verifier = McpOAuth.createVerifier()
            pendingAuth = PendingAuth(name, state, verifier, registered)
            McpOAuth.authorizationUrl(registered, state, McpOAuth.codeChallenge(verifier))
        }
    }

    /**
     * Consumes the browser redirect (androidharness://mcp/oauth?code=…&state=…):
     * verifies state, exchanges the code with PKCE, stores the tokens, and
     * reconnects so the status flips to connected. Returns the server name.
     */
    suspend fun completeAuthentication(stateParam: String?, code: String?): Result<String> =
        withContext(Dispatchers.IO) {
            val pending = pendingAuth
                ?: return@withContext Result.failure(IllegalStateException(
                    "No MCP authentication is in progress.",
                ))
            if (stateParam != pending.state) {
                return@withContext Result.failure(IllegalStateException(
                    "The authentication response did not match this app (state mismatch). " +
                        "Start over with Authenticate.",
                ))
            }
            if (code.isNullOrBlank()) {
                return@withContext Result.failure(IllegalStateException(
                    "The provider returned no authorization code (access was likely denied).",
                ))
            }
            runCatching {
                val tokens = McpOAuth.exchangeCode(httpClient, pending.context, code, pending.verifier)
                saveOAuthState(
                    pending.serverName,
                    McpOAuthState(pending.context, tokens.accessToken, tokens.refreshToken, tokens.expiresAtMs),
                )
                pendingAuth = null
                // Reconnect eagerly so the UI reflects success without a run.
                _servers.value.firstOrNull { it.name == pending.serverName }?.let { config ->
                    disconnect(config.name)
                    connectionFor(config, context.filesDir)
                }
                pending.serverName
            }.onFailure { pendingAuth = null }
        }

    /**
     * Bearer token supplier for remote transports: the stored access token
     * while valid, otherwise one refresh attempt (guarded per server).
     */
    private suspend fun authHeaderFor(name: String): String? {
        val state = loadOAuthState(name) ?: return null
        if (state.accessTokenValid()) return "Bearer ${state.accessToken}"
        val refreshToken = state.refreshToken ?: return null
        val mutex = synchronized(oauthMutexes) { oauthMutexes.getOrPut(name) { Mutex() } }
        return mutex.withLock {
            val current = loadOAuthState(name) ?: return@withLock null
            if (current.accessTokenValid()) return@withLock "Bearer ${current.accessToken}"
            val refreshed = runCatching {
                McpOAuth.refreshTokens(httpClient, current.context, current.refreshToken ?: return@withLock null)
            }.getOrNull() ?: return@withLock null
            val updated = current.copy(
                accessToken = refreshed.accessToken,
                refreshToken = refreshed.refreshToken ?: current.refreshToken,
                expiresAtMs = refreshed.expiresAtMs,
            )
            saveOAuthState(name, updated)
            "Bearer ${updated.accessToken}"
        }
    }

    private fun loadOAuthState(name: String): McpOAuthState? = runCatching {
        keys.mcpOAuthState(name)?.let { json.decodeFromString<McpOAuthState>(it) }
    }.getOrNull()

    private fun saveOAuthState(name: String, state: McpOAuthState) {
        runCatching { keys.putMcpOAuthState(name, json.encodeToString(McpOAuthState.serializer(), state)) }
    }

    private fun logFile(name: String): File =
        File(context.cacheDir, "mcp/${McpNames.sanitizeComponent(name)}.log")
            .apply { parentFile?.mkdirs() }

    private fun String.shellQuoted(): String = "'" + replace("'", "'\\''") + "'"
}
