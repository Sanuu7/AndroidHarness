package com.androidharness.app.llm

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.After

class HarnessProviderTest {
    @After fun resetCatalog() { HarnessProvider.restoreModels(HarnessProvider.fallbackModels) }

    /** The lane's session-id shape: 12 hex chars + 14 base62 chars (opencode2dsh ids.ts). */
    private val canonicalSession = Regex("^ses_[0-9a-f]{12}[0-9A-Za-z]{14}$")

    @Test fun stalePicksResetToDefault() {
        assertEquals(HarnessProvider.DEFAULT_MODEL, HarnessProvider.sanitize("ling-3.0-flash-fin-free"))
        assertEquals(HarnessProvider.DEFAULT_MODEL, HarnessProvider.sanitize("big-pickle"))
        assertEquals(HarnessProvider.DEFAULT_MODEL, HarnessProvider.sanitize("made-up-model"))
        assertEquals(HarnessProvider.DEFAULT_MODEL, HarnessProvider.sanitize(null))
    }

    @Test fun pooledPickSurvives() {
        assertEquals("kilo-auto/free", HarnessProvider.sanitize("kilo-auto/free"))
        assertEquals("openai-fast", HarnessProvider.sanitize("openai-fast"))
    }

    @Test fun customModelsSurviveSanitize() {
        assertEquals("my-custom-model", HarnessProvider.sanitize("my-custom-model", setOf("my-custom-model")))
        assertEquals(HarnessProvider.DEFAULT_MODEL, HarnessProvider.sanitize("my-custom-model", setOf("other")))
    }

    @Test fun pooledModelsAreAcceptedAndLabeled() {
        HarnessProvider.restoreModels(HarnessProvider.models(listOf(ModelEntry("inclusionai/ling-3.1-flash"))))
        assertTrue(HarnessProvider.isPooled("inclusionai/ling-3.1-flash"))
        assertFalse(HarnessProvider.isPooled("z-ai/glm-5.2:free"))
        assertFalse(HarnessProvider.isPooled("deepseek/deepseek-v4-flash-0731:free"))
        assertTrue(HarnessProvider.isPooled("openai-fast"))
        assertFalse(HarnessProvider.isPooled("ling-3.0-flash-fin-free"))
        assertFalse(HarnessProvider.isPooled("Qwen3.5-397B-A17B"))

        assertEquals("inclusionai/ling-3.1-flash", HarnessProvider.sanitize("inclusionai/ling-3.1-flash"))

        val models = HarnessProvider.models(emptyList())
        val openaiFast = models.first { it.id == "openai-fast" }
        assertTrue(openaiFast.note.orEmpty().contains("Pollinations"))
        assertTrue(models.none { it.id == "nvidia/nemotron-3.5-content-safety:free" })
    }

    @Test fun wirePinMapping() {
        HarnessProvider.pins = mapOf(
            "a" to ProviderType.ANTHROPIC.name,
            "b" to ProviderType.OPENAI_RESPONSES.name,
        )
        assertEquals(ProviderType.ANTHROPIC, HarnessProvider.wire("a"))
        assertEquals(ProviderType.OPENAI_RESPONSES, HarnessProvider.wire("b"))
        assertEquals(ProviderType.OPENAI_COMPAT, HarnessProvider.wire("c"))
        HarnessProvider.pins = emptyMap()
    }

    @Test fun refreshReplacesRetiredModelsAndKeepsMetadata() {
        HarnessProvider.restoreModels(HarnessProvider.models(listOf(ModelEntry("retired:free"))))
        val fresh = ModelEntry("new-free", reasoning = true, contextTokens = 128000)
        HarnessProvider.restoreModels(HarnessProvider.models(listOf(fresh)))
        assertFalse(HarnessProvider.isPooled("retired:free"))
        assertEquals("new-free", HarnessProvider.sanitize("retired:free"))
        assertEquals(fresh.copy(note = HarnessProvider.KILO_NOTE), HarnessProvider.pooledModels.first())
        assertEquals(HarnessProvider.KILO_BASE_URL, HarnessProvider.pool["new-free"]?.baseUrl)
    }

