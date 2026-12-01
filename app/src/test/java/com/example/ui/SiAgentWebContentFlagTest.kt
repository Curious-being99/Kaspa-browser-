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
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import java.util.ArrayDeque

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SiAgentWebContentFlagTest {

    private fun sseBody(events: List<String>): String =
        events.joinToString("\n\n", postfix = "\n\n") { "data: $it" }

    private fun testSseClient(vararg responses: List<String>): OkHttpClient {
        val queue = ArrayDeque(responses.map(::sseBody))
        return OkHttpClient.Builder()
            .addInterceptor { chain ->
                val body = queue.pollFirst()
                    ?: throw AssertionError("Unexpected additional SI Agent HTTP request")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("text/event-stream".toMediaType()))
                    .build()
            }
            .build()
    }

    @Test
    fun callGroqApiDoesNotGuessWebContentFromReplyTextWhenNoWebToolOrPromptWebUsed() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val events = listOf(
            """{"choices":[{"delta":{"content":"Here are notes.\\n\\nSources: https://example.com"}}]}""",
            """{"choices":[{"delta":{},"finish_reason":"stop"}]}""",
            "[DONE]"
        )
        val result = callGroqApi(
            context = context,
            prompt = "Summarize my offline note",
            activeUrl = "",
            activeTitle = "",
            appContext = "Selected network: mainnet",
            promptContainsWebContent = false,
            endpointUrl = "https://test.invalid/chat/completions",
            apiKeyOverride = "gsk_test_key",
            httpClientOverride = testSseClient(events)
        )
        assertNotNull(result)
        assertTrue(result!!.text.contains("Sources: https://example.com"))
        assertFalse(
            "Must NOT guess containsWebContent=true from reply text alone",
            result.containsWebContent
        )
    }

    @Test
    fun callGroqApiMarksWebContentTrueWhenWebToolRunsInTurn() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val firstRound = listOf(
            """{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","type":"function","function":{"name":"search_public_web","arguments":"{\"query\":\"kaspa\"}"}}]}}]}""",
            """{"choices":[{"delta":{},"finish_reason":"tool_calls"}]}""",
            "[DONE]"
        )
        val secondRound = listOf(
            """{"choices":[{"delta":{"content":"All set."}}]}""",
            """{"choices":[{"delta":{},"finish_reason":"stop"}]}""",
            "[DONE]"
        )
        val result = callGroqApi(
            context = context,
            prompt = "Look this up for me",
            activeUrl = "",
            activeTitle = "",
            appContext = "Selected network: mainnet",
            promptContainsWebContent = false,
            endpointUrl = "https://test.invalid/chat/completions",
            apiKeyOverride = "gsk_test_key",
            toolExecutor = { _, _ -> """{"success":true,"results":[]}""" },
            httpClientOverride = testSseClient(firstRound, secondRound)
        )
        assertNotNull(result)
        assertEquals("All set.", result!!.text)
        assertTrue(
            "Must mark containsWebContent=true whenever any web tool ran in the turn",
            result.containsWebContent
        )
    }

    @Test
    fun callGroqApiMarksWebContentTrueWhenPromptContainsWebContent() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val events = listOf(
            """{"choices":[{"delta":{"content":"Plain answer with no source markers."}}]}""",
            "[DONE]"
        )
        val result = callGroqApi(
            context = context,
            prompt = "Analyze the attached article",
            activeUrl = "",
            activeTitle = "",
            appContext = "Selected network: mainnet",
            promptContainsWebContent = true,
            endpointUrl = "https://test.invalid/chat/completions",
            apiKeyOverride = "gsk_test_key",
            httpClientOverride = testSseClient(events)
        )
        assertNotNull(result)
        assertTrue(
            "Must mark containsWebContent=true when prompt had web content",
            result!!.containsWebContent
        )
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
