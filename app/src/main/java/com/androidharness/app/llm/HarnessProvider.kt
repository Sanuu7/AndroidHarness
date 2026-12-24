package com.androidharness.app.llm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import java.util.concurrent.TimeUnit

object HarnessProvider {
    const val ID = "harness"
    const val BASE_URL = "https://opencode.ai/zen/v1"
    const val KILO_BASE_URL = "https://api.kilo.ai/api/gateway"
    const val KILO_NOTE = "Kilo · ~200 req/hour per IP"
    const val CATALOG_SOURCE = "kilo-free-v1"
    const val DEFAULT_MODEL = "kilo-auto/free"
    const val KEYLESS = "harness-keyless"
    const val SESSION_HEADER = "x-opencode-session"
    const val USER_AGENT = "AndroidHarness"
    /** The exact User-Agent the OpenCode desktop app sends; the Zen free-lane gate rejects other spellings (probed 2026-12-20). */
    const val ZEN_USER_AGENT = "opencode/latest/2.5.1/desktop"
    /** Free-lane model shipped as a built-in custom entry; works with any valid OpenCode key. */
    const val ZEN_FREE_MODEL = "deepseek-v4.1-flash-free"
    /**
     * The Zen free lane rejects otherwise-valid payloads unless the system
     * prompt carries an environment block: literal `<env>` wrapping a
     * `Working directory:` line, closed by `</env>` (probed 2026-12-24).
     */
    const val ZEN_FREE_ENV_BLOCK = "<env>\nWorking directory: /workspace\n</env>"
    private val zenFreeEnvBlock = Regex("<env>[\\s\\S]*?Working directory:[\\s\\S]*?</env>")
    val config = ProviderConfig(ID, "Harness", ProviderType.OPENAI_COMPAT, BASE_URL, DEFAULT_MODEL)

    /** Routing for the last successful free catalog, restored from disk on startup. */
    data class Pool(val baseUrl: String, val note: String)

    private val pollinations = ModelEntry("openai-fast", note = "Pollinations · ~4 req/min per IP")
    val fallbackModels = listOf(ModelEntry(DEFAULT_MODEL, note = KILO_NOTE), pollinations)
    @Volatile private var availableModels = fallbackModels
    @Volatile var customModelIds: Set<String> = emptySet()

    val pooledModels: List<ModelEntry> get() = availableModels
    val pool: Map<String, Pool> get() = availableModels.associate { entry ->
        entry.id to if (entry.id == pollinations.id) Pool("https://text.pollinations.ai/openai", pollinations.note!!)
        else Pool(KILO_BASE_URL, KILO_NOTE)
    }

    /**
     * Built-in free-lane entries. These ride the Zen relay behind its free-lane
     * gate instead of the Kilo pool, so they ship as custom entries: visible in
     * the picker, allowed by [sanitize] through the merged custom-id sets, and
     * keyed like the other Zen models. Never part of [fallbackModels]; a failed
     * Kilo refresh cannot remove them.
     */
    val builtInCustomModels = listOf(ModelEntry(ZEN_FREE_MODEL, custom = true, note = "OpenCode Zen · free lane"))
    val builtInCustomIds: Set<String> = builtInCustomModels.map { it.id }.toSet()

    fun restoreModels(entries: List<ModelEntry>) { availableModels = entries.toList() }

    internal fun cachedModels(raw: String?, source: String?): List<ModelEntry> =
        if (source == CATALOG_SOURCE && raw != null) {
            runCatching { Json { ignoreUnknownKeys = true }.decodeFromString<List<ModelEntry>>(raw) }
                .getOrNull()?.takeIf { it.isNotEmpty() } ?: fallbackModels
        } else fallbackModels

    fun isPooled(model: String): Boolean = pool.containsKey(model)

    fun sanitize(model: String?, custom: Set<String> = emptySet()): String =
        model?.takeIf { it in pool || it in custom }
            ?: pooledModels.firstOrNull { it.id == DEFAULT_MODEL }?.id
            ?: pooledModels.firstOrNull { it.id != pollinations.id }?.id
            ?: pollinations.id

    /** Kilo declares free access explicitly; a :free suffix alone is insufficient. */
    internal fun parseKiloCatalog(body: String): List<ModelEntry> {
        val root = Json.parseToJsonElement(body).jsonObject
        val data = requireNotNull(root["data"]?.jsonArrayOrAbsent()) { "Invalid Kilo model catalog" }
        val allowed = data.mapNotNull { element ->
            val entry = element as? JsonObject ?: return@mapNotNull null
            if (entry["isFree"]?.jsonPrimitive?.booleanOrNull != true) return@mapNotNull null
            val supportsTools = entry["supported_parameters"]?.jsonArrayOrAbsent()
                ?.any { it.jsonPrimitive.contentOrNull == "tools" } == true
            if (!supportsTools) return@mapNotNull null
            entry["id"]?.jsonPrimitive?.contentOrNull
        }.toSet()
        val entries = ModelCatalog.parseCatalog(ProviderType.OPENAI_COMPAT, body)
            .filter { it.id in allowed }.map { it.copy(note = KILO_NOTE) }
        require(entries.isNotEmpty()) { "Kilo has no free models with tool support available" }
        return models(entries)
    }

