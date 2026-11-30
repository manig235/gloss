package io.github.manig235.gloss.books

import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.net.URLDecoder

/** EPUB 한 권을 파싱한 결과. 장의 partIndex는 [parts] 안 번호(편이 없는 장은 null). */
data class ParsedBook(
    val title: String?,
    val author: String?,
    val parts: List<String>,
    val chapters: List<ParsedChapter>,
) {
    val wordCount: Int get() = chapters.sumOf { c -> c.paragraphs.sumOf(BookText::wordCount) }
}

data class ParsedChapter(val title: String, val partIndex: Int?, val paragraphs: List<String>)

/**
 * EPUB(zip) → 편·장·문단. Standard Ebooks의 깔끔한 XHTML을 전제로 한다.
 *
 * 1. META-INF/container.xml → OPF. OPF의 spine 순서대로 본문 파일을 읽어 문단(블록)을 한 줄로 늘어놓고,
 *    id가 있는 요소마다 그 자리(블록 번호)를 기억한다.
 * 2. 목차(nav, epub:type="toc")의 항목마다 가리키는 자리를 찾고, 다음 항목 자리까지를 그 장의 본문으로 본다.
 * 3. 구조: 단편(se:short-story 등)이거나 아래에 장이 있는 항목 = 편, 그 아래 끝 항목 = 장.
 *    단편집을 묶는 더 위 단계(소설집 이름)는 건너뛴다. 편이 아닌 끝 항목은 편 없는 장.
 * 4. 앞뒤 부속(표제지, 판권, 헌사, 제사, 목차, 주석, 콜로폰, 저작권 없음 안내 등)은 epub:type으로 건너뛴다.
 *    제목(h1~h6, hgroup)은 장 제목으로 따로 보여 주므로 본문에서 뺀다. 주석 번호(noteref)도 뺀다.
 *
 * [newParser]: 앱은 android.util.Xml.newPullParser, 단위 테스트는 kxml2.
 */
class EpubParser(private val newParser: () -> XmlPullParser) {

    fun parse(read: (String) -> ByteArray?): ParsedBook {
        val container = read("META-INF/container.xml") ?: throw EpubException("container.xml이 없어요")
        val opfPath = rootFile(container) ?: throw EpubException("OPF 경로를 찾지 못했어요")
        val opfBytes = read(opfPath) ?: throw EpubException("OPF가 없어요: $opfPath")
        val opf = parseOpf(opfBytes, dirOf(opfPath))

        val content = Content()
        for (path in opf.spine) {
            val bytes = read(path) ?: continue
            readXhtml(path, bytes, content)
        }
        val nav = opf.navPath?.let { p -> read(p)?.let { parseNav(it, dirOf(p)) } }.orEmpty()
        val outline = if (nav.isNotEmpty()) buildFromToc(nav, content) else null
        val chapters = outline?.takeIf { it.chapters.isNotEmpty() } ?: fallback(opf.spine, content)
        return ParsedBook(opf.title, opf.author, chapters.parts, chapters.chapters)
    }

    // ── OPF ─────────────────────────────────────────────────

    private class Opf(val title: String?, val author: String?, val spine: List<String>, val navPath: String?)

