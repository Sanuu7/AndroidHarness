package com.androidharness.app.tools.mcp

import com.androidharness.app.tools.ToolFailure
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedWriter
import java.io.File
import java.util.concurrent.TimeUnit

/** The MCP server demands OAuth (HTTP 401 + challenge) and no valid token was available. */
class McpAuthRequiredException(
    /** `resource_metadata` URL from the WWW-Authenticate challenge, when present. */
    val resourceMetadataUrl: String?,
    message: String,
) : Exception(message)

internal object McpProtocol {
    /** Version negotiated for NEW connections; stdio keeps the proven 2024-11-05. */
    const val REMOTE_VERSION = "2025-06-18"
    const val HEADER = "MCP-Protocol-Version"

    /** Extracts `resource_metadata="…"` from a WWW-Authenticate challenge value. */
    fun resourceMetadataFromChallenge(wwwAuthenticate: String?): String? =
        wwwAuthenticate?.let { Regex("resource_metadata=\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
}

/** Signals that a remote MCP transport could not reach the server or lost its connection. */
internal class McpTransportUnreachableException(message: String) : Exception(message)

/**
 * Carries JSON-RPC messages in both directions for one MCP server.
 * Implementations push every raw server message (responses and
 * server-initiated requests/notifications) into [incoming]; [send] writes
 * one message. [start] establishes the connection and may throw
 * [McpAuthRequiredException] for HTTP transports.
 */
internal interface McpTransport {
    val incoming: Channel<String>
    suspend fun start(cwd: File, timeoutMs: Long = 15_000)
    suspend fun send(message: String, timeoutMs: Long = 60_000)
    fun close()
}

// ---------------------------------------------------------------------------
// stdio
// ---------------------------------------------------------------------------

/** Newline-delimited JSON-RPC over the child process's stdin/stdout. */
internal class StdioTransport(
    private val serverName: String,
    private val processFactory: (File) -> Process,
) : McpTransport {

    override val incoming = Channel<String>(Channel.UNLIMITED)
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override suspend fun start(cwd: File, timeoutMs: Long) {
        val proc = try {
            processFactory(cwd)
        } catch (e: Exception) {
            throw ToolFailure(
                "Could not start MCP server '$serverName': ${e.message}. " +
                    "Check the command and that the Linux environment is installed.",
            )
        }
        process = proc
        writer = proc.outputStream.bufferedWriter()
        scope.launch {
            try {
                proc.inputStream.bufferedReader().use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isNotBlank()) incoming.send(line)
                    }
                }
            } catch (_: Exception) {
                // Destroyed or IO error, channel close signals the dead path.
            }
            incoming.close()
        }
    }

    override suspend fun send(message: String, timeoutMs: Long) {
        val w = writer ?: throw ToolFailure("MCP server '$serverName' is not running")
        withContext(Dispatchers.IO) {
            w.write(message)
            w.newLine()
            w.flush()
        }
    }

    override fun close() {
        val proc = process
        process = null
        runCatching { proc?.destroy() }
        incoming.close()
        scope.cancel()
    }

    fun processAlive(): Boolean = process?.isAlive == true
}

// ---------------------------------------------------------------------------
// Streamable HTTP (spec 2025-03-26+)
// ---------------------------------------------------------------------------

/**
 * One HTTP POST per JSON-RPC message to the MCP endpoint; responses come
 * back either as a single application/json body or as an SSE stream, both
 * parsed here. The Mcp-Session-Id issued at initialize is replayed on every
 * later request. Server-initiated messages outside a POST response would
 * need the optional GET SSE stream, which the harness does not use.
 */
