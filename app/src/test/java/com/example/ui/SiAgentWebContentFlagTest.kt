package com.example.ui

import com.example.network.siagent.SiAgentMemoryStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SiAgentWebContentFlagTest {

    private fun readHttpRequest(input: java.io.InputStream): String {
        val reader = BufferedReader(InputStreamReader(input, Charsets.UTF_8))
        var contentLength = 0
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            if (line.startsWith("Content-Length:", ignoreCase = true)) {
                contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
            }
        }
        if (contentLength <= 0) return ""
        val buf = CharArray(contentLength)
        var offset = 0
        while (offset < contentLength) {
            val read = reader.read(buf, offset, contentLength - offset)
            if (read <= 0) break
            offset += read
        }
        return String(buf, 0, offset)
    }

    private fun writeSseResponse(output: java.io.OutputStream, events: List<String>) {
        val body = events.joinToString("\n\n", postfix = "\n\n") { "data: $it" }
        val bytes = body.toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 200 OK\r\n" +
            "Content-Type: text/event-stream\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        output.write(headers.toByteArray(Charsets.UTF_8))
        output.write(bytes)
        output.flush()
    }

    @Test
    fun callGroqApiDoesNotGuessWebContentFromReplyTextWhenNoWebToolOrPromptWebUsed() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val serverThread = Thread {
            server.accept().use { client ->
                readHttpRequest(client.getInputStream())
                val chunk = """{"choices":[{"delta":{"content":"Here are notes.\n\nSources: https://example.com"}}]}"""
                writeSseResponse(client.getOutputStream(), listOf(chunk, """{"choices":[{"delta":{},"finish_reason":"stop"}]}""", "[DONE]"))
            }
        }.apply {
            isDaemon = true
            start()
        }

        try {
            val result = callGroqApi(
                context = context,
                prompt = "Summarize my offline note",
                activeUrl = "",
                activeTitle = "",
                appContext = "Selected network: mainnet",
                promptContainsWebContent = false,
                endpointUrl = "http://127.0.0.1:${server.localPort}/chat/completions",
                apiKeyOverride = "gsk_test_key"
            )
            assertNotNull(result)
            assertTrue(result!!.text.contains("Sources: https://example.com"))
            assertFalse(
                "Must NOT guess containsWebContent=true from reply text alone",
                result.containsWebContent
            )
        } finally {
            try { server.close() } catch (_: Exception) {}
            serverThread.join(1000)
        }
    }

    @Test
    fun callGroqApiMarksWebContentTrueWhenWebToolRunsInTurn() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val serverThread = Thread {
            // Round 1: model triggers search_public_web tool
            server.accept().use { client ->
                readHttpRequest(client.getInputStream())
                val toolDelta = """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"search_public_web","arguments":"{\"query\":\"kaspa\"}"}}]}}]}"""
                val finishDelta = """{"choices":[{"delta":{},"finish_reason":"tool_calls"}]}"""
                writeSseResponse(client.getOutputStream(), listOf(toolDelta, finishDelta, "[DONE]"))
            }
            // Round 2: model responds with plain text without mentioning URLs
            server.accept().use { client ->
                readHttpRequest(client.getInputStream())
                val textDelta = """{"choices":[{"delta":{"content":"All set."}}]}"""
                val finishDelta = """{"choices":[{"delta":{},"finish_reason":"stop"}]}"""
                writeSseResponse(client.getOutputStream(), listOf(textDelta, finishDelta, "[DONE]"))
            }
        }.apply {
            isDaemon = true
            start()
        }

        try {
            val result = callGroqApi(
                context = context,
                prompt = "Look this up for me",
                activeUrl = "",
                activeTitle = "",
                appContext = "Selected network: mainnet",
                promptContainsWebContent = false,
                endpointUrl = "http://127.0.0.1:${server.localPort}/chat/completions",
                apiKeyOverride = "gsk_test_key",
                toolExecutor = { _, _ -> """{"success":true,"results":[]}""" }
            )
            assertNotNull(result)
            assertEquals("All set.", result!!.text)
            assertTrue(
                "Must mark containsWebContent=true whenever any web tool ran in the turn",
                result.containsWebContent
            )
        } finally {
            try { server.close() } catch (_: Exception) {}
            serverThread.join(1000)
        }
    }

    @Test
    fun callGroqApiMarksWebContentTrueWhenPromptContainsWebContent() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        val serverThread = Thread {
            server.accept().use { client ->
                readHttpRequest(client.getInputStream())
                val textDelta = """{"choices":[{"delta":{"content":"Plain answer with no source markers."}}]}"""
                writeSseResponse(client.getOutputStream(), listOf(textDelta, "[DONE]"))
            }
        }.apply {
            isDaemon = true
            start()
        }

        try {
            val result = callGroqApi(
                context = context,
                prompt = "Analyze the attached article",
                activeUrl = "",
                activeTitle = "",
                appContext = "Selected network: mainnet",
                promptContainsWebContent = true,
                endpointUrl = "http://127.0.0.1:${server.localPort}/chat/completions",
                apiKeyOverride = "gsk_test_key"
            )
            assertNotNull(result)
            assertTrue(
                "Must mark containsWebContent=true when prompt had web content",
                result!!.containsWebContent
            )
        } finally {
            try { server.close() } catch (_: Exception) {}
            serverThread.join(1000)
        }
    }

    @Test
    fun memoryStorePreservesBooleanWebFlagWithoutTextGuessing() {
        val context = RuntimeEnvironment.getApplication()
        SiAgentMemoryStore.clear(context)
        SiAgentMemoryStore.save(
            context,
            listOf(
                SiAgentMemoryStore.Turn(
                    text = "Local note mentioning Sources: https://example.com",
                    isUser = false,
                    containsWebContent = false
                )
            )
        )
        val loaded = SiAgentMemoryStore.load(context)
        assertEquals(1, loaded.size)
        assertFalse(loaded[0].containsWebContent)
        SiAgentMemoryStore.clear(context)
    }
}
