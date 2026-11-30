package io.github.manig235.gloss.sources

import java.net.URI

/** 매체 홈페이지 HTML에서 아이콘 주소 찾기(안드로이드 [FaviconLoader]와 PC가 같이 쓴다, 순수 함수). */
object FaviconLinks {
    /**
     * HTML의 아이콘 link 태그 → 큰 것부터 정렬한 절대 주소 목록. SVG는 BitmapFactory가 못 읽어 빼고(PC 화면은 allowSvg로 받는다).
     * (단위 테스트 대상)
     */
    fun iconLinks(html: String, baseUrl: String, allowSvg: Boolean = false): List<String> {
        val head = html.substringBefore("</head>", html.take(200_000))
        val out = mutableListOf<Pair<String, Int>>()
        for (m in LINK.findAll(head)) {
            val tag = m.value
            val rel = attr(tag, "rel")?.lowercase() ?: continue
            if ("icon" !in rel) continue
            if ("mask-icon" in rel) continue
            val href = attr(tag, "href")?.let(TextUtil::decodeEntities)?.trim() ?: continue
            if (href.startsWith("data:")) continue
            val svg = href.substringBefore('?').endsWith(".svg", ignoreCase = true) || attr(tag, "type")?.contains("svg") == true
            if (svg && !allowSvg) continue
            val size = attr(tag, "sizes")?.lowercase()?.split(' ')
                ?.mapNotNull { it.substringBefore('x').toIntOrNull() }?.maxOrNull()
                ?: if ("apple-touch-icon" in rel) 180 else 16
            val abs = runCatching { URI(baseUrl).resolve(href).toString() }.getOrNull() ?: continue
            if (!abs.startsWith("http")) continue
            out += abs to size
        }
        // 너무 큰 그림(512+)은 받는 데 오래 걸려 180 근처를 먼저 본다.
        return out.sortedWith(compareBy<Pair<String, Int>> { if (it.second > 360) 1 else 0 }.thenByDescending { it.second })
            .map { it.first }.distinct()
    }

    private val LINK = Regex("<link\\b[^>]*>", RegexOption.IGNORE_CASE)

    private fun attr(tag: String, name: String): String? =
        Regex("\\b$name\\s*=\\s*(\"([^\"]*)\"|'([^']*)'|([^\\s>]+))", RegexOption.IGNORE_CASE).find(tag)
            ?.let { m -> m.groupValues[2].ifEmpty { m.groupValues[3].ifEmpty { m.groupValues[4] } } }

}