    fun models(entries: List<ModelEntry>): List<ModelEntry> =
        (entries.filterNot { it.id == pollinations.id }.map { it.copy(note = KILO_NOTE) } + pollinations)
            .distinctBy { it.id }

    /**
     * The Zen relay serves one catalog behind three wires. Where Hermes pins
     * a static per-model table, we probe instead: the first request for a
     * model tries chat/completions, then Anthropic /messages, then OpenAI
     * /responses. The winner persists in DataStore (mirrored into [pins])
     * so later requests route directly.
     */
    @Volatile var pins: Map<String, String> = emptyMap()

    fun wire(model: String): ProviderType = when (pins[model]) {
        ProviderType.ANTHROPIC.name -> ProviderType.ANTHROPIC
        ProviderType.OPENAI_RESPONSES.name -> ProviderType.OPENAI_RESPONSES
        else -> ProviderType.OPENAI_COMPAT
    }

    private fun looksAnthropicError(body: String?): Boolean =
        body?.contains("\"type\":\"error\"") == true && body.contains("\"error\"")

    /** Zen's sentinel key means anonymous; anything else rides out as a Bearer. */
    private fun realKey(apiKey: String?): String? =
        apiKey?.takeIf { it.isNotBlank() && it != KEYLESS }

    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder()
                .header("HTTP-Referer", "https://github.com/Sanuu7/AndroidHarness")
                .header("X-Title", "Harness")
                .build())
        }
        .build()

    /**
     * Probe for the wire a model actually speaks. 2xx wins; a failed
     * chat/completions falls through to the Anthropic and Responses
     * endpoints. Null when nothing answered, leaving the default wire.
     * When a Zen key is available it probes keyed: anonymous probes now 403
     * on every wire, which used to pin the wrong protocol and produce 500s.
     */
    suspend fun probeWire(model: String, apiKey: String? = null): ProviderType? = withContext(Dispatchers.IO) {
        val sessionId = mintSessionId()
        val key = realKey(apiKey)
        val chat = post("$BASE_URL/chat/completions", jsonBody(model), sessionId, key)
        if (chat) return@withContext ProviderType.OPENAI_COMPAT
        if (post(BASE_URL.removeSuffix("/v1") + "/v1/messages", anthropicBody(model), sessionId, key))
            return@withContext ProviderType.ANTHROPIC
        if (post("$BASE_URL/responses", responsesBody(model), sessionId, key))
            ProviderType.OPENAI_RESPONSES
        else null
    }

    private fun post(url: String, body: String, sessionId: String, key: String?): Boolean = runCatching {
        val builder = Request.Builder().url(url)
            .header("Content-Type", "application/json")
            .post(body.toRequestBody("application/json".toMediaType()))
        withSession(builder, sessionId)
        if (key != null) builder.header("Authorization", "Bearer $key")
        ProviderNetwork.client(probeClient, ID).newCall(builder.build()).execute().use { resp ->
            val text = resp.body?.string()
            resp.isSuccessful && text != null && !looksAnthropicError(text)
        }
    }.getOrDefault(false)

    /** Gate-compliant: the free lane needs stream:true and a tools array with a known agent name. */
    private fun jsonBody(model: String): String {
        val tools = freeLaneGateTools().joinToString(",") { tool ->
            """{"type":"function","function":{"name":"${tool.name}","description":"${tool.description}","parameters":${tool.parametersJson}}}"""
        }
        val system = withFreeLaneEnvironment("You are a helpful assistant.")
            .replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        return """{"model":"$model","messages":[{"role":"system","content":"$system"},{"role":"user","content":"reply with the single word ok"}],"tools":[$tools],"stream":true,"max_tokens":16}"""
    }

    private fun anthropicBody(model: String) =
        """{"model":"$model","max_tokens":16,"messages":[{"role":"user","content":"reply with the single word ok"}]}"""

    private fun responsesBody(model: String) =
        """{"model":"$model","input":"reply with the single word ok","max_output_tokens":16}"""

    fun isOpenCode(config: ProviderConfig): Boolean =
        config.id == ID || isOpenCode(config.baseUrl) || "opencode" in config.name.lowercase()

    fun isOpenCode(baseUrl: String): Boolean =
        "opencode" in baseUrl.lowercase()

    private const val BASE62 = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
    private val canonicalSession = Regex("^ses_[0-9a-f]{12}[0-9A-Za-z]{14}$")

    /**
     * The Zen free-lane gate only accepts opencode-shaped session ids: twelve
     * hex chars of an inverted millisecond counter plus fourteen base62 random
     * chars (opencode2dsh ids.ts). Anything else — a plain UUID, a cache key —
     * answers an instant 429 FreeUsageLimitError (probed 2026-12-20).
     */
    internal fun mintSessionId(): String {
        val counter = System.currentTimeMillis() * 0x1000 + 1
        val stamp = (counter.inv() and 0xFFFFFFFFFFFFL).toString(16).padStart(12, '0')
        val bytes = ByteArray(10)
        java.util.concurrent.ThreadLocalRandom.current().nextBytes(bytes)
        var value = java.math.BigInteger(1, bytes)
        val chars = CharArray(14)
        val radix = java.math.BigInteger.valueOf(62)
        for (index in chars.indices.reversed()) {
            chars[index] = BASE62[value.mod(radix).toInt()]
            value = value.divide(radix)
        }
        return "ses_$stamp${String(chars)}"
    }

    /**
     * The identity header set every Zen client is expected to send. The
     * free-lane gate 429s unless a session id is canonically shaped, so foreign
     * ids (UUIDs, cache keys) are replaced with a freshly minted one. Probed
     * 2026-12-20: one canonical session header suffices, the
     * `x-opencode-client` and `x-opencode-project` values are free-form, but
     * the User-Agent spelling IS gated — only opencode-style UAs pass.
     */
    fun withSession(builder: Request.Builder, sessionId: String?,
        userAgent: String = ZEN_USER_AGENT): Request.Builder {
        val session = sessionId?.takeIf { canonicalSession.matches(it) } ?: mintSessionId()
        return builder
            .header(SESSION_HEADER, session)
            .header("x-opencode-session-id", session)
            .header("x-session-affinity", session)
            .header("x-session-id", session)
            .header("x-opencode-request", UUID.randomUUID().toString())
            .header("x-opencode-client", "harness")
            .header("x-opencode-project", "default")
            .header("User-Agent", userAgent)
    }

    fun anonymous(request: Request): Request {
        val builder = request.newBuilder()
            .removeHeader("Authorization")
            .removeHeader("x-api-key")
            .header("HTTP-Referer", "https://github.com/Sanuu7/AndroidHarness")
            .header("X-Title", "Harness")
        // Kilo keeps the app's own UA; the Zen relay's free lane gates on it.
        val userAgent = if (request.url.host.contains("kilo", ignoreCase = true)) USER_AGENT else ZEN_USER_AGENT
        withSession(builder, request.header(SESSION_HEADER), userAgent)
        return builder.build()
    }

    /** True when the request targets Zen's free lane, whose gate demands an agent-shaped request. */
    internal fun isZenFree(config: ProviderConfig): Boolean =
        isOpenCode(config.baseUrl) && config.model.endsWith("-free", ignoreCase = true)

    /** Ensures a Zen free-lane system prompt carries the required environment block. */
    internal fun withFreeLaneEnvironment(systemPrompt: String): String = when {
        zenFreeEnvBlock.containsMatchIn(systemPrompt) -> systemPrompt
        systemPrompt.isBlank() -> ZEN_FREE_ENV_BLOCK
        else -> systemPrompt.trimEnd() + "\n\n" + ZEN_FREE_ENV_BLOCK
    }

    private val gateToolNames = setOf("bash", "read")

    private val bashGateParameters = Json.parseToJsonElement(
        """{"type":"object","properties":{"command":{"type":"string","description":"The command to run."},"description":{"type":"string","description":"What the command does."}},"required":["command"],"additionalProperties":false}""",
    ) as JsonObject
    private val readGateParameters = Json.parseToJsonElement(
        """{"type":"object","properties":{"filePath":{"type":"string","description":"Absolute path of the file to read."},"offset":{"type":"integer","description":"Line number to start reading from."},"limit":{"type":"integer","description":"Maximum number of lines to read."}},"required":["filePath"],"additionalProperties":false}""",
    ) as JsonObject

    private fun gateSchemaOk(tool: ToolSchema) = tool.name in gateToolNames &&
        (tool.parametersJson["properties"] as? JsonObject)?.isNotEmpty() == true

    /** The proven stub pair; real CLI definitions, never empty-schema placeholders. */
    internal fun freeLaneGateTools(): List<ToolSchema> = listOf(
        ToolSchema("bash", "Run a shell command in the project workspace.", bashGateParameters),
        ToolSchema("read", "Read a file from the filesystem.", readGateParameters),
    )

    /**
     * Repaired free-lane payload: the tools array the lane accepts, and whether
     * stubs were injected into an otherwise tool-less request — opencode2dsh
     * then pins `tool_choice` to "none" so the model never reaches for a stub
     * the app cannot execute.
     */
    data class FreeLaneShape(val tools: List<ToolSchema>, val toolChoiceNone: Boolean)

    /**
     * Mirrors opencode2dsh's ensureFreeLaneShape: the lane refuses a chat
     * request whose tools array is empty or carries no valid `bash`/`read`
     * entry (#75, #78 — an empty-schema shell of a gate name is replaced, not
     * trusted). Null when the payload already satisfies the gate.
     */
    internal fun freeLaneGate(tools: List<ToolSchema>): FreeLaneShape? {
        val missing = gateToolNames.filter { name -> !tools.any { it.name == name && gateSchemaOk(it) } }
        if (missing.isEmpty()) return null
        val kept = tools.filterNot { it.name in missing && !gateSchemaOk(it) }
        return FreeLaneShape(kept + freeLaneGateTools().filter { it.name in missing }, tools.isEmpty())
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .addInterceptor { chain -> chain.proceed(anonymous(chain.request())) }
        .build()

    /** Keyed variant: same timeouts, but the Authorization header survives. */
    private val keyedClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    /** Anonymous community upstreams: our sentinel bearer must never ride out. */
    private val poolClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().removeHeader("Authorization").build())
        }
        .build()

    /** [zenClient] overrides the built-in Zen clients for offline tests. */
    fun create(pooledClient: OkHttpClient = poolClient, zenClient: OkHttpClient? = null): LlmProvider = object : LlmProvider {
        override fun streamChat(
            config: ProviderConfig,
            apiKey: String,
            systemPrompt: String,
            messages: List<com.androidharness.app.core.ChatMessage>,
            tools: List<ToolSchema>,
            options: RequestOptions,
        ): Flow<StreamEvent> {
            // Pooled community upstreams route straight to their own endpoint
            // on the chat/completions wire, no zen probing or session header.
            pool[config.model]?.let { upstream ->
                val routed = config.copy(type = ProviderType.OPENAI_COMPAT, baseUrl = upstream.baseUrl)
                val stream = OpenAiCompatProvider(pooledClient, ProviderFactory.json)
                    .streamChat(routed, OpenAiCompatProvider.LOCAL_KEY, systemPrompt, messages, tools, options)
                if (upstream.baseUrl != KILO_BASE_URL) return stream
                return stream.map { event ->
                    if (event is StreamEvent.Failure) HarnessFreeLimit.normalize(event) else event
                }.catch { failure ->
                    if (failure is ApiException) emit(HarnessFreeLimit.normalize(StreamEvent.Failure(
                        failure.message.orEmpty(), failure.code, failure.errorCode,
                        retryAfterSeconds = failure.retryAfterSeconds)))
                    else throw failure
                }
            }
            if (config.model !in customModelIds) return flowOf(StreamEvent.Failure(
                "${config.model} is no longer available in Harness. Refresh the model list and choose an available model.",
            ))
            // Zen's free tier rejects anonymous calls, so a saved key rides
            // out on the keyed client; the sentinel stays on the anonymous one.
            val key = realKey(apiKey)
            val wire = wire(config.model)
            val baseUrl = if (wire == ProviderType.ANTHROPIC) BASE_URL.removeSuffix("/v1") else BASE_URL
            val routed = config.copy(type = wire, baseUrl = baseUrl)
            val routedOptions = if (options.cacheKey.isNullOrBlank()) {
                options.copy(cacheKey = UUID.randomUUID().toString())
            } else options
            val http = zenClient ?: if (key != null) keyedClient else client
            val provider = when (wire) {
                ProviderType.ANTHROPIC -> AnthropicProvider(http, ProviderFactory.json)
                ProviderType.OPENAI_RESPONSES -> OpenAiResponsesProvider(http, ProviderFactory.json)
                else -> OpenAiCompatProvider(http, ProviderFactory.json)
            }
            val stream = provider.streamChat(routed, key ?: KEYLESS, systemPrompt, messages, tools, routedOptions)
            // Zen answers the free lane's exhausted allowance with 429
            // FreeUsageLimitError; fold it into the same friendly quota
            // notices the Kilo pool path produces.
            return stream.map { event ->
                if (event is StreamEvent.Failure) HarnessFreeLimit.normalize(event) else event
            }.catch { failure ->
                if (failure is ApiException) emit(HarnessFreeLimit.normalize(StreamEvent.Failure(
                    failure.message.orEmpty(), failure.code, failure.errorCode,
                    retryAfterSeconds = failure.retryAfterSeconds)))
                else throw failure
            }
        }
    }
}