internal class StreamableHttpTransport(
    private val url: String,
    private val staticHeaders: Map<String, String>,
    private val authHeader: suspend () -> String?,
    private val client: OkHttpClient,
) : McpTransport {

    override val incoming = Channel<String>(Channel.UNLIMITED)
    private val json = Json { ignoreUnknownKeys = true }
    private val mediaJson = "application/json".toMediaTypeOrNull()
    @Volatile private var sessionId: String? = null

    override suspend fun start(cwd: File, timeoutMs: Long) {}

    override suspend fun send(message: String, timeoutMs: Long) = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json, text/event-stream")
            .header(McpProtocol.HEADER, McpProtocol.REMOTE_VERSION)
            .post(message.toRequestBody(mediaJson))
            .apply {
                sessionId?.let { header("Mcp-Session-Id", it) }
                authHeader()?.let { header("Authorization", it) }
                staticHeaders.forEach { (k, v) -> header(k, v) }
            }
            .build()
        val callClient = if (timeoutMs > 0) {
            client.newBuilder()
                .connectTimeout(minOf(timeoutMs, 10_000), TimeUnit.MILLISECONDS)
                .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build()
        } else {
            client
        }
        val call = callClient.newCall(request)
        try {
            executeCancellable(call).use { resp ->
                if (resp.code == 401) {
                    throw McpAuthRequiredException(
                        McpProtocol.resourceMetadataFromChallenge(resp.header("WWW-Authenticate")),
                        "The MCP server requires authorization (HTTP 401).",
                    )
                }
                if (!resp.isSuccessful) {
                    throw ToolFailure("MCP endpoint returned HTTP ${resp.code} ${resp.message}".trim())
                }
                resp.header("Mcp-Session-Id")?.let { sessionId = it }
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@use // 202 Accepted for notifications
                if (resp.header("Content-Type").orEmpty().contains("text/event-stream")) {
                    sseEvents(body).forEach { incoming.send(it.second) }
                } else {
                    incoming.send(body.trim())
                }
            }
        } catch (e: java.io.IOException) {
            coroutineContext.ensureActive()
            throw McpTransportUnreachableException("MCP endpoint unreachable: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    override fun close() {
        incoming.close()
    }
}

// ---------------------------------------------------------------------------
// HTTP+SSE (the deprecated 2024-11-05 transport, still widely served)
// ---------------------------------------------------------------------------

/**
 * A persistent GET SSE stream delivers server messages; the first `endpoint`
 * event names the URL that client messages are POSTed to.
 */
internal class SseLegacyTransport(
    private val url: String,
    private val staticHeaders: Map<String, String>,
    private val authHeader: suspend () -> String?,
    private val client: OkHttpClient,
) : McpTransport {

    override val incoming = Channel<String>(Channel.UNLIMITED)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val endpointReady = kotlinx.coroutines.CompletableDeferred<Unit>()
    @Volatile private var call: okhttp3.Call? = null
    @Volatile private var postUrl: String? = null

    override suspend fun start(cwd: File, timeoutMs: Long) = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "text/event-stream")
            .apply {
                authHeader()?.let { header("Authorization", it) }
                staticHeaders.forEach { (k, v) -> header(k, v) }
            }
            .build()
        val getCall = client.newBuilder()
            .connectTimeout(minOf(timeoutMs, 10_000), TimeUnit.MILLISECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .build()
            .newCall(request)
        call = getCall
        val resp = withTimeout(timeoutMs) {
            try {
                executeCancellable(getCall)
            } catch (e: java.io.IOException) {
                coroutineContext.ensureActive()
                throw McpTransportUnreachableException("MCP endpoint unreachable: ${e.message ?: e.javaClass.simpleName}")
            }
        }
        if (resp.code == 401) {
            resp.close()
            throw McpAuthRequiredException(
                McpProtocol.resourceMetadataFromChallenge(resp.header("WWW-Authenticate")),
                "The MCP server requires authorization (HTTP 401).",
            )
        }
        if (!resp.isSuccessful) {
            resp.close()
            throw ToolFailure("MCP SSE endpoint returned HTTP ${resp.code} ${resp.message}".trim())
        }
        val response = resp
        scope.launch {
            try {
                response.body?.source()?.use { source ->
                    var event: String? = null
                    val data = StringBuilder()
                    while (true) {
                        val line = source.readUtf8Line() ?: break
                        when {
                            line.isEmpty() -> {
                                val payload = data.toString()
                                val name = event
                                event = null
                                data.setLength(0)
                                if (payload.isNotEmpty()) {
                                    if (name == "endpoint") {
                                        postUrl = resolveUrl(payload.trim())
                                        endpointReady.complete(Unit)
                                    } else {
                                        incoming.send(payload)
                                    }
                                }
                            }
                            line.startsWith("event:") -> event = line.substring(6).trim()
                            line.startsWith("data:") -> {
                                if (data.isNotEmpty()) data.append('\n')
                                data.append(line.substring(5).trimStart(' '))
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Cancelled or connection dropped, channel close signals it.
            }
            if (!endpointReady.isCompleted) {
                endpointReady.completeExceptionally(
                    McpTransportUnreachableException("MCP SSE stream closed before announcing its message endpoint"),
                )
            }
            incoming.close()
        }
        // initialize must not race the endpoint announcement.
        withTimeout(timeoutMs) { endpointReady.await() }
    }

    override suspend fun send(message: String, timeoutMs: Long) = withContext(Dispatchers.IO) {
        val target = postUrl
            ?: throw ToolFailure("MCP server has not announced its message endpoint yet")
        val request = Request.Builder()
            .url(target)
            .header(McpProtocol.HEADER, McpProtocol.REMOTE_VERSION)
            .post(message.toRequestBody("application/json".toMediaTypeOrNull()))
            .apply {
                authHeader()?.let { header("Authorization", it) }
                staticHeaders.forEach { (k, v) -> header(k, v) }
            }
            .build()
        val callClient = if (timeoutMs > 0) {
            client.newBuilder()
                .connectTimeout(minOf(timeoutMs, 10_000), TimeUnit.MILLISECONDS)
                .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build()
        } else {
            client
        }
        val postCall = callClient.newCall(request)
        try {
            executeCancellable(postCall).use { resp ->
                if (resp.code == 401) {
                    throw McpAuthRequiredException(
                        McpProtocol.resourceMetadataFromChallenge(resp.header("WWW-Authenticate")),
                        "The MCP server requires authorization (HTTP 401).",
                    )
                }
                if (!resp.isSuccessful) {
                    throw ToolFailure("MCP endpoint returned HTTP ${resp.code} ${resp.message}".trim())
                }
                // The response, if any, arrives on the SSE stream.
            }
        } catch (e: java.io.IOException) {
            coroutineContext.ensureActive()
            throw McpTransportUnreachableException("MCP endpoint unreachable: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    override fun close() {
        runCatching { call?.cancel() }
        incoming.close()
        scope.cancel()
    }

    private fun resolveUrl(ref: String): String = try {
        java.net.URI(url).resolve(ref).toString()
    } catch (_: Exception) {
        ref
    }
}

/** Parses a complete SSE body into (event, data) pairs, one per blank-line block. */
internal fun sseEvents(body: String): List<Pair<String?, String>> {
    val out = mutableListOf<Pair<String?, String>>()
    var event: String? = null
    val data = StringBuilder()
    fun flush() {
        if (data.isNotEmpty()) out += event to data.toString()
        event = null
        data.setLength(0)
    }
    body.replace("\r\n", "\n").replace('\r', '\n').split('\n').forEach { line ->
        when {
            line.isEmpty() -> flush()
            line.startsWith("event:") -> event = line.substring(6).trim()
            line.startsWith("data:") -> {
                if (data.isNotEmpty()) data.append('\n')
                data.append(line.substring(5).trimStart(' '))
            }
        }
    }
    flush()
    return out
}

/** Runs an OkHttp call asynchronously and cancels the socket immediately on coroutine cancellation. */
private suspend fun executeCancellable(call: okhttp3.Call): okhttp3.Response =
    suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                if (cont.isActive) cont.resume(response) else response.close()
            }
        })
    }

/** Shared OkHttp client for remote MCP transports (tools can be slow: 5 min read). */
internal fun mcpHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(5, TimeUnit.SECONDS)
    .readTimeout(5, TimeUnit.MINUTES)
    .callTimeout(0, TimeUnit.MILLISECONDS)
    .build()
