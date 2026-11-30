package io.github.manig235.gloss.sources

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.app
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/**
 * 매체 파비콘을 실행 시 **그 매체 사이트에서 직접** 받아 온다(공식 로고를 앱에 넣지 않음, 제3자 파비콘 서비스도 안 씀).
 * 순서: 홈페이지의 `<link rel="apple-touch-icon"|"icon">` → `/apple-touch-icon.png` → `/favicon.ico`.
 * 받은 그림은 PNG로 줄여 cacheDir/favicons에 저장하고, 실패하면 하루 동안 다시 시도하지 않는다.
 */
object FaviconLoader {
    private const val TAG = "GlossFavicon"
    private const val MAX_BYTES = 512 * 1024
    private const val MAX_SIDE = 192
    private const val GOOD_SIDE = 64
    private const val MIN_SIDE = 32
    private const val RETRY_MS = 24L * 60 * 60 * 1000

    private val memory = ConcurrentHashMap<String, ImageBitmap>()
    private val locks = ConcurrentHashMap<String, Mutex>()
    private val gate = Semaphore(4)

    /** 메모리에 있으면 바로(화면 첫 그림에서 깜빡임 없이). */
    fun peek(sourceId: String): ImageBitmap? = memory[sourceId]

    /** 파비콘을 돌려준다(디스크 캐시 → 네트워크). 못 받으면 null — 화면은 글자 아이콘을 쓴다. */
    suspend fun load(source: Source): ImageBitmap? {
        memory[source.id]?.let { return it }
        val lock = locks.getOrPut(source.id) { Mutex() }
        return lock.withLock {
            memory[source.id]?.let { return@withLock it }
            withContext(Dispatchers.IO) { loadLocked(source) }?.also { memory[source.id] = it }
        }
    }

    private suspend fun loadLocked(source: Source): ImageBitmap? {
        val dir = File(Graph.app.cacheDir, "favicons").apply { mkdirs() }
        val png = File(dir, "${source.id}.png")
        val miss = File(dir, "${source.id}.miss")
        if (png.isFile) {
            BitmapFactory.decodeFile(png.path)?.let { return it.asImageBitmap() }
        }
        if (miss.isFile && System.currentTimeMillis() - miss.lastModified() < RETRY_MS) return null

        val bmp = gate.withPermit { fetchBest(source) }
        if (bmp == null) {
            runCatching { miss.writeText("") ; miss.setLastModified(System.currentTimeMillis()) }
            Log.i(TAG, "no favicon: ${source.id}")
            return null
        }
        val scaled = scaleDown(bmp)
        runCatching {
            ByteArrayOutputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
                png.writeBytes(out.toByteArray())
            }
            miss.delete()
        }
        return scaled.asImageBitmap()
    }

    /** 후보 주소를 차례로 받아 충분히 큰 첫 그림, 없으면 가장 큰 그림. */
    private fun fetchBest(source: Source): Bitmap? {
        val origin = SourceCatalog.originOf(source.homepage)
        val candidates = LinkedHashSet<String>()
        fetchText(source.homepage)?.let { html -> candidates += iconLinks(html, source.homepage) }
        candidates += "$origin/apple-touch-icon.png"
        candidates += "$origin/favicon.ico"
        var best: Bitmap? = null
        for (url in candidates) {
            val bytes = fetchBytes(url) ?: continue
            val bmp = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull() ?: continue
            if (best == null || bmp.width > best.width) best = bmp
            if (bmp.width >= GOOD_SIDE) break
        }
        // 너무 작은 그림(16px 등)은 크게 늘리면 흐려서 글자 아이콘이 낫다.
        return best?.takeIf { it.width >= MIN_SIDE }
    }

    /**
     * HTML의 아이콘 link 태그 → 큰 것부터 정렬한 절대 주소 목록. SVG는 BitmapFactory가 못 읽어 뺀다.
     * (단위 테스트 대상)
     */
    internal fun iconLinks(html: String, baseUrl: String): List<String> {
        val head = html.substringBefore("</head>", html.take(200_000))
        val out = mutableListOf<Pair<String, Int>>()
        for (m in LINK.findAll(head)) {
            val tag = m.value
            val rel = attr(tag, "rel")?.lowercase() ?: continue
            if ("icon" !in rel) continue
            if ("mask-icon" in rel) continue
            val href = attr(tag, "href")?.let(TextUtil::decodeEntities)?.trim() ?: continue
            if (href.startsWith("data:") || href.substringBefore('?').endsWith(".svg", ignoreCase = true)) continue
            if (attr(tag, "type")?.contains("svg") == true) continue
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

    private fun scaleDown(b: Bitmap): Bitmap {
        val side = maxOf(b.width, b.height)
        if (side <= MAX_SIDE) return b
        val k = MAX_SIDE.toFloat() / side
        return Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", RssFetcher.USER_AGENT)
        }

    private fun fetchText(url: String): String? = runCatching {
        val c = open(url)
        try {
            if (c.responseCode !in 200..299) return null
            c.inputStream.use { readLimited(it, 400_000) }.toString(Charsets.UTF_8)
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    private fun fetchBytes(url: String): ByteArray? = runCatching {
        val c = open(url)
        try {
            if (c.responseCode !in 200..299) return null
            val type = c.contentType?.lowercase().orEmpty()
            if (type.startsWith("text/")) return null
            c.inputStream.use { readLimited(it, MAX_BYTES) }
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    /** InputStream.readNBytes는 API 33부터라 직접 읽는다. */
    private fun readLimited(input: java.io.InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (out.size() < max) {
            val n = input.read(buf, 0, minOf(buf.size, max - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