    private fun rootFile(container: ByteArray): String? {
        val p = parser(container)
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG && p.name == "rootfile") return p.getAttributeValue(null, "full-path")
        }
        return null
    }

    private fun parseOpf(bytes: ByteArray, base: String): Opf {
        val p = parser(bytes)
        val manifest = HashMap<String, Pair<String, String>>() // id → (href, properties)
        val spineIds = ArrayList<String>()
        var title: String? = null
        var author: String? = null
        var navHref: String? = null
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            if (p.eventType != XmlPullParser.START_TAG) continue
            when (p.name) {
                "dc:title" -> if (title == null) title = p.nextText().trim()
                "dc:creator" -> if (author == null) author = p.nextText().trim()
                "item" -> {
                    val id = p.getAttributeValue(null, "id") ?: continue
                    val href = p.getAttributeValue(null, "href") ?: continue
                    val props = p.getAttributeValue(null, "properties").orEmpty()
                    manifest[id] = href to props
                    if (props.split(' ').contains("nav")) navHref = href
                }
                "itemref" -> {
                    if (p.getAttributeValue(null, "linear") == "no") continue
                    p.getAttributeValue(null, "idref")?.let { spineIds += it }
                }
            }
        }
        val spine = spineIds.mapNotNull { manifest[it]?.first }.map { resolve(base, it) }
        return Opf(title, author, spine, navHref?.let { resolve(base, it) })
    }

    // ── 본문 ────────────────────────────────────────────────

    /** spine 전체를 이어 붙인 블록(문단)과, id·파일 시작 자리. */
    private class Content {
        val blocks = ArrayList<String>()
        val anchors = HashMap<String, Int>()      // "path#id" → 블록 번호
        val anchorTypes = HashMap<String, String>() // "path#id" → epub:type
        val fileStart = HashMap<String, Int>()
        val fileTypes = HashMap<String, String>()  // 파일의 body + 첫 구획 epub:type
        val fileEnd = HashMap<String, Int>()
        val fileTitles = HashMap<String, String>()
    }

    private fun readXhtml(path: String, bytes: ByteArray, out: Content) {
        val p = parser(bytes)
        out.fileStart[path] = out.blocks.size
        val sb = StringBuilder()
        var inBody = false
        var skipDepth = 0          // 건너뛰는 요소 안 깊이(0이면 건너뛰지 않음)
        var depth = 0
        var bodyDepth = -1
        val typeParts = ArrayList<String>()
        var blockDepth = -1        // 지금 모으는 블록을 연 요소의 깊이(-1이면 블록 밖)

        fun flush() {
            val t = BookText.clean(sb.toString())
            if (t.isNotEmpty()) out.blocks += t
            sb.setLength(0)
        }

        while (true) {
            when (p.next()) {
                XmlPullParser.END_DOCUMENT -> break
                XmlPullParser.START_TAG -> {
                    depth++
                    val name = p.name.lowercase()
                    if (name == "title" && !inBody) {
                        runCatching { p.nextText() }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.let { out.fileTitles[path] = it }
                        depth--
                        continue
                    }
                    if (name == "body") { inBody = true; bodyDepth = depth }
                    val type = p.getAttributeValue(null, "epub:type").orEmpty()
                    if (inBody && depth <= bodyDepth + 1 && type.isNotEmpty()) typeParts += type
                    p.getAttributeValue(null, "id")?.let { id ->
                        out.anchors["$path#$id"] = out.blocks.size + (if (blockDepth >= 0 && sb.isNotBlank()) 1 else 0)
                        if (type.isNotEmpty()) out.anchorTypes["$path#$id"] = type
                    }
                    if (!inBody) continue
                    if (skipDepth > 0) { skipDepth++; continue }
                    if (name in SKIP_TAGS || type.split(' ').any { it in SKIP_TYPES }) {
                        skipDepth = 1
                        continue
                    }
                    when {
                        name == "br" -> sb.append('\n')
                        name in BLOCK_TAGS -> {
                            if (sb.isNotBlank()) flush() else sb.setLength(0)
                            blockDepth = depth
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (skipDepth > 0) {
                        skipDepth--
                    } else if (inBody) {
                        val name = p.name.lowercase()
                        if (depth == blockDepth) { flush(); blockDepth = -1 }
                        else if (blockDepth < 0 && name in CONTAINER_TAGS && sb.isNotBlank()) flush()
                        if (name == "body") { inBody = false; flush() }
                    }
                    depth--
                }
                XmlPullParser.TEXT -> {
                    if (inBody && skipDepth == 0) {
                        val t = p.text ?: ""
                        // 원문 줄바꿈은 공백이다(행 바꿈은 <br/>만).
                        if (blockDepth >= 0 || t.isNotBlank()) sb.append(t.replace('\n', ' ').replace('\r', ' '))
                    }
                }
            }
        }
        flush()
        out.fileTypes[path] = typeParts.joinToString(" ")
        out.fileEnd[path] = out.blocks.size
    }

    // ── 목차 ────────────────────────────────────────────────

    private class TocNode(var title: String = "", var target: String? = null) {
        val children = ArrayList<TocNode>()
        var pos: Int? = null
        var type: String = ""
        var skipped = false
    }

    private fun parseNav(bytes: ByteArray, base: String): List<TocNode> {
        val p = parser(bytes)
        val roots = ArrayList<TocNode>()
        val stack = ArrayList<TocNode>()  // 열린 li
        var inToc = false
        var navDepth = 0
        var aDepth = 0
        val title = StringBuilder()
        var depth = 0
        while (true) {
            when (p.next()) {
                XmlPullParser.END_DOCUMENT -> break
                XmlPullParser.START_TAG -> {
                    depth++
                    val name = p.name
                    if (name == "nav" && !inToc) {
                        val type = p.getAttributeValue(null, "epub:type").orEmpty()
                        if (type.split(' ').contains("toc")) { inToc = true; navDepth = depth }
                        continue
                    }
                    if (!inToc) continue
                    when (name) {
                        "li" -> {
                            val node = TocNode()
                            (stack.lastOrNull()?.children ?: roots) += node
                            stack += node
                            title.setLength(0)
                        }
                        "a" -> {
                            aDepth = depth
                            title.setLength(0)
                            stack.lastOrNull()?.target = p.getAttributeValue(null, "href")?.let { resolveWithFragment(base, it) }
                        }
                        "ol" -> {
                            // 하위 목록이 시작되기 전까지 모은 글자가 이 항목 제목(a가 없을 때).
                            stack.lastOrNull()?.let { if (it.title.isEmpty()) it.title = BookText.clean(title.toString()).replace('\n', ' ') }
                            title.setLength(0)
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (inToc) {
                        when (p.name) {
                            "a" -> if (depth == aDepth) {
                                stack.lastOrNull()?.title = BookText.clean(title.toString()).replace('\n', ' ')
                                title.setLength(0); aDepth = 0
                            }
                            "li" -> {
                                stack.lastOrNull()?.let { if (it.title.isEmpty()) it.title = BookText.clean(title.toString()).replace('\n', ' ') }
                                title.setLength(0)
                                stack.removeLastOrNull()
                            }
                            "nav" -> if (depth == navDepth) inToc = false
                        }
                    }
                    depth--
                }
                XmlPullParser.TEXT -> if (inToc) title.append(p.text)
            }
        }
        return roots
    }

    private class Outline(val parts: List<String>, val chapters: List<ParsedChapter>)

    private fun buildFromToc(roots: List<TocNode>, c: Content): Outline {
        val all = ArrayList<TocNode>()
        fun collect(ns: List<TocNode>) { for (n in ns) { all += n; collect(n.children) } }
        collect(roots)
        // 자리와 종류 정하기(아래부터: 링크 없는 항목은 첫 자식 자리).
        fun locate(n: TocNode) {
            n.children.forEach(::locate)
            val t = n.target
            if (t != null) {
                val file = t.substringBefore('#')
                val frag = t.substringAfter('#', "")
                n.pos = if (frag.isNotEmpty()) c.anchors[t] ?: c.fileStart[file] else c.fileStart[file]
                n.type = (if (frag.isNotEmpty()) c.anchorTypes[t] else null) ?: c.fileTypes[file].orEmpty()
                if (c.fileStart[file] == null) n.skipped = true
            } else {
                n.pos = n.children.firstNotNullOfOrNull { it.pos }
            }
            if (n.type.split(' ').any { it in SKIP_TYPES }) n.skipped = true
        }
        roots.forEach(::locate)
        val bounds = all.mapNotNull { it.pos }.toSortedSet()
        fun end(pos: Int): Int = bounds.tailSet(pos + 1).firstOrNull() ?: c.blocks.size
        fun body(from: Int?, to: Int?): List<String> {
            if (from == null) return emptyList()
            val e = (to ?: end(from)).coerceAtMost(c.blocks.size)
            return if (e <= from) emptyList() else c.blocks.subList(from, e).toList()
        }
        fun isStory(n: TocNode) = n.type.split(' ').any { it in STORY_TYPES }
        fun hasStory(n: TocNode): Boolean = isStory(n) || n.children.any(::hasStory)

        val parts = ArrayList<String>()
        val chapters = ArrayList<ParsedChapter>()
        fun chapter(title: String, part: Int?, paras: List<String>) {
            if (paras.isNotEmpty()) chapters += ParsedChapter(title.ifBlank { "${chapters.size + 1}" }, part, paras)
        }
        fun leaves(ns: List<TocNode>, part: Int?) {
            for (n in ns) {
                if (n.skipped) continue
                if (n.children.isEmpty()) chapter(n.title, part, body(n.pos, null))
                else {
                    chapter(n.title, part, body(n.pos, n.children.firstNotNullOfOrNull { it.pos }))
                    leaves(n.children, part)
                }
            }
        }
        fun walk(ns: List<TocNode>) {
            for (n in ns) {
                if (n.skipped && n.children.isEmpty()) continue
                val asPart = !n.skipped && (isStory(n) || (n.children.isNotEmpty() && n.children.none(::hasStory)))
                when {
                    asPart -> {
                        val before = chapters.size
                        parts += n.title
                        val pi = parts.lastIndex
                        if (n.children.isEmpty()) chapter(n.title, pi, body(n.pos, null))
                        else {
                            // 편 머리에 본문이 있으면(서문 등) 편 이름으로 된 장 하나.
                            chapter(n.title, pi, body(n.pos, n.children.firstNotNullOfOrNull { it.pos }))
                            leaves(n.children, pi)
                        }
                        if (chapters.size == before) parts.removeAt(pi)
                    }
                    n.children.isNotEmpty() -> walk(n.children) // 단편집 묶음 단계는 건너뛴다
                    else -> chapter(n.title, null, body(n.pos, null))
                }
            }
        }
        walk(roots)
        return Outline(parts, chapters)
    }

    /** 목차가 없거나 쓸 수 없을 때: 본문 파일 하나 = 장 하나. */
    private fun fallback(spine: List<String>, c: Content): Outline {
        val chapters = spine.mapNotNull { f ->
            val s = c.fileStart[f] ?: return@mapNotNull null
            val e = c.fileEnd[f] ?: return@mapNotNull null
            if (e <= s || c.fileTypes[f].orEmpty().split(' ').any { it in SKIP_TYPES }) return@mapNotNull null
            ParsedChapter(c.fileTitles[f] ?: f.substringAfterLast('/').substringBeforeLast('.'), null, c.blocks.subList(s, e).toList())
        }
        return Outline(emptyList(), chapters)
    }

    // ── 도우미 ──────────────────────────────────────────────

    private fun parser(bytes: ByteArray): XmlPullParser = newParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        setInput(ByteArrayInputStream(bytes), "UTF-8")
    }

    private fun resolveWithFragment(base: String, href: String): String {
        val file = href.substringBefore('#')
        val frag = href.substringAfter('#', "")
        val path = if (file.isEmpty()) base.trimEnd('/') else resolve(base, file)
        return if (frag.isEmpty()) path else "$path#$frag"
    }

    companion object {
        /** 건너뛰는 앞뒤 부속·주석. */
        val SKIP_TYPES = setOf(
            "titlepage", "halftitlepage", "imprint", "copyright-page", "colophon", "toc", "loi", "lot", "landmarks",
            "dedication", "epigraph", "endnotes", "endnote", "footnotes", "footnote", "rearnotes", "rearnote", "noteref",
            "bridgehead", "acknowledgments", "seriespage", "frontispiece", "index", "glossary", "bibliography",
        )
        /** 편(단편 하나)으로 보는 종류. */
        val STORY_TYPES = setOf("se:short-story", "se:novella", "se:novelette")

        private val SKIP_TAGS = setOf("h1", "h2", "h3", "h4", "h5", "h6", "hgroup", "figure", "img", "table", "nav", "script", "style", "svg", "math")
        private val BLOCK_TAGS = setOf("p", "li", "dt", "dd", "figcaption", "pre")
        private val CONTAINER_TAGS = setOf("div", "blockquote", "section", "article", "header", "footer", "ol", "ul", "dl")

        fun dirOf(path: String): String = path.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" }

        /** base 디렉터리(끝 /)에서 상대 경로를 푼다. ".."와 퍼센트 인코딩을 처리한다. */
        fun resolve(base: String, href: String): String {
            val decoded = runCatching { URLDecoder.decode(href.replace("+", "%2B"), "UTF-8") }.getOrDefault(href)
            val parts = ArrayList<String>()
            val joined = if (decoded.startsWith("/")) decoded.drop(1) else base + decoded
            for (seg in joined.split('/')) {
                when (seg) {
                    "", "." -> Unit
                    ".." -> parts.removeLastOrNull()
                    else -> parts += seg
                }
            }
            return parts.joinToString("/")
        }
    }
}

class EpubException(message: String) : Exception(message)
