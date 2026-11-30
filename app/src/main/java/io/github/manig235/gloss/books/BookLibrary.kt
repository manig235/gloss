package io.github.manig235.gloss.books

import io.github.manig235.gloss.Graph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile
import kotlin.coroutines.coroutineContext

/**
 * 소설 받기: 사용자가 누를 때만 앱 코드가 EPUB 한 권을 받아(크롤링 없음) 파싱하고 DB에 넣은 뒤 EPUB은 지운다.
 * 목차를 먼저 넣고 장마다 본문을 넣으므로, 큰 책도 다 들어간 장부터 읽을 수 있다. 진행률은 books.progress.
 * 플랫폼 독립: 임시 폴더·XML 파서·로그는 [install]로 받는다(안드로이드 cacheDir + android.util.Xml, PC 데이터 폴더 + kxml2).
 */
object BookLibrary {
    /** 받기 요청의 User-Agent(플랫폼이 [install]로 정한다). */
    @Volatile var userAgent = "Gloss"
        private set
    @Volatile private var cacheDir: () -> File = { File(System.getProperty("java.io.tmpdir")) }
    @Volatile private var newParser: (() -> XmlPullParser)? = null
    @Volatile private var log: (String, Throwable?) -> Unit = { _, _ -> }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = HashMap<String, Job>()

    /** 앱 시작 때 한 번. [cacheDir]는 EPUB을 잠깐 둘 폴더, [parser]는 새 XmlPullParser. */
    fun install(userAgent: String, cacheDir: () -> File, parser: () -> XmlPullParser, log: (String, Throwable?) -> Unit) {
        this.userAgent = userAgent
        this.cacheDir = cacheDir
        this.newParser = parser
        this.log = log
    }

    fun isBusy(slug: String): Boolean = synchronized(jobs) { jobs[slug]?.isActive == true }

    /** 받기(이미 받는 중이면 아무것도 안 함). */
    fun download(entry: CatalogBook) {
        synchronized(jobs) {
            if (jobs[entry.path]?.isActive == true) return
            jobs[entry.path] = scope.launch { run(entry) }
        }
    }

    /** 받기 취소 + 책 삭제(본문·분석 결과만, 카드는 남는다). */
    fun delete(bookId: Long) {
        val book = Graph.books.get(bookId) ?: return
        synchronized(jobs) { jobs.remove(book.slug)?.cancel() }
        scope.launch { Graph.books.delete(bookId) }
    }

    private suspend fun run(entry: CatalogBook) {
        val store = Graph.books
        val id = store.ensureBook(entry.path, StandardEbooksSource.SOURCE, entry.title, entry.author, entry.level.code, BookState.DOWNLOADING)
        val dir = File(cacheDir(), "books").apply { mkdirs() }
        val file = File(dir, entry.path.replace('/', '_') + ".epub")
        try {
            store.clearContent(id)
            store.setState(id, BookState.DOWNLOADING, 0f)
            fetch(entry.epubUrl, file) { p -> store.setState(id, BookState.DOWNLOADING, p) }
            // EPUB(zip)이 아니면(안내 페이지 등) 알기 쉽게 실패로.
            val head = file.inputStream().use { val b = ByteArray(2); it.read(b); b }
            if (head[0] != 'P'.code.toByte() || head[1] != 'K'.code.toByte()) {
                throw EpubException("EPUB 파일이 아니에요")
            }
            coroutineContext.ensureActive()
            store.setState(id, BookState.IMPORTING, 0f)
            val parsed = ZipFile(file).use { zip ->
                val parser = newParser ?: error("XML 파서가 없어요")
                EpubParser { parser() }.parse { name -> zip.getEntry(name)?.let { e -> zip.getInputStream(e).use { it.readBytes() } } }
            }
            if (parsed.chapters.isEmpty()) throw EpubException("본문을 찾지 못했어요")
            import(id, parsed)
            store.setWordCount(id, parsed.wordCount)
            store.setState(id, BookState.READY, 1f)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("책 받기 실패 ${entry.path}", e)
            runCatching { store.clearContent(id) }
            store.setState(id, BookState.FAILED, 0f, e.message ?: e.javaClass.simpleName)
        } finally {
            file.delete()
            synchronized(jobs) { jobs.remove(entry.path) }
        }
    }

    /** 파싱한 책을 넣는다: 목차 → 장마다 본문(진행률 갱신). */
    private suspend fun import(bookId: Long, parsed: ParsedBook) {
        val store = Graph.books
        val outline = parsed.chapters.map { c ->
            BookStore.OutlineChapter(c.title, c.partIndex, c.paragraphs.size, c.paragraphs.sumOf(BookText::wordCount))
        }
        val chapters = store.addOutline(bookId, parsed.parts, outline)
        val total = outline.sumOf { it.wordCount }.coerceAtLeast(1)
        var done = 0
        var lastReported = 0f
        for ((i, ch) in chapters.withIndex()) {
            coroutineContext.ensureActive()
            store.fillChapter(ch, parsed.chapters[i].paragraphs.map { NewParagraph(it) })
            done += outline[i].wordCount
            val p = done.toFloat() / total
            if (p - lastReported >= 0.02f || i == chapters.lastIndex) {
                store.setState(bookId, BookState.IMPORTING, p)
                lastReported = p
            }
        }
    }

    private suspend fun fetch(url: String, to: File, onProgress: (Float) -> Unit) {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", "application/epub+zip")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw java.io.IOException("HTTP $code")
            log("책 받기 $code ${conn.contentType} ${conn.contentLengthLong}B ${conn.url}", null)
            val length = conn.contentLengthLong
            var read = 0L
            var last = 0f
            conn.inputStream.use { input ->
                to.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        read += n
                        if (length > 0) {
                            val p = read.toFloat() / length
                            if (p - last >= 0.05f) { onProgress(p); last = p }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
    }
}
