package com.example.engine

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class LocalRpcState(
    val running: Boolean = false,
    val port: Int = DEFAULT_PORT,
    val token: String = "",
    val requestCount: Int = 0,
    val lastMethod: String? = null,
    val error: String? = null,
) {
    val endpointUrl: String get() = "http://127.0.0.1:$port/rpc"

    companion object {
        const val DEFAULT_PORT = 17420
    }
}

/**
 * Opt-in loopback-only (127.0.0.1) JSON-RPC 2.0 automation server inspired by Concat's API.
 * - Strictly binds to InetAddress.getLoopbackAddress() (never exposed to Wi-Fi/internet).
 * - Requires a random per-session Bearer token shown in Pengaturan Studio.
 * - Reads exact HTTP Content-Length bytes (UTF-8 safe for Indonesian/emoji text).
 * - Rejects bodies over 64 KB with HTTP 413 and uses short socket timeouts.
 */
class DanteLocalRpcServer(
    private val dispatcher: (method: String, params: JSONObject) -> JSONObject,
) {
    private val _state = MutableStateFlow(LocalRpcState(token = generateToken()))
    val state: StateFlow<LocalRpcState> = _state.asStateFlow()

    private val startingOrRunning = AtomicBoolean(false)
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var acceptExecutor: ExecutorService? = null

    fun start(port: Int = LocalRpcState.DEFAULT_PORT) {
        if (!startingOrRunning.compareAndSet(false, true)) return
        val token = _state.value.token.ifBlank { generateToken() }
        val executor = Executors.newSingleThreadExecutor()
        acceptExecutor = executor
        executor.execute {
            try {
                val ss = ServerSocket(port, 8, InetAddress.getLoopbackAddress())
                serverSocket = ss
                _state.update {
                    it.copy(running = true, port = ss.localPort, token = token, error = null)
                }
                while (!ss.isClosed) {
                    val client = runCatching { ss.accept() }.getOrNull() ?: break
                    handleClient(client, token)
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(running = false, error = e.message ?: "Gagal membuka server lokal.")
                }
            } finally {
                runCatching { serverSocket?.close() }
                serverSocket = null
                startingOrRunning.set(false)
                _state.update { it.copy(running = false) }
            }
        }
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptExecutor?.shutdownNow()
        acceptExecutor = null
        startingOrRunning.set(false)
        _state.update { it.copy(running = false) }
    }

    private fun handleClient(socket: Socket, expectedToken: String) {
        try {
            socket.soTimeout = 4_000
            val input = socket.getInputStream()
            val requestLine = readAsciiLine(input, MAX_HEADER_LINE_BYTES) ?: return
            val parts = requestLine.split(" ")
            val httpMethod = parts.getOrNull(0).orEmpty().uppercase()
            val path = parts.getOrNull(1).orEmpty()

            var contentLength = -1
            var authHeader = ""
            var headerCount = 0
            while (headerCount < 64) {
                val line = readAsciiLine(input, MAX_HEADER_LINE_BYTES) ?: break
                if (line.isEmpty()) break
                headerCount++
                val idx = line.indexOf(':')
                if (idx > 0) {
                    val key = line.substring(0, idx).trim().lowercase()
                    val value = line.substring(idx + 1).trim()
                    when (key) {
                        "content-length" -> {
                            val parsed = value.toIntOrNull()
                            if (parsed == null || parsed < 0) {
                                writeHttp(socket, 400, rpcError(null, -32600, "Invalid Content-Length"))
                                return
                            }
                            contentLength = parsed
                        }
                        "authorization" -> authHeader = value
                    }
                }
            }

            if (httpMethod != "POST" || !path.startsWith("/rpc")) {
                writeHttp(socket, 404, """{"error":"Use POST /rpc"}""")
                return
            }
            if (authHeader != "Bearer $expectedToken") {
                writeHttp(socket, 401, """{"error":"Unauthorized: Bearer token invalid"}""")
                return
            }
            if (contentLength > MAX_BODY_BYTES) {
                writeHttp(socket, 413, rpcError(null, -32600, "Payload too large (max 64 KB)"))
                return
            }
            if (contentLength <= 0) {
                writeHttp(socket, 400, rpcError(null, -32700, "Empty JSON-RPC body"))
                return
            }

            val bodyBytes = ByteArray(contentLength)
            var readTotal = 0
            while (readTotal < contentLength) {
                val r = input.read(bodyBytes, readTotal, contentLength - readTotal)
                if (r <= 0) break
                readTotal += r
            }
            if (readTotal < contentLength) {
                writeHttp(socket, 400, rpcError(null, -32700, "Incomplete request body"))
                return
            }
            val rawBody = String(bodyBytes, 0, readTotal, Charsets.UTF_8)
            val req = runCatching { JSONObject(rawBody) }.getOrNull()
            if (req == null) {
                writeHttp(socket, 400, rpcError(null, -32700, "Invalid JSON"))
                return
            }

            val id = req.opt("id")
            val method = req.optString("method").trim()
            val params = req.optJSONObject("params") ?: JSONObject()
            if (method.isBlank()) {
                writeHttp(socket, 400, rpcError(id, -32600, "Missing method"))
                return
            }

            val resultJson = try {
                dispatcher(method, params)
            } catch (e: Exception) {
                writeHttp(socket, 200, rpcError(id, -32000, e.message ?: "Method error"))
                return
            }

            _state.update {
                it.copy(requestCount = it.requestCount + 1, lastMethod = method, error = null)
            }
            val response = JSONObject().apply {
                put("jsonrpc", "2.0")
                if (id != null) put("id", id)
                put("result", resultJson)
            }.toString()
            writeHttp(socket, 200, response)
        } catch (_: Exception) {
            // Silently close malformed/timed-out sockets
        } finally {
            runCatching { socket.close() }
        }
    }

    /**
     * Reads one CRLF/LF-terminated HTTP header line directly from the raw InputStream so no
     * extra body bytes are pre-buffered (critical for accurate byte-length UTF-8 body reads).
     */
    private fun readAsciiLine(input: InputStream, maxBytes: Int): String? {
        val out = ByteArrayOutputStream(128)
        var sawAny = false
        while (out.size() < maxBytes) {
            val b = input.read()
            if (b == -1) return if (sawAny) out.toString(Charsets.ISO_8859_1.name()) else null
            sawAny = true
            if (b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
        }
        return out.toString(Charsets.ISO_8859_1.name())
    }

    private fun writeHttp(socket: Socket, code: Int, jsonBody: String) {
        val bytes = jsonBody.toByteArray(Charsets.UTF_8)
        val statusText = when (code) {
            200 -> "OK"
            400 -> "Bad Request"
            401 -> "Unauthorized"
            404 -> "Not Found"
            413 -> "Payload Too Large"
            else -> "Error"
        }
        val headers = "HTTP/1.1 $code $statusText\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        socket.getOutputStream().apply {
            write(headers.toByteArray(Charsets.UTF_8))
            write(bytes)
            flush()
        }
        runCatching {
            socket.shutdownOutput()
            if (code >= 400) {
                val prevTimeout = socket.soTimeout
                socket.soTimeout = 150
                val sink = ByteArray(4096)
                val input = socket.getInputStream()
                var drained = 0
                while (drained < 262_144) {
                    val r = input.read(sink)
                    if (r <= 0) break
                    drained += r
                }
                socket.soTimeout = prevTimeout
            }
        }
    }

    private fun rpcError(id: Any?, code: Int, message: String): String =
        JSONObject().apply {
            put("jsonrpc", "2.0")
            if (id != null) put("id", id)
            put("error", JSONObject().put("code", code).put("message", message))
        }.toString()

    private fun generateToken(): String {
        val bytes = ByteArray(12)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val MAX_BODY_BYTES = 65_536
        private const val MAX_HEADER_LINE_BYTES = 8_192
    }
}
