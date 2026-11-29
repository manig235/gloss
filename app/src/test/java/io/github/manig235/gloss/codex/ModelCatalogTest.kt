package io.github.manig235.gloss.codex

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogTest {

    private fun model(id: String, desc: String, efforts: List<String> = listOf("low", "medium", "high"), hidden: Boolean = false) =
        JSONObject().put("id", id).put("model", id).put("displayName", id.uppercase()).put("description", desc)
            .put("isDefault", false).put("hidden", hidden).put("defaultReasoningEffort", "low")
            .put("supportedReasoningEfforts", JSONArray(efforts.map { JSONObject().put("reasoningEffort", it).put("description", "") }))

    private val result = JSONObject().put("data", JSONArray()
        .put(model("gpt-6.2-sol", "Fast, go-to model for coding and everyday work."))
        .put(model("gpt-6.2-astra", "Our most capable model for complex coding."))
        .put(model("gpt-6-luna", "Fast and affordable model for easier tasks."))
        .put(model("gpt-5.6-luna", "Legacy fast model for simpler tasks."))
        .put(model("secret", "hidden", hidden = true))
        .put(JSONObject().put("id", "broken")))

    @Test fun parseSkipsHiddenAndBroken() {
        val list = ModelCatalog.parse(result)
        assertEquals(listOf("gpt-6.2-sol", "gpt-6.2-astra", "gpt-6-luna", "gpt-5.6-luna"), list.map { it.model })
        assertEquals(listOf("low", "medium", "high"), list[0].efforts)
    }

    @Test fun fastCandidatesPreferFastNonLegacyAndDemoteRejected() {
        val list = ModelCatalog.parse(result)
        assertEquals(listOf("gpt-6-luna", "gpt-5.6-luna", "gpt-6.2-sol", "gpt-6.2-astra"), ModelCatalog.fastCandidates(list).map { it.model })
        assertEquals("gpt-5.6-luna", ModelCatalog.fastCandidates(list, setOf("gpt-6-luna")).first().model)
    }

    @Test fun effortSelection() {
        val m = ModelCatalog.parse(result)[0]
        assertEquals("low", ModelCatalog.effortFor(m))
        assertEquals("medium", ModelCatalog.effortFor(m, steps = 1))
        val onlyHigh = m.copy(efforts = listOf("high", "medium"))
        assertEquals("medium", ModelCatalog.effortFor(onlyHigh))
        assertEquals("high", ModelCatalog.effortFor(onlyHigh, steps = 5))
        assertEquals("low", ModelCatalog.effortFor(null))
        assertEquals("medium", ModelCatalog.effortFor(null, steps = 1))
    }

    @Test fun configLocksDownTools() {
        val toml = CodexConfig.toml()
        listOf("web_search = \"disabled\"", "apps = false", "shell_tool = false", "unified_exec = false", "view_image = false",
            "inherit = \"none\"", "cli_auth_credentials_store = \"ephemeral\"").forEach { assertTrue(it, toml.contains(it)) }
        assertFalse(toml.contains("mcp_servers"))
    }

    @Test fun classifyTurnFailures() {
        val m = CodexRuntime.classify("The 'gpt-6.2-sol' model is not supported when using Codex with a ChatGPT account.", null, null)
        assertEquals(CodexRuntime.FailureKind.MODEL_UNAVAILABLE, m.kind)
        assertEquals("gpt-6.2-sol", m.model)
        assertEquals(CodexRuntime.FailureKind.AUTH, CodexRuntime.classify("x", "unauthorized", null).kind)
        assertEquals(CodexRuntime.FailureKind.USAGE_LIMIT, CodexRuntime.classify("You've hit your usage limit.", null, null).kind)
        assertEquals(CodexRuntime.FailureKind.OTHER, CodexRuntime.classify("boom", null, null).kind)
    }
}