    @Test fun removesCredentialsWithoutImpersonatingAnotherClient() {
        val request = HarnessProvider.anonymous(Request.Builder().url(HarnessProvider.BASE_URL)
            .header("Authorization", "Bearer secret").header("x-api-key", "secret").build())
        assertNull(request.header("Authorization"))
        assertNull(request.header("x-api-key"))
        // Zen's free lane gates on the User-Agent spelling; Kilo keeps the app's own.
        assertEquals(HarnessProvider.ZEN_USER_AGENT, request.header("User-Agent"))
        assertFalse(request.header(HarnessProvider.SESSION_HEADER).isNullOrBlank())

        val kilo = HarnessProvider.anonymous(Request.Builder().url(HarnessProvider.KILO_BASE_URL + "/chat/completions")
            .header("Authorization", "Bearer secret").build())
        assertNull(kilo.header("Authorization"))
        assertEquals("AndroidHarness", kilo.header("User-Agent"))
    }

    @Test fun preservesStableCanonicalSessionsAndReplacesForeignOnes() {
        val canonical = "ses_0a1b2c3d4e5fAb3Cd4Ef5Gh6Ij"
        val kept = HarnessProvider.anonymous(Request.Builder().url(HarnessProvider.BASE_URL)
            .header(HarnessProvider.SESSION_HEADER, canonical).build())
        assertEquals(canonical, kept.header(HarnessProvider.SESSION_HEADER))
        // A foreign id (UUID, cache key) fails the lane's shape check and is
        // replaced with a fresh canonical mint.
        val minted = HarnessProvider.anonymous(Request.Builder().url(HarnessProvider.BASE_URL)
            .header(HarnessProvider.SESSION_HEADER, "conversation-123").build())
        assertNotEquals("conversation-123", minted.header(HarnessProvider.SESSION_HEADER))
        assertTrue(canonicalSession.matches(minted.header(HarnessProvider.SESSION_HEADER)!!))
    }

    @Test fun isOpenCodeMatchesEndpointsAndNames() {
        assertTrue(HarnessProvider.isOpenCode(ProviderConfig("custom-1", "Custom", ProviderType.OPENAI_COMPAT, "https://opencode.ai/zen/v1", "model")))
        assertTrue(HarnessProvider.isOpenCode(ProviderConfig("custom-2", "Custom", ProviderType.OPENAI_COMPAT, "https://opencode.ai/v1", "model")))
        assertTrue(HarnessProvider.isOpenCode(ProviderConfig("custom-3", "OpenCode Go", ProviderType.OPENAI_COMPAT, "https://proxy.example.com/v1", "model")))
        assertTrue(HarnessProvider.isOpenCode(HarnessProvider.config))

        assertFalse(HarnessProvider.isOpenCode(ProviderConfig("p1", "OpenAI", ProviderType.OPENAI_COMPAT, "https://api.openai.com/v1", "gpt-4o")))
        assertFalse(HarnessProvider.isOpenCode(ProviderConfig("p2", "Anthropic", ProviderType.ANTHROPIC, "https://api.anthropic.com", "claude-3-5-sonnet")))
        assertFalse(HarnessProvider.isOpenCode(ProviderConfig("p3", "OpenRouter", ProviderType.OPENAI_COMPAT, "https://openrouter.ai/api/v1", "auto")))
    }

    @Test fun withSessionMintsCanonicalSessionsAndSendsDesktopUserAgent() {
        val canonical = "ses_0a1b2c3d4e5fAb3Cd4Ef5Gh6Ij"
        val kept = HarnessProvider.withSession(
            Request.Builder().url("https://opencode.ai/zen/v1/chat/completions"), canonical,
        ).build()
        assertEquals(canonical, kept.header(HarnessProvider.SESSION_HEADER))
        assertEquals(HarnessProvider.ZEN_USER_AGENT, kept.header("User-Agent"))

        // A foreign session id (cache key, UUID) fails the lane's shape check
        // and is replaced with a freshly minted canonical one.
        val minted = HarnessProvider.withSession(
            Request.Builder().url("https://opencode.ai/zen/v1/chat/completions"), "sess-xyz",
        ).build()
        assertNotEquals("sess-xyz", minted.header(HarnessProvider.SESSION_HEADER))
        assertTrue(canonicalSession.matches(minted.header(HarnessProvider.SESSION_HEADER)!!))

        val fallbackReq = HarnessProvider.withSession(
            Request.Builder().url("https://opencode.ai/zen/v1/chat/completions"), null,
        ).build()
        assertFalse(fallbackReq.header(HarnessProvider.SESSION_HEADER).isNullOrBlank())
        assertEquals(HarnessProvider.ZEN_USER_AGENT, fallbackReq.header("User-Agent"))

        // Kilo keeps the app's own UA.
        val kilo = HarnessProvider.withSession(
            Request.Builder().url("https://api.kilo.ai/api/gateway/chat/completions"), null,
            userAgent = HarnessProvider.USER_AGENT,
        ).build()
        assertEquals("AndroidHarness", kilo.header("User-Agent"))
    }

