package io.github.manig235.gloss.desktop

import io.github.manig235.gloss.Graph
import io.github.manig235.gloss.books.BookState
import io.github.manig235.gloss.data.AnalysisState
import io.github.manig235.gloss.data.Annotation
import io.github.manig235.gloss.data.Article
import io.github.manig235.gloss.data.Card
import io.github.manig235.gloss.data.DocKey
import io.github.manig235.gloss.data.GlossSchema
import io.github.manig235.gloss.data.Rating
import io.github.manig235.gloss.data.ReviewLog
import io.github.manig235.gloss.data.Sentence
import io.github.manig235.gloss.data.WordInfo
import io.github.manig235.gloss.review.ReviewRepo
import io.github.manig235.gloss.settings.GlossSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.sql.DriverManager

/** 공유 저장소(ArticleStore·VocabStore·AnalysisStore·BookStore·ReviewRepo)를 PC의 JDBC 구현으로 돌려 본다. */
class StorageTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun open(file: File = File(tmp.root, "gloss.db")): JdbcGlossDb =
        JdbcGlossDb(file).also { Graph.install(it, GlossSettings(FilePrefs(File(tmp.root, "settings.json")))) }

    private fun word(lemma: String) = WordInfo(surface = lemma, lemma = lemma, isPhrase = false, meaningKo = "뜻", synonyms = listOf("x"))

    @Test fun articlesAnalysisAndCards() {
        val db = open()
        val id = Graph.articles.insert(Article(url = "https://x/a", sourceId = "web", title = "T"), listOf("Hello world.", "Second one."))
        assertEquals(id, Graph.articles.insert(Article(url = "https://x/a", sourceId = "web", title = "T2"), listOf("x")))
        assertEquals(listOf(AnalysisState.PENDING, AnalysisState.PENDING), Graph.articles.paragraphs(id).map { it.state })

        val doc = DocKey.article(id)
        Graph.analysis.saveAnalysis(doc, 0, listOf(Sentence(doc, 0, 0, 0, 12, "안녕")), listOf(Annotation(doc = doc, paragraphIndex = 0, start = 6, end = 11, info = word("world"))))
        assertEquals(AnalysisState.DONE, Graph.articles.paragraphs(id)[0].state)
        assertEquals("안녕", Graph.analysis.sentences(doc).single().translationKo)
        assertEquals(listOf("x"), Graph.analysis.annotations(doc).single().info.synonyms)
        Graph.analysis.setSentenceExplanation(doc, 0, 0, "해설")
        assertEquals("해설", Graph.analysis.sentences(doc).single().explanationKo)
        Graph.analysis.updateAnnotationInfo(doc, 0, 6, 11, word("world").copy(ipa = "/w/"))
        assertEquals("/w/", Graph.analysis.annotations(doc).single().info.ipa)
        Graph.analysis.logTap("world", null, true, doc)

        val card = Card(info = word("world"), sentence = "Hello world.", answerStart = 6, answerEnd = 11, articleId = id, articleTitle = "T", articleUrl = "https://x/a", due = 0)
        val (cardId, created) = Graph.vocab.addFromTap(card)
        assertTrue(created)
        assertFalse(Graph.vocab.addFromTap(card).second)
        assertEquals(1, Graph.vocab.dueCount())
        assertEquals(setOf("world"), Graph.vocab.lemmas())
        val v = db.cardsVersion.value
        Graph.vocab.applyReview(card.copy(id = cardId, due = 10_000, reps = 1), ReviewLog(cardId = cardId, reviewedAt = 5, rating = Rating.GOOD, typed = "world", elapsedMs = 100, hintUsed = false, typo = false))
        assertTrue(db.cardsVersion.value > v)
        assertEquals(1, ReviewRepo.reviewCount(cardId))
        assertTrue(ReviewRepo.hasLogSince(cardId, "quiz", 0))
        assertEquals(10_000L, ReviewRepo.nextDueAfter(1))
        assertNull(ReviewRepo.nextDueAfter(20_000))
        assertEquals(1, ReviewRepo.dueBetween(0, 10_000))

        // 기사를 지우면 트리거가 분석을 지우고 카드는 남는다(안드로이드와 같은 스키마).
        db.exec("DELETE FROM articles WHERE id=?", id)
        assertEquals(0, Graph.analysis.annotations(doc).size)
        assertNull(Graph.vocab.get(cardId)!!.articleId)
        db.close()
    }

    @Test fun transactionRollsBackAll() {
        val db = open()
        runCatching {
            db.transaction {
                Graph.articles.insert(Article(url = "https://x/b", sourceId = "web", title = "B"), listOf("p"))
                db.transaction { error("안쪽 실패") }
            }
        }
        assertNull(Graph.articles.findByUrl("https://x/b"))
        db.close()
    }

    @Test fun books() {
        val db = open()
        val id = Graph.books.ensureBook("alice", "se", "Alice", "Carroll", 1)
        val ch = Graph.books.addOutline(id, listOf("Part"), listOf(io.github.manig235.gloss.books.BookStore.OutlineChapter("One", 0, 2, 10))).single()
        Graph.books.fillChapter(ch, listOf(io.github.manig235.gloss.books.NewParagraph("Down the rabbit hole."), io.github.manig235.gloss.books.NewParagraph("Curiouser.")))
        assertTrue(Graph.books.chapters(id).single().ready)
        Graph.books.markRead(listOf(ch.id))
        assertTrue(Graph.books.chapters(id).single().read)
        Graph.books.setState(id, BookState.READY, 1f)
        assertEquals(1f, Graph.books.get(id)!!.progress)
        db.close()
    }

    @Test fun reopenKeepsDataAndMigratesOldFiles() {
        val file = File(tmp.root, "old.db")
        // v1 데이터베이스(안드로이드 첫 버전과 같은 SQL)를 만들어 두고 열면 최신으로 올라가야 한다.
        DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}").use { c ->
            c.createStatement().use { st ->
                GlossSchema.V1.forEach { st.execute(it) }
                st.execute("INSERT INTO articles (id, url, source_id, title, fetched_at) VALUES (5, 'https://x/a', 'web', 'A', 1)")
                st.execute("PRAGMA user_version = 1")
            }
        }
        val db = open(file)
        assertEquals("A", Graph.articles.get(5)!!.title)
        assertEquals(GlossSchema.VERSION, db.query("PRAGMA user_version") { it.int(0) }.single())
        db.close()
        val again = open(file)
        assertEquals("A", Graph.articles.get(5)!!.title)
        again.close()
    }

    @Test fun settingsPersist() {
        val f = File(tmp.root, "s.json")
        GlossSettings(FilePrefs(f)).apply { model = "gpt-x"; homeTab = 1; selectedSources = setOf("bbc", "nyt") }
        val again = GlossSettings(FilePrefs(f))
        assertEquals("gpt-x", again.model)
        assertEquals(1, again.homeTab)
        assertEquals(setOf("bbc", "nyt"), again.selectedSources)
        again.model = null
        assertNull(GlossSettings(FilePrefs(f)).model)
    }
}
