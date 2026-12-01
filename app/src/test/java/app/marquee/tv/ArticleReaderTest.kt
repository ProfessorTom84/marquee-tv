package app.marquee.tv

import app.marquee.tv.news.Article
import app.marquee.tv.news.ArticleReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Made-up pages shaped like real news sites. */
class ArticleReaderTest {
    @Test fun broadcastTranscriptsAreNotArticles() {
        val said = "the economy added jobs last month and the unemployment rate held steady, which surprised most forecasters who follow it closely and had expected hiring to slow down after a weak autumn."
        fun page(body: String, image: String = "/img/hero.jpg") = """<html><head><meta property="og:image" content="$image"></head><body><div class="storytext">$body</div></body></html>"""
        val interview = page("<p>STEVE INSKEEP, HOST: So $said</p><p>SCOTT HORSLEY, BYLINE: Well, $said</p><p>INSKEEP: And $said</p><p>HORSLEY: Right, $said</p>")
        assertNull(ArticleReader.extract(interview, "https://www.npr.org/2026/12/01/nx-s1-1/jobs"))
        val withClip = page("<p>First, $said</p><p>(SOUNDBITE OF ARCHIVED RECORDING)</p><p>Second, $said</p><p>Third, $said</p><p>Fourth, $said</p><p>Fifth, $said</p>")
        assertNull(ArticleReader.extract(withClip, "https://www.npr.org/2026/12/01/nx-s1-2/jobs"))
        // A written article that quotes people, or names an agency in capitals, is still an article.
        val written = page("<p>NASA: the agency said $said</p><p>“We expected less,” one economist said, and $said</p><p>Third, $said</p><p>Fourth, $said</p>",
            image = "https://media.npr.org/include/images/facebook-default-wide-s1400-c100.jpg")
        val a = ArticleReader.extract(written, "https://www.npr.org/2026/12/01/nx-s1-3/jobs")!!
        assertEquals(4, a.blocks.size)
        // A picture's address with a character a strict reading rejects is still used (Gothamist).
        val gothamist = page("<p>First, $said</p><p>Second, $said</p><p>Third, $said</p><p>Fourth, $said</p>", image = "https://api-prod.gothamist.com/images/330684/fill-1200x650|format-webp|webpquality-85/")
        assertEquals("https://api-prod.gothamist.com/images/330684/fill-1200x650%7Cformat-webp%7Cwebpquality-85/", ArticleReader.extract(gothamist, "https://gothamist.com/news/x")!!.heroImage)
        // The outlet's own logo is not the story's picture.
        assertNull(a.heroImage)
        assertTrue(ArticleReader.isStandInImage("https://example.org/assets/logo-share.png") && !ArticleReader.isStandInImage("https://npr.brightspotcdn.com/ab/cd/photo.jpg"))
    }

    private val long = "This is a sentence long enough to count as part of the story itself, not a caption. " +
        "It carries on for a while so that four of them add up to a proper article rather than a teaser."

    private fun paras(a: Article) = a.blocks.filter { it.kind == Article.Kind.PARA }.map { it.text }

    @Test fun keepsTheStoryAndDropsTheRest() {
        val html = """<html><head><title>T</title>
            <meta property="og:title" content="A big thing happened">
            <meta property="og:site_name" content="Example News">
            <meta property="og:image" content="/img/hero.jpg">
            <meta name="author" content="By — Jane Doe">
            <meta property="article:published_time" content="2026-11-12T10:00:00Z"></head>
            <body><nav><p>$long (menu)</p></nav>
            <div class="story">
              <p>First: $long</p>
              <p>WATCH: Another story you might like, with a long enough title here</p>
              <figure><img src="/img/inline.jpg" width="1200" height="800"><figcaption>Rescue crews at the scene</figcaption></figure>
              <h2>What happens next</h2>
              <p>Second: $long</p>
              <img src="/img/logo.png">
              <p>Advertisement</p>
              <p>Stand with free and independent journalism. Join today and support the newsroom.</p>
              <p>Third: $long</p>
              <p>Fourth: $long</p>
            </div>
            <aside><p>$long (sidebar)</p></aside><footer><p>Copyright 2026 Example News. All rights reserved worldwide.</p></footer>
            </body></html>"""
        val a = ArticleReader.extract(html, "https://example.com/news/story")!!
        assertEquals("A big thing happened", a.title)
        assertEquals("Example News", a.site)
        assertEquals("Jane Doe", a.byline)
        assertEquals("https://example.com/img/hero.jpg", a.heroImage)
        assertEquals(4, paras(a).size)
        assertTrue(paras(a).all { it.contains("long enough to count") })
        assertFalse(paras(a).any { it.contains("menu") || it.contains("sidebar") || it.startsWith("WATCH") || it.startsWith("Stand with") })
        assertEquals(Article.Block.heading("What happens next"), a.blocks.first { it.kind == Article.Kind.HEADING })
        val img = a.blocks.single { it.kind == Article.Kind.IMAGE }
        assertEquals("https://example.com/img/inline.jpg", img.url)
        assertEquals("Rescue crews at the scene", img.text)
    }

    @Test fun fallsBackToStructuredData() {
        val body = (1..5).joinToString("\\n") { "Paragraph $it of the story, which is long enough to keep around, and then keeps going so that the whole thing reads like an article and not a caption under a video." }
        val ld = """<html><head><meta property="og:title" content="Scripted page">
            <script type="application/ld+json">[{"@type":"NewsArticle","articleBody":"$body"}]</script></head>
            <body><div id="app"></div></body></html>"""
        assertEquals(5, paras(ArticleReader.extract(ld, "https://example.com/s")!!).size)
    }

    /** "Only stories that open on the TV": teasers above a paywall and video pages don't count as readable. */
    @Test fun teasersAndVideoPagesAreNotStories() {
        assertNull(ArticleReader.extract("<html><body><p>Too short.</p></body></html>", "https://example.com/x"))
        val teaser = "<html><body><div><p>$long</p><p>$long</p><p>Subscribe to keep reading this story.</p></div></body></html>"
        assertNull(ArticleReader.extract(teaser, "https://example.com/paywalled"))
    }

    @Test fun bylines() {
        assertEquals("Associated Press", ArticleReader.cleanByline("By — Associated Press Associated Press"))
        assertEquals("Jane Doe and John Roe", ArticleReader.cleanByline("By: Jane Doe and John Roe"))
    }
}
