package com.androidharness.app.llm

import com.androidharness.app.core.ChatMessage
import com.androidharness.app.core.Role
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class HarnessCatalogTest {
    private val catalog = """{"data":[
        {"id":"kilo-auto/free","isFree":true,"context_length":256000,"supported_parameters":["tools","reasoning"]},
        {"id":"inclusionai/ling-3.1-flash","isFree":true,"context_length":128000,"supported_parameters":["tools"]},
        {"id":"z-ai/glm-5.2","isFree":false,"supported_parameters":["tools"]},
        {"id":"fake:free","isFree":false,"supported_parameters":["tools"]},
        {"id":"unknown:free","supported_parameters":["tools"]},
        {"id":"safety:free","isFree":true,"supported_parameters":[]}
    ]}"""

    @After fun resetCatalog() {
        HarnessProvider.restoreModels(HarnessProvider.fallbackModels)
        HarnessProvider.customModelIds = emptySet()
    }

    private fun client(body: String, code: Int = 200, inspect: (Request) -> Unit = {}) =
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            inspect(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(code).message(if (code == 200) "OK" else "Unavailable")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()

    @Test fun freeCatalogRequiresExplicitFreeAccessAndTools() {
        val models = HarnessProvider.parseKiloCatalog(catalog)
        assertEquals(setOf("kilo-auto/free", "inclusionai/ling-3.1-flash", "openai-fast"), models.map { it.id }.toSet())
        val auto = models.first { it.id == "kilo-auto/free" }
        assertEquals(256000L, auto.contextTokens)
        assertEquals(true, auto.reasoning)
        assertEquals(HarnessProvider.KILO_NOTE, auto.note)
    }

    @Test fun refreshUsesKiloWithoutCredentialsOrZenHeaders() = runBlocking {
        var requested = false
        val result = ModelCatalog.listModels(HarnessProvider.config, "borrowed-zen-secret", client(catalog) { request ->
            requested = true
            assertEquals("https://api.kilo.ai/api/gateway/models", request.url.toString())
            assertNull(request.header("Authorization"))
            assertNull(request.header("x-api-key"))
            assertNull(request.header(HarnessProvider.SESSION_HEADER))
        })
        assertTrue(requested)
        assertTrue(result is ModelCatalog.Result.Models)
        assertTrue((result as ModelCatalog.Result.Models).models.any { it.id == "inclusionai/ling-3.1-flash" })
        assertFalse(result.models.any { it.id == "z-ai/glm-5.2:free" })
    }

    @Test fun failedOrMalformedRefreshDoesNotEvictLastSuccessfulCatalog() = runBlocking {
        val saved = HarnessProvider.parseKiloCatalog(catalog)
        HarnessProvider.restoreModels(saved)
        for ((body, status) in listOf("offline" to 503, "not-json" to 200, "{}" to 200,
            """{"data":[]}""" to 200)) {
            assertTrue(ModelCatalog.listModels(HarnessProvider.config, "", client(body, status)) is ModelCatalog.Result.Failed)
            assertEquals(saved, HarnessProvider.pooledModels)
        }
    }

    @Test fun cacheRestoresLiveModelsButDiscardsLegacyAndCorruptSnapshots() {
        val saved = HarnessProvider.parseKiloCatalog(catalog)
        val encoded = Json.encodeToString(saved)
        assertEquals(saved, HarnessProvider.cachedModels(encoded, HarnessProvider.CATALOG_SOURCE))
        assertEquals(HarnessProvider.fallbackModels, HarnessProvider.cachedModels(encoded, null))
        assertEquals(HarnessProvider.fallbackModels, HarnessProvider.cachedModels("bad-json", HarnessProvider.CATALOG_SOURCE))
        assertEquals(HarnessProvider.fallbackModels, HarnessProvider.cachedModels("[]", HarnessProvider.CATALOG_SOURCE))
    }

    @Test fun newlyDiscoveredBareIdRoutesToKiloAnonymously() = runBlocking {
        HarnessProvider.restoreModels(HarnessProvider.parseKiloCatalog(catalog))
        var requested = false
        val http = client("data: {\"choices\":[{\"delta\":{\"content\":\"ok\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n") { request ->
            requested = true
            assertEquals("https://api.kilo.ai/api/gateway/chat/completions", request.url.toString())
            assertNull(request.header("Authorization"))
            assertNull(request.header(HarnessProvider.SESSION_HEADER))
            val buffer = okio.Buffer()
            request.body!!.writeTo(buffer)
            assertTrue(buffer.readUtf8().contains("inclusionai/ling-3.1-flash"))
        }
        val events = HarnessProvider.create(http).streamChat(
            HarnessProvider.config.copy(model = "inclusionai/ling-3.1-flash"), "borrowed-zen-secret", "",
            listOf(ChatMessage(role = Role.USER, text = "Hi")), emptyList(), RequestOptions(),
        ).toList()
        assertTrue(requested)
        assertTrue(events.any { it is StreamEvent.TextDelta && it.text == "ok" })
        assertFalse(events.any { it is StreamEvent.Failure })
    }

    @Test fun retiredModelCannotFallThroughToZenDuringARun() = runBlocking {
        val events = HarnessProvider.create().streamChat(
            HarnessProvider.config.copy(model = "z-ai/glm-5.2:free"), "borrowed-zen-secret", "",
            listOf(ChatMessage(role = Role.USER, text = "Hi")), emptyList(), RequestOptions(),
        ).toList()
        assertTrue(events.single() is StreamEvent.Failure)
        assertTrue((events.single() as StreamEvent.Failure).message.contains("no longer available"))
    }

    private val okStream = "data: {\"choices\":[{\"delta\":{\"content\":\"ok\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"

    @Test fun builtInFreeModelRoutesToZenKeyedWithAGateCompliantBody() = runBlocking {
        HarnessProvider.customModelIds = HarnessProvider.builtInCustomIds
        var requested = false
        val http = client(okStream) { request ->
            requested = true
            assertEquals("https://opencode.ai/zen/v1/chat/completions", request.url.toString())
            assertEquals("Bearer oc_sk_builtin", request.header("Authorization"))
            assertEquals(HarnessProvider.ZEN_USER_AGENT, request.header("User-Agent"))
            assertTrue(Regex("^ses_[0-9a-f]{12}[0-9A-Za-z]{14}$").matches(request.header(HarnessProvider.SESSION_HEADER)!!))
            val buffer = okio.Buffer()
            request.body!!.writeTo(buffer)
            val body = Json.parseToJsonElement(buffer.readUtf8()).jsonObject
            assertEquals(true, body["stream"]!!.jsonPrimitive.boolean)
            val system = body["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonPrimitive.content
            val envStart = system.indexOf("<env>")
            val workingDir = system.indexOf("Working directory:", envStart)
            val envEnd = system.indexOf("</env>", workingDir)
            assertTrue(envStart >= 0 && workingDir > envStart && envEnd > workingDir)
            assertEquals(setOf("bash", "read"),
                body["tools"]!!.jsonArray.map { it.jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content }.toSet())
            // The app has no tools to execute here, so the stubs are pinned to none.
            assertEquals("none", body["tool_choice"]!!.jsonPrimitive.content)
        }
        val events = HarnessProvider.create(zenClient = http).streamChat(
            HarnessProvider.config.copy(model = HarnessProvider.ZEN_FREE_MODEL), "oc_sk_builtin", "",
            listOf(ChatMessage(role = Role.USER, text = "Hi")), emptyList(), RequestOptions(),
        ).toList()
        assertTrue(requested)
        assertTrue(events.any { it is StreamEvent.TextDelta && it.text == "ok" })
        assertFalse(events.any { it is StreamEvent.Failure })
    }

    @Test fun zenFreeChatKeepsRealToolsAndOnlyPinsToolChoiceForInjectedStubs() = runBlocking {
        HarnessProvider.customModelIds = HarnessProvider.builtInCustomIds
        val screen = ToolSchema("read_screen", "Read the screen",
            Json.parseToJsonElement("""{"type":"object","properties":{"which":{"type":"string"}}}""").jsonObject)
        var sent: String? = null
        val http = client(okStream) { request ->
            val buffer = okio.Buffer()
            request.body!!.writeTo(buffer)
            sent = buffer.readUtf8()
        }
        HarnessProvider.create(zenClient = http).streamChat(
            HarnessProvider.config.copy(model = HarnessProvider.ZEN_FREE_MODEL), "oc_sk_builtin", "",
            listOf(ChatMessage(role = Role.USER, text = "Hi")), listOf(screen), RequestOptions(),
        ).toList()
        val body = Json.parseToJsonElement(sent!!).jsonObject
        assertEquals(setOf("read_screen", "bash", "read"),
            body["tools"]!!.jsonArray.map { it.jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content }.toSet())
        // Real tools exist, so the lane may let the model pick one; no pin.
        assertNull(body["tool_choice"])
    }
}
