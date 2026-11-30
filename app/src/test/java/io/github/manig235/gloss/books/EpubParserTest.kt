package io.github.manig235.gloss.books

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.kxml2.io.KXmlParser
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Standard Ebooks 모양의 작은 EPUB을 테스트 안에서 만들어 파싱해 본다. */
class EpubParserTest {

    private fun xhtml(body: String, bodyType: String = "bodymatter z3998:fiction") = """<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" epub:prefix="z3998: http://www.daisy.org/z3998/2012/vocab/structure/, se: https://standardebooks.org/vocab/1.0" xml:lang="en-GB">
	<head>
		<title>Test</title>
		<link href="../css/core.css" rel="stylesheet" type="text/css"/>
	</head>
	<body epub:type="$bodyType">
$body
	</body>
</html>"""

    private val container = """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
	<rootfiles><rootfile full-path="epub/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>"""

    private fun opf(items: List<String>) = """<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" dir="ltr" prefix="se: https://standardebooks.org/vocab/1.0" unique-identifier="uid" version="3.0" xml:lang="en-US">
	<metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
		<dc:title id="title">Tiny Tales</dc:title>
		<dc:creator id="author">A. Writer</dc:creator>
	</metadata>
	<manifest>
		<item href="toc.xhtml" id="toc.xhtml" media-type="application/xhtml+xml" properties="nav"/>
${items.joinToString("\n") { """		<item href="text/$it.xhtml" id="$it.xhtml" media-type="application/xhtml+xml"/>""" }}
	</manifest>
	<spine>
${items.joinToString("\n") { """		<itemref idref="$it.xhtml"/>""" }}
	</spine>
</package>"""

    private fun nav(lis: String) = """<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="en-GB">
	<head><title>Table of Contents</title></head>
	<body epub:type="frontmatter">
		<nav id="toc" role="doc-toc" epub:type="toc">
			<h2 epub:type="title">Table of Contents</h2>
			<ol>
$lis
			</ol>
		</nav>
		<nav id="landmarks" epub:type="landmarks">
			<ol><li><a href="text/colophon.xhtml" epub:type="colophon">Colophon</a></li></ol>
		</nav>
	</body>
</html>"""

    private val frontBack = mapOf(
        "titlepage" to xhtml("""<section id="titlepage" epub:type="titlepage"><h1 epub:type="title">Tiny Tales</h1><p>By A. Writer.</p></section>""", "frontmatter"),
        "imprint" to xhtml("""<section id="imprint" epub:type="imprint"><header><h2 epub:type="title">Imprint</h2></header><p>This ebook is the product of many hours.</p></section>""", "frontmatter"),
        "colophon" to xhtml("""<section id="colophon" epub:type="colophon"><p>Tiny Tales was published in 1900.</p></section>""", "backmatter"),
        "uncopyright" to xhtml("""<section id="uncopyright" epub:type="copyright-page"><p>May you do good.</p></section>""", "backmatter"),
        "endnotes" to xhtml("""<section id="endnotes" epub:type="endnotes"><ol><li id="note-1" epub:type="endnote"><p>A note.</p></li></ol></section>""", "backmatter"),
    )

