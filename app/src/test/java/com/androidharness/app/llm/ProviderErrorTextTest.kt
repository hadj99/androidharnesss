package com.androidharness.app.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderErrorTextTest {
    // OpenRouter wraps an upstream NVIDIA 404 like this; the real reason is
    // the JSON document inside error.metadata.raw.
    private val wrapped404 = """{"error":{"message":"Provider returned error","code":404,"metadata":{"raw":"{\"status\":404,\"title\":\"Not Found\",\"detail\":\"Function '11111111-2222-3333-4444-555555555555': Not found for account 'acc-1'\"}","provider_name":"Nvidia","is_byok":false}}}"""

    @Test fun unwrapsGatewayWrapperReason() {
        assertEquals(
            "Function '11111111-2222-3333-4444-555555555555': Not found for account 'acc-1'",
            ProviderErrorText.reason(wrapped404))
        assertEquals("Nvidia", ProviderErrorText.providerName(wrapped404))
    }

    @Test fun wrappedNotFoundExplainsTheDeadRoute() {
        val guidance = ProviderErrorText.missingModel(404, wrapped404, "some/model")
        assertTrue(guidance, guidance != null)
        assertTrue(guidance, guidance!!.contains("(Nvidia)"))
        assertTrue(guidance, guidance.contains("Not found for account"))
        assertTrue(guidance, guidance.contains("Refresh the model list"))
        // Chat errors surface the same guidance instead of the raw body.
        assertTrue(ApiException(404, wrapped404).message!!.contains("Refresh the model list"))
    }

    @Test fun specificReasonsStayUntouched() {
        assertNull(ProviderErrorText.missingModel(404, """{"message":"missing"}""", "m"))
        assertNull(ProviderErrorText.missingModel(
            404, """{"error":{"message":"model gpt-x does not exist"}}""", "gpt-x"))
        assertEquals("missing", ProviderErrorText.reason("""{"message":"missing"}"""))
    }
}
