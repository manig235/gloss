package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.Graph
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 실제 Standard Ebooks에서 작은 소설 한 권(Winnie-the-Pooh)을 받아 넣어 본다. 네트워크를 쓰므로 GLOSS_TEST_NETWORK=1일 때만.
 *   GLOSS_TEST_NETWORK=1 ./gradlew -p desktop test --tests '*RealBookDownloadTest*'
 */
class RealBookDownloadTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun downloadWinnieThePooh() {
        assumeTrue(System.getenv("GLOSS_TEST_NETWORK") == "1")
        val events = ArrayList<String>()
        val controller = Controller(AppPaths(tmp.root)) { synchronized(events) { if (it.optString("name") == "books") events += it.toString() } }
        controller.start()
        try {
            val slug = "a-a-milne/winnie-the-pooh"
            controller.handle(JSONObject().put("id", 1).put("action", "books.download").put("slug", slug))
            val until = System.currentTimeMillis() + 180_000
            while (System.currentTimeMillis() < until) {
                val b = Graph.books.bySlug(slug)
                if (b != null && b.state.name in setOf("READY", "FAILED")) break
                Thread.sleep(200)
            }
            val b = Graph.books.bySlug(slug)!!
            assertEquals("받기 실패: ${b.error}", "READY", b.state.name)
            assertTrue(b.wordCount > 15_000)
            val chapters = Graph.books.chapters(b.id)
            // 머리말(Introduction) + 10장.
            assertEquals(11, chapters.size)
            assertTrue(chapters.all { it.ready && it.paragraphCount > 0 })
            assertTrue(chapters[1].title.contains("Introduced"))
            // 받은 EPUB은 지운다.
            assertFalse(File(tmp.root, "cache/books").listFiles().orEmpty().any { it.name.endsWith(".epub") })
            // 진행률 알림이 갔다.
            assertTrue(synchronized(events) { events.size } > 0)
        } finally {
            controller.close()
        }
    }

    /**
     * 서재에 책을 더할 때: 고른 책(쉼표로 나눈 경로, "all"이면 서재 전부)을 앱 코드로 한 권씩 받아 파싱되는지 본다.
     *   GLOSS_TEST_BOOKS=bram-stoker/dracula,... ./gradlew -p desktop test --tests '*RealBookDownloadTest*'
     */
    @Test fun downloadChosenBooks() {
        val chosen = System.getenv("GLOSS_TEST_BOOKS").orEmpty()
        assumeTrue(chosen.isNotBlank())
        val slugs = if (chosen == "all") io.github.manig235.gloss.books.BookCatalog.launch.map { it.path } else chosen.split(',').map { it.trim() }
        val controller = Controller(AppPaths(tmp.root)) { }
        controller.start()
        val failed = ArrayList<String>()
        try {
            slugs.forEachIndexed { n, slug ->
                controller.handle(JSONObject().put("id", n + 1).put("action", "books.download").put("slug", slug))
                val until = System.currentTimeMillis() + 300_000
                while (System.currentTimeMillis() < until) {
                    val b = Graph.books.bySlug(slug)
                    if (b != null && b.state.name in setOf("READY", "FAILED")) break
                    Thread.sleep(200)
                }
                val b = Graph.books.bySlug(slug)
                val chapters = b?.let { Graph.books.chapters(it.id) }.orEmpty()
                val ok = b != null && b.state.name == "READY" && b.wordCount > 5_000 && chapters.isNotEmpty() && chapters.all { it.ready && it.paragraphCount > 0 }
                println("BOOK ${if (ok) "OK" else "FAIL"} $slug state=${b?.state?.name} words=${b?.wordCount} chapters=${chapters.size} first=${chapters.take(3).map { it.title }} error=${b?.error}")
                if (!ok) failed += slug
            }
        } finally {
            controller.close()
        }
        assertTrue("받지 못한 책: $failed", failed.isEmpty())
    }
}