    @Test fun mintedSessionIdsAreCanonicalAndUnique() {
        val ids = List(200) { HarnessProvider.mintSessionId() }
        ids.forEach { assertTrue(it, canonicalSession.matches(it)) }
        assertEquals(200, ids.toSet().size)
    }

    @Test fun withSessionSendsFullIdentityHeaderSet() {
        val req = HarnessProvider.withSession(
            Request.Builder().url("https://opencode.ai/zen/v1/chat/completions"), "sess-1",
        ).build()
        assertFalse(req.header("x-opencode-request").isNullOrBlank())
        assertEquals("harness", req.header("x-opencode-client"))
        assertFalse(req.header("x-opencode-project").isNullOrBlank())
    }

    @Test fun customOpenCodeGoProviderInjectsHeadersWithoutStrippingAuth() {
        val customConfig = ProviderConfig("custom-uuid", "OpenCode Go", ProviderType.OPENAI_COMPAT, "https://opencode.ai/zen/v1", "model")
        val dummyBody = "{}".toRequestBody("application/json".toMediaType())
        val req = OpenAiCompatProvider(okhttp3.OkHttpClient(), ProviderFactory.json).buildRequest(
            customConfig,
            "secret-token",
            dummyBody,
            RequestOptions(cacheKey = "my-chat-session"),
        )
        assertEquals("Bearer secret-token", req.header("Authorization"))
        // The saved cache key is not canonical; the lane's shape check replaces it.
        assertNotEquals("my-chat-session", req.header(HarnessProvider.SESSION_HEADER))
        assertTrue(canonicalSession.matches(req.header(HarnessProvider.SESSION_HEADER)!!))
        assertEquals(HarnessProvider.ZEN_USER_AGENT, req.header("User-Agent"))
    }

    @Test fun modelCatalogInjectsOpenCodeHeadersWhileKeepingAuth() {
        val customConfig = ProviderConfig("custom-uuid", "OpenCode Go", ProviderType.OPENAI_COMPAT, "https://opencode.ai/zen/v1", "model")
        val req = ModelCatalog.buildRequest(customConfig, "secret-token")
        assertEquals("Bearer secret-token", req.header("Authorization"))
        assertTrue(canonicalSession.matches(req.header(HarnessProvider.SESSION_HEADER)!!))
        assertEquals(HarnessProvider.ZEN_USER_AGENT, req.header("User-Agent"))

        val harnessReq = ModelCatalog.buildRequest(HarnessProvider.config, "ignored")
        assertNull(harnessReq.header("Authorization"))
        assertEquals(HarnessProvider.KILO_BASE_URL + "/models", harnessReq.url.toString())
        assertNull(harnessReq.header(HarnessProvider.SESSION_HEADER))
        assertEquals("AndroidHarness", harnessReq.header("User-Agent"))
    }

    @Test fun builtInFreeModelShipsAsACustomEntry() {
        val builtIn = HarnessProvider.builtInCustomModels.single()
        assertEquals(HarnessProvider.ZEN_FREE_MODEL, builtIn.id)
        assertEquals(true, builtIn.custom)
        assertTrue(HarnessProvider.builtInCustomIds.contains(HarnessProvider.ZEN_FREE_MODEL))
        // Never part of the Kilo pool: a catalog refresh or failure cannot drop it.
        assertFalse(HarnessProvider.isPooled(HarnessProvider.ZEN_FREE_MODEL))
        assertNull(HarnessProvider.pool[HarnessProvider.ZEN_FREE_MODEL])
        assertFalse(HarnessProvider.fallbackModels.any { it.id == HarnessProvider.ZEN_FREE_MODEL })
        // The repository merge puts the built-in ids into the custom set, so
        // sanitize — and create()'s availability gate — accept the pick.
        assertEquals(HarnessProvider.ZEN_FREE_MODEL,
            HarnessProvider.sanitize(HarnessProvider.ZEN_FREE_MODEL, HarnessProvider.builtInCustomIds))
        assertEquals(HarnessProvider.DEFAULT_MODEL,
            HarnessProvider.sanitize("made-up-model", HarnessProvider.builtInCustomIds))
    }

