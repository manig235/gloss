package io.github.manig235.gloss.codex

import org.json.JSONObject

/** `model/list`가 돌려주는 모델 하나(etl-android ModelCatalog에서 옮김). */
data class ModelInfo(
    val id: String,
    /** `thread/start`·`turn/start`의 `model`에 넣는 값. */
    val model: String,
    val displayName: String,
    val description: String,
    val isDefault: Boolean,
    val hidden: Boolean,
    val defaultEffort: String?,
    /** 지원하는 추론 강도(낮은 것부터, 응답 순서 그대로). */
    val efforts: List<String>,
)

object ModelCatalog {

    /** 추론 강도의 낮은 → 높은 순서. 모르는 값은 끝에 둔다. */
    private val EFFORT_ORDER = listOf("none", "minimal", "low", "medium", "high", "xhigh", "max", "ultra")

    /** `model/list` result → 목록. 숨김 모델과 필드가 이상한 항목은 뺀다. 예외를 던지지 않는다. */
    fun parse(result: JSONObject): List<ModelInfo> {
        val data = result.optJSONArray("data") ?: return emptyList()
        val list = ArrayList<ModelInfo>()
        for (i in 0 until data.length()) {
            val o = data.optJSONObject(i) ?: continue
            val info = parseOne(o) ?: continue
            if (!info.hidden) list += info
        }
        return list
    }

    private fun parseOne(o: JSONObject): ModelInfo? {
        val id = str(o, "id")?.takeIf { it.isNotEmpty() } ?: return null
        val model = str(o, "model")?.takeIf { it.isNotEmpty() } ?: return null
        val name = str(o, "displayName")?.takeIf { it.isNotEmpty() } ?: model
        val efforts = ArrayList<String>()
        o.optJSONArray("supportedReasoningEfforts")?.let { arr ->
            for (j in 0 until arr.length()) {
                val e = arr.opt(j)
                val v = (e as? JSONObject)?.let { str(it, "reasoningEffort") } ?: (e as? String)
                if (!v.isNullOrEmpty()) efforts += v
            }
        }
        return ModelInfo(
            id = id, model = model, displayName = name,
            description = str(o, "description").orEmpty(),
            isDefault = o.opt("isDefault") == true,
            hidden = o.opt("hidden") == true,
            defaultEffort = str(o, "defaultReasoningEffort")?.takeIf { it.isNotEmpty() },
            efforts = efforts,
        )
    }

    private fun str(o: JSONObject, key: String): String? = o.opt(key) as? String

    /**
     * "자동"일 때 쓸 모델 후보를 빠른 것부터. 카탈로그에 속도 값이 없으므로 설명·이름으로 어림한다:
     * "fast/affordable/easier"·luna·mini·nano → 그다음 "fast"(sol 등) → 나머지. 같은 등급이면 legacy가 아닌 것, 그다음 응답 순서.
     * [rejected]는 이번 실행에서 계정이 거절한 모델이라 뒤로 보낸다(완전히 빼지는 않는다).
     */
    fun fastCandidates(models: List<ModelInfo>, rejected: Set<String> = emptySet()): List<ModelInfo> =
        models.withIndex().sortedWith(compareBy(
            { if (it.value.model in rejected) 1 else 0 },
            { speedTier(it.value) },
            { if (it.value.description.contains("legacy", ignoreCase = true)) 1 else 0 },
            { it.index },
        )).map { it.value }

    internal fun speedTier(m: ModelInfo): Int {
        val d = m.description.lowercase()
        val n = (m.model + " " + m.displayName).lowercase()
        return when {
            listOf("luna", "mini", "nano", "flash").any { it in n } -> 0
            "fast" in d && listOf("affordable", "easier", "simple", "cheap", "light").any { it in d } -> 0
            "fast" in d || "efficient" in d -> 1
            else -> 2
        }
    }

    /**
     * 모델이 지원하는 강도 중 [wanted](없으면 그보다 한 단계씩 높은 것)를 고른다.
     * [steps]만큼 높인다(문장 해설은 1). 지원 목록이 비면 [wanted]를 그대로(서버가 판단).
     */
    fun effortFor(model: ModelInfo?, wanted: String = "low", steps: Int = 0): String? {
        val supported = model?.efforts.orEmpty()
        if (supported.isEmpty()) {
            val i = EFFORT_ORDER.indexOf(wanted)
            return EFFORT_ORDER.getOrNull(i + steps) ?: wanted
        }
        val sorted = supported.sortedBy { EFFORT_ORDER.indexOf(it).let { i -> if (i < 0) 99 else i } }
        val base = EFFORT_ORDER.indexOf(wanted)
        val start = sorted.indexOfFirst { EFFORT_ORDER.indexOf(it) >= base }.let { if (it < 0) sorted.lastIndex else it }
        return sorted[(start + steps).coerceAtMost(sorted.lastIndex)]
    }
}