    private fun zip(files: Map<String, String>): File {
        val f = File.createTempFile("tiny", ".epub")
        f.deleteOnExit()
        ZipOutputStream(f.outputStream()).use { z ->
            for ((name, text) in files) {
                z.putNextEntry(ZipEntry(name))
                z.write(text.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }
        }
        return f
    }

    private fun parse(files: Map<String, String>): ParsedBook = ZipFile(zip(files)).use { zf ->
        EpubParser { KXmlParser() }.parse { name -> zf.getEntry(name)?.let { e -> zf.getInputStream(e).use { it.readBytes() } } }
    }

    private fun epub(spine: List<String>, texts: Map<String, String>, toc: String): Map<String, String> = buildMap {
        put("mimetype", "application/epub+zip")
        put("META-INF/container.xml", container)
        put("epub/content.opf", opf(spine))
        put("epub/toc.xhtml", nav(toc))
        for (s in spine) put("epub/text/$s.xhtml", texts[s] ?: frontBack.getValue(s))
    }

    @Test fun collection_storiesBecomeParts_andFrontBackMatterIsSkipped() {
        val texts = mapOf(
            "story-a" to xhtml("""
		<article id="story-a" epub:type="se:short-story">
			<h2 epub:type="title">Story A</h2>
			<p>It was a dark night.<a href="endnotes.xhtml#note-1" id="noteref-1" epub:type="noteref">1</a> The wind
			blew hard.</p>
			<p>“Mr.&#160;Smith,” she said—and left.</p>
		</article>"""),
            "story-b" to xhtml("""
		<article id="story-b" epub:type="se:short-story">
			<h2 epub:type="title">Story B</h2>
			<section id="story-b-1" epub:type="chapter">
				<h3 epub:type="ordinal z3998:roman">I</h3>
				<p>First part.</p>
			</section>
			<section id="story-b-2" epub:type="chapter">
				<h3 epub:type="ordinal z3998:roman">II</h3>
				<p>Second part.</p>
				<blockquote epub:type="z3998:poem"><p><span>Twinkle, twinkle,</span><br/><span class="i1">little star.</span></p></blockquote>
			</section>
		</article>"""),
        )
        val spine = listOf("titlepage", "imprint", "story-a", "story-b", "endnotes", "colophon", "uncopyright")
        val toc = """
				<li><a href="text/titlepage.xhtml">Titlepage</a></li>
				<li><a href="text/imprint.xhtml">Imprint</a></li>
				<li><a href="text/story-a.xhtml">Story A</a></li>
				<li><a href="text/story-b.xhtml">Story B</a>
					<ol>
						<li><a href="text/story-b.xhtml#story-b-1"><span epub:type="z3998:roman">I</span></a></li>
						<li><a href="text/story-b.xhtml#story-b-2"><span epub:type="z3998:roman">II</span></a></li>
					</ol>
				</li>
				<li><a href="text/endnotes.xhtml">Endnotes</a></li>
				<li><a href="text/colophon.xhtml">Colophon</a></li>
				<li><a href="text/uncopyright.xhtml">Uncopyright</a></li>"""
        val book = parse(epub(spine, texts, toc))

        assertEquals("Tiny Tales", book.title)
        assertEquals("A. Writer", book.author)
        assertEquals(listOf("Story A", "Story B"), book.parts)
        assertEquals(listOf("Story A" to 0, "I" to 1, "II" to 1), book.chapters.map { it.title to it.partIndex })
        val a = book.chapters[0].paragraphs
        // 주석 번호는 빠지고, 원문 줄바꿈은 공백, 줄바꿈 없는 공백은 보통 공백.
        assertEquals(listOf("It was a dark night. The wind blew hard.", "“Mr. Smith,” she said—and left."), a)
        assertEquals(listOf("Second part.", "Twinkle, twinkle,\nlittle star."), book.chapters[2].paragraphs)
        val all = book.chapters.flatMap { it.paragraphs }.joinToString(" ")
        assertFalse("표제지·판권·콜로폰·주석은 빼야 한다: $all", listOf("By A. Writer", "many hours", "published in 1900", "May you", "A note").any { it in all })
    }

    @Test fun novel_chaptersWithoutParts_andPartFilesGroupChapters() {
        val texts = mapOf(
            "chapter-1" to xhtml("""<section id="chapter-1" epub:type="chapter"><hgroup><h2 epub:type="ordinal">I</h2><p epub:type="title">Down</p></hgroup><p>One.</p><p>Two.</p></section>"""),
            "chapter-2" to xhtml("""<section id="chapter-2" epub:type="chapter"><h2>II</h2><p>Three.</p></section>"""),
            "book-2" to xhtml("""<section id="book-2" epub:type="part"><h2>Book II</h2></section>"""),
            "chapter-3" to xhtml("""<section id="chapter-3" epub:type="chapter"><h2>III</h2><p>Four.</p></section>"""),
        )
        val spine = listOf("titlepage", "chapter-1", "chapter-2", "book-2", "chapter-3", "colophon")
        val toc = """
				<li><a href="text/titlepage.xhtml">Titlepage</a></li>
				<li><a href="text/chapter-1.xhtml">I: Down</a></li>
				<li><a href="text/chapter-2.xhtml">II</a></li>
				<li><a href="text/book-2.xhtml">Book II</a>
					<ol><li><a href="text/chapter-3.xhtml">III</a></li></ol>
				</li>
				<li><a href="text/colophon.xhtml">Colophon</a></li>"""
        val book = parse(epub(spine, texts, toc))
        assertEquals(listOf("Book II"), book.parts)
        assertEquals(listOf(Triple("I: Down", null, listOf("One.", "Two.")), Triple("II", null, listOf("Three.")), Triple("III", 0, listOf("Four."))),
            book.chapters.map { Triple(it.title, it.partIndex, it.paragraphs) })
        assertEquals(4, book.wordCount)
    }

    @Test fun noNav_fallsBackToSpineFiles() {
        val files = epub(listOf("titlepage", "chapter-1"), mapOf("chapter-1" to xhtml("""<section epub:type="chapter"><p>Only.</p></section>""")), "").toMutableMap()
        files["epub/content.opf"] = files.getValue("epub/content.opf").replace(""" properties="nav"""", "")
        val book = parse(files)
        assertEquals(1, book.chapters.size)
        assertEquals(listOf("Only."), book.chapters[0].paragraphs)
        assertNull(book.chapters[0].partIndex)
    }

    @Test fun resolve_handlesRelativeAndEncodedPaths() {
        assertEquals("epub/text/a b.xhtml", EpubParser.resolve("epub/", "text/a%20b.xhtml"))
        assertEquals("epub/text/x.xhtml", EpubParser.resolve("epub/css/", "../text/x.xhtml"))
        assertTrue(EpubParser.dirOf("epub/content.opf") == "epub/")
    }
}