    @Test fun isZenFreeOnlyMatchesOpencodeFreeLaneModels() {
        val zen = ProviderConfig("harness", "Harness", ProviderType.OPENAI_COMPAT, "https://opencode.ai/zen/v1", "x-free")
        val kilo = ProviderConfig("harness", "Harness", ProviderType.OPENAI_COMPAT, HarnessProvider.KILO_BASE_URL, "x-free")
        assertTrue(HarnessProvider.isZenFree(zen))
        assertTrue(HarnessProvider.isZenFree(zen.copy(model = "DEEPSEEK-FREE")))
        assertTrue(HarnessProvider.isZenFree(HarnessProvider.config.copy(model = HarnessProvider.ZEN_FREE_MODEL)))
        assertFalse(HarnessProvider.isZenFree(kilo))
        assertFalse(HarnessProvider.isZenFree(zen.copy(model = "deepseek-v4.1-flash")))
    }

    @Test fun freeLaneEnvironmentBlockIsAppendedOnlyWhenMissing() {
        val plain = "You are a helpful assistant."
        val gated = HarnessProvider.withFreeLaneEnvironment(plain)
        assertTrue(gated.startsWith(plain))
        val start = gated.indexOf("<env>")
        val workingDir = gated.indexOf("Working directory:", start)
        val end = gated.indexOf("</env>", workingDir)
        assertTrue(start >= 0 && workingDir > start && end > workingDir)
        // Already-compliant prompts are preserved verbatim.
        assertEquals(gated, HarnessProvider.withFreeLaneEnvironment(gated))
        assertEquals(HarnessProvider.ZEN_FREE_ENV_BLOCK, HarnessProvider.withFreeLaneEnvironment(""))
    }

    @Test fun freeLaneGateRepairsToolLists() {
        val empty = HarnessProvider.freeLaneGate(emptyList())
        assertNotNull(empty)
        assertEquals(setOf("bash", "read"), empty!!.tools.map { it.name }.toSet())
        // Stubs injected into an otherwise tool-less request pin tool_choice to none.
        assertTrue(empty.toolChoiceNone)

        // An empty-schema shell of a gate name is replaced, not trusted (#78).
        val shell = ToolSchema("bash", "", buildJsonObject { })
        val repaired = HarnessProvider.freeLaneGate(listOf(shell))
        assertNotNull(repaired)
        assertFalse(repaired!!.toolChoiceNone) // the incoming tools array was not empty
        assertEquals(setOf("bash", "read"), repaired.tools.map { it.name }.toSet())
        assertTrue(repaired.tools.all {
            (it.parametersJson["properties"] as? JsonObject)?.isNotEmpty() == true
        })

        // A valid read satisfies only read; bash is still injected after it.
        val validRead = ToolSchema("read", "Read", buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject { put("path", buildJsonObject { put("type", "string") }) })
        })
        val partial = HarnessProvider.freeLaneGate(listOf(validRead))
        assertNotNull(partial)
        assertEquals(listOf("read", "bash"), partial!!.tools.map { it.name })
        assertSame(validRead, partial.tools.first())
        assertFalse(partial.toolChoiceNone)

        // Both gate names valid: the payload already satisfies the lane.
        assertNull(HarnessProvider.freeLaneGate(HarnessProvider.freeLaneGateTools()))

        // Foreign tools are kept alongside the injected stubs.
        val foreign = ToolSchema("read_screen", "Screen", buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject { put("which", buildJsonObject { put("type", "string") }) })
        })
        val merged = HarnessProvider.freeLaneGate(listOf(foreign))
        assertNotNull(merged)
        assertEquals(setOf("read_screen", "bash", "read"), merged!!.tools.map { it.name }.toSet())
        assertFalse(merged.toolChoiceNone)
    }

    @Test fun gateToolsCarryRealCliSchemas() {
        val tools = HarnessProvider.freeLaneGateTools()
        assertEquals(setOf("bash", "read"), tools.map { it.name }.toSet())
        assertTrue(tools.all { it.description.isNotBlank() })
        val bashProps = tools.first { it.name == "bash" }.parametersJson["properties"] as? JsonObject
        assertNotNull(bashProps)
        assertTrue(bashProps!!.containsKey("command"))
        val readProps = tools.first { it.name == "read" }.parametersJson["properties"] as? JsonObject
        assertNotNull(readProps)
        assertTrue(readProps!!.containsKey("filePath"))
    }
}
