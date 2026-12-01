package app.marquee.tv

import app.marquee.tv.data.Settings
import app.marquee.tv.news.Headline
import app.marquee.tv.news.NewsBuilder
import app.marquee.tv.news.NewsCategory
import app.marquee.tv.news.NewsFeeds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class NewsTest {
    @Test fun feedItemsWithOutletsDatesAndPictures() {
        val xml = """<rss><channel><title>Top stories</title>
            <item><title>Big storm heads east - CNBC</title><link>https://example.com/a</link>
            <pubDate>Thu, 12 Nov 2026 14:12:00 GMT</pubDate><source url="https://www.cnbc.com">CNBC</source>
            <media:thumbnail width="240" height="135" url="https://img.example.com/a.jpg?w=1&amp;h=2"/></item>
            <item><title>Tom &amp; Jerry&#39;s &quot;return&quot;</title><link>https://x</link>
            <media:content url="https://v.example.com/clip.mp4" medium="video"/><enclosure url="https://img.example.com/b.jpg" type="image/jpeg" length="1"/></item>
            </channel></rss>"""
        val h = NewsFeeds.parse(xml, "Top stories")
        assertEquals(2, h.size)
        assertEquals("Big storm heads east", h[0].title)
        assertEquals("CNBC", h[0].source)
        assertEquals(Instant.parse("2026-11-12T14:12:00Z"), h[0].published)
        assertEquals("https://img.example.com/a.jpg?w=1&h=2", h[0].image)
        assertEquals("Tom & Jerry's \"return\"", h[1].title)
        assertEquals("Top stories", h[1].source)
        assertEquals("https://img.example.com/b.jpg", h[1].image) // the video is skipped
    }

    @Test fun cdataEntitiesAndOffsetDates() {
        val bbc = """<item><title><![CDATA[Why the UK economy is resilient]]></title>
            <link>https://www.bbc.co.uk/news/articles/c1?at_medium=RSS&amp;at_campaign=rss</link><pubDate>Thu, 12 Nov 2026 13:27:09 GMT</pubDate></item>"""
        val b = NewsFeeds.parse(bbc, "BBC News").single()
        assertEquals("Why the UK economy is resilient", b.title)
        assertEquals("https://www.bbc.co.uk/news/articles/c1?at_medium=RSS&at_campaign=rss", b.link)
        val other = """<item><title>Indonesia&apos;s VP resigns</title><link>https://example.org/a</link><pubDate>Thu, 12 Nov 2026 09:22:50 -0500</pubDate></item>"""
        val n = NewsFeeds.parse(other, "X").single()
        assertEquals("Indonesia's VP resigns", n.title)
        assertEquals(Instant.parse("2026-11-12T14:22:50Z"), n.published)
        assertNull(n.image)
    }

    @Test fun searchFeedLinksBecomeTheStorysOwnAddress() {
        val xml = """<item><title>Hochul signs new laws</title>
            <link>http://www.bing.com/news/apiclick.aspx?ref=FexRss&amp;aid=&amp;tid=1&amp;url=https%3a%2f%2fwww.newsday.com%2fnews%2fregion-state%2fveterans-abc&amp;c=123&amp;mkt=en-us</link>
            <News:Source>Newsday</News:Source><News:Image>http://www.bing.com/th?id=X&amp;pid=News</News:Image>
            <pubDate>Thu, 12 Nov 2026 10:00:00 GMT</pubDate></item>"""
        val h = NewsFeeds.parse(xml, "State news").single()
        assertEquals("https://www.newsday.com/news/region-state/veterans-abc", h.link)
        assertEquals("Newsday", h.source)
        assertEquals("http://www.bing.com/th?id=X&pid=News", h.image)
        assertEquals("https://example.com/plain", NewsFeeds.unwrap("https://example.com/plain"))
    }

    @Test fun feedsForWhereYouLive() {
        val brooklyn = Settings(cityName = "Brooklyn", latitude = 40.65, longitude = -73.95)
        val local = NewsFeeds.feedsFor(NewsCategory.LOCAL, brooklyn, "New York")
        // Around New York, WNYC's newsroom (Gothamist) leads the local row.
        assertEquals("WNYC / Gothamist" to "https://gothamist.com/feed", local[0])
        assertEquals("CBS New York", local[1].first)
        assertTrue(local[1].second.contains("/newyork/latest/rss/local-news"))
        assertTrue(local[2].second.contains("q=Brooklyn+New+York"))
        assertTrue(NewsFeeds.feedsFor(NewsCategory.LOCAL, Settings(cityName = "Chicago", latitude = 41.88, longitude = -87.63), "Illinois").none { it.first.startsWith("WNYC") })
        assertTrue(NewsFeeds.feedsFor(NewsCategory.STATE, brooklyn, "New York").all { it.second.contains("%22New+York%22") })
        // No newsroom nearby: just the search. No city: no local or state news at all.
        val boise = Settings(cityName = "Boise", latitude = 43.62, longitude = -116.2)
        assertEquals(1, NewsFeeds.feedsFor(NewsCategory.LOCAL, boise, "Idaho").size)
        assertTrue(NewsFeeds.feedsFor(NewsCategory.LOCAL, Settings(), "").isEmpty())
        assertTrue(NewsFeeds.feedsFor(NewsCategory.STATE, Settings(), "").isEmpty())
        assertEquals("CBS Bay Area", NewsFeeds.nearestStation(37.34, -121.89)?.name) // San Jose
        assertNull(NewsFeeds.nearestStation(Double.NaN, Double.NaN))
        NewsCategory.entries.filter { it != NewsCategory.LOCAL && it != NewsCategory.STATE }
            .forEach { assertTrue(it.name, NewsFeeds.feedsFor(it, brooklyn, "New York").size >= 3) }
        // The economy has its own row, led by public radio's economics desks.
        assertEquals(listOf("Marketplace", "NPR", "PBS NewsHour", "CNN"), NewsFeeds.feedsFor(NewsCategory.ECONOMY, brooklyn, "New York").map { it.first }.distinct())
        // Public media leads every national row, and nothing is asked of Fox or the BBC.
        NewsFeeds.national("US").forEach { (cat, feeds) ->
            assertTrue(cat.name, feeds.first().first in setOf("NPR", "Marketplace"))
            feeds.forEach { (name, url) -> assertTrue(url, !NewsFeeds.isUnwanted(name, url)) }
        }
    }

    @Test fun theTimesComesAsHeadlinesWithSummaries() {
        // Only with its key, and then third in each row, after the first two public-media outlets.
        assertTrue(NewsFeeds.national("US").values.flatten().none { NewsFeeds.isNyt(it.second) })
        val withKey = NewsFeeds.national("US", "k1")
        NewsCategory.entries.filter { it != NewsCategory.LOCAL && it != NewsCategory.STATE }.forEach { assertEquals(it.name, NewsFeeds.NYT, withKey[it]!![2].first) }
        assertEquals("https://api.nytimes.com/svc/topstories/v2/technology.json?api-key=k1", withKey[NewsCategory.TECH]!![2].second)
        assertTrue(withKey[NewsCategory.ECONOMY]!!.any { it.second == "https://api.nytimes.com/svc/topstories/v2/business.json?api-key=k1#only=/economy/" })

        val list = NewsFeeds.parseNyt("""{"status":"OK","results":[
            {"section":"us","title":"A Storm Reaches the Coast","abstract":"Heavy rain is expected through Tuesday.","url":"https://www.nytimes.com/2026/11/30/us/storm.html",
             "byline":"By Jane Doe","published_date":"2026-11-30T16:49:17-05:00",
             "multimedia":[{"url":"https://static01.nyt.com/s.jpg","width":150},{"url":"https://static01.nyt.com/l.jpg","width":2048}]},
            {"title":"No summary","abstract":"","url":"https://www.nytimes.com/2026/11/30/us/x.html","multimedia":null},
            {"title":"Somewhere else","abstract":"x","url":"https://example.com/x"}]}""")
        assertEquals(1, list.size)
        val h = list[0]
        assertEquals(listOf("A Storm Reaches the Coast", NewsFeeds.NYT, "Jane Doe", "https://static01.nyt.com/l.jpg"), listOf(h.title, h.source, h.byline, h.image))
        assertEquals(Instant.parse("2026-11-30T21:49:17Z"), h.published)
        // What opens on the TV is the Times' summary and where the rest is: nothing taken from the story's page.
        val a = NewsFeeds.preview(h)
        assertEquals("Heavy rain is expected through Tuesday.", a.blocks[0].text)
        assertTrue(a.blocks[1].text.contains("Press OK to open the story's own page at nytimes.com"))
        assertTrue(NewsFeeds.isSummaryOnly(h.link) && !NewsFeeds.isSummaryOnly("https://www.npr.org/x"))
        assertEquals(2, a.blocks.size)
    }

    @Test fun marketplaceStoriesComeFromItsProgrammesNotes() {
        val feed = """<rss><channel><item><title>Bitcoin plunges to four-year low</title><link>https://www.marketplace.org/episode/2026/11/30/bitcoin-plunges</link>
            <description><![CDATA[<p>Plus:</p><ul>
              <li><a href="https://www.marketplace.org/story/2026/11/30/why-the-job-hunt-feels-painful" class="default">Why the job hunt feels particularly painful for Gen Z</a></li>
              <li><a href="https://www.marketplace.org/story/2026/10/09/cleanup-of-beaches#americas-dirtiest" class="default">America&#8217;s dirtiest beaches are the toughest to reach</a></li>
              <li><a href="https://www.marketplace.org/story/2026/11/30/why-the-job-hunt-feels-painful">The same story again, linked twice</a></li>
              <li><a href="https://www.marketplace.org/episode/2026/11/29/another-episode">An episode, which is audio and not a story</a></li>
              <li><a href="https://www.marketplace.org/story/2026/11/30/x">Listen</a></li>
            </ul>]]></description><pubDate>Mon, 30 Nov 2026 23:35:00 +0000</pubDate></item></channel></rss>"""
        val out = NewsFeeds.parseLinkedStories(feed, "Marketplace", "https://www.marketplace.org/story/")
        assertEquals(listOf("Why the job hunt feels particularly painful for Gen Z", "America’s dirtiest beaches are the toughest to reach"), out.map { it.title })
        assertEquals("https://www.marketplace.org/story/2026/10/09/cleanup-of-beaches", out[1].link)
        // Dated by its own address, so an old story an episode points back at stays old.
        assertEquals(Instant.parse("2026-10-09T17:00:00Z"), out[1].published)
        assertTrue(out.all { NewsFeeds.isStoryLink(it.link) })
    }

    @Test fun anOutletThatRefusesTheReaderIsListedToOpenOnItsOwnPage() {
        assertTrue("Marketplace" in NewsFeeds.opensOnItsOwnPage)
        val lines = "Hiring has been slow for two years, but new figures suggest employers are starting to add staff again."
        val a = NewsFeeds.linkOut(Headline("Is the labor market changing?", "Marketplace", "https://www.marketplace.org/story/2026/11/30/x", null, "https://img/x.jpg", blurb = lines))
        // The search's opening lines and where the story is; flagged so OK opens the page; nothing from the page itself.
        assertEquals(listOf(lines, "Marketplace's site doesn't let Marquee read its stories on the TV. Press OK to open this one on its own page."), a.blocks.map { it.text })
        assertTrue(a.preview && NewsFeeds.isSummaryOnly(a.url, a) && !NewsFeeds.isSummaryOnly("https://www.npr.org/x", null))
        assertEquals(1, NewsFeeds.linkOut(Headline("A headline with nothing else", "Marketplace", "https://www.marketplace.org/story/2026/11/30/y", null)).blocks.size)
        // What the phone setup page says about it.
        val r = NewsBuilder.FeedReport(NewsCategory.ECONOMY, "Marketplace", 290, "", shown = 3, pagesRefused = 403)
        assertTrue(r.line, r.line.contains("3 shown as headlines that open on its own page") && r.line.contains("HTTP 403"))
        assertTrue(NewsBuilder.FeedReport(NewsCategory.TECH, "Some Site", 20, "", 0, 403).line.contains("none shown: its story pages turn Marquee away (HTTP 403)"))
    }

    @Test fun foxAndTheBbcAreNeverShown() {
        // By the outlet's name (as a search gives it) or by the story's address, national or local station.
        listOf(
            "Fox News" to "https://www.foxnews.com/politics/x", "FOX 5 New York" to "https://www.fox5ny.com/news/x", "Local news" to "https://www.foxbusiness.com/markets/x",
            "KTVU FOX 2" to "https://www.ktvu.com/news/x", "BBC" to "https://www.bbc.com/news/articles/x", "Local news" to "https://www.bbc.co.uk/news/x",
            "State news" to "https://feeds.bbci.co.uk/news/x",
        ).forEach { (source, link) -> assertTrue("$source $link", NewsFeeds.isUnwanted(source, link)) }
        listOf(
            "NPR" to "https://www.npr.org/2026/11/30/x", "CNN" to "https://www.cnn.com/2026/11/30/us/x", "The Guardian" to "https://www.theguardian.com/us-news/x",
            "Foxborough Reporter" to "https://www.thesunchronicle.com/foxboro_reporter/x", "CBS News" to "https://www.cbsnews.com/news/fox-river-flooding/",
        ).forEach { (source, link) -> assertTrue("$source $link", !NewsFeeds.isUnwanted(source, link)) }
    }

    @Test fun aRowDrawsOnEveryOutletInTurn() {
        fun h(t: String, min: Long, link: String) = Headline(t, "S", link, Instant.parse("2026-11-12T12:00:00Z").plusSeconds(min * 60))
        val busy = listOf(h("wire 1", 50, "https://a/1"), h("wire 2", 51, "https://a/2"), h("wire 3", 52, "https://a/3"))
        val publicRadio = listOf(h("radio old", 1, "https://b/1"), h("radio new", 9, "https://b/2"))
        // The outlet listed first leads; each gives its newest before anyone gives a second; a repeated link is dropped.
        val out = NewsFeeds.blend(listOf(publicRadio, busy, listOf(h("same link", 5, "https://a/3"))), 10)
        assertEquals(listOf("radio new", "wire 3", "radio old", "wire 2", "wire 1"), out.map { it.title })
        assertEquals(2, NewsFeeds.blend(listOf(publicRadio, busy), 2).size)
        // An outlet given two turns takes two to the others' one.
        assertEquals(listOf("wire 3", "wire 2", "radio new", "wire 1", "radio old"), NewsFeeds.blend(listOf(busy, publicRadio), 10, listOf(2, 1)).map { it.title })
    }

    @Test fun outletsThatPublishLittleStayCurrentLongerAndGetMoreRoom() {
        val now = Instant.parse("2026-12-01T15:00:00Z")
        fun h(source: String, t: String, hoursAgo: Long, image: String? = null, blurb: String = "") =
            Headline(t, source, "https://example.com/$t", now.minusSeconds(hoursAgo * 3600), image, blurb = blurb)
        // Two days old: still current from Marketplace, old news from a wire service; nothing is current after three days.
        val (current, older) = NewsFeeds.byAge(listOf(h("Marketplace", "a", 50), h("NBC News", "b", 50), h("Marketplace", "c", 80), h("NBC News", "d", 3)), now)
        assertEquals(listOf("a", "d"), current.map { it.title })
        assertEquals(listOf("b", "c"), older.map { it.title })
        assertEquals(listOf(2, 1), listOf(NewsFeeds.turns("Marketplace"), NewsFeeds.turns("NPR")))
        // The same story found by a programme's notes (headline only) and by a search (picture and opening lines): once, with its picture.
        val one = NewsFeeds.oneOutlet(listOf(listOf(h("Marketplace", "x", 5)), listOf(h("Marketplace", "x", 6, "https://img/x.jpg", "Opening lines"), h("Marketplace", "y", 7))))
        assertEquals(listOf("x" to "https://img/x.jpg", "y" to null), one.map { it.title to it.image })
        // A story is only shown with a picture: the article's, else the feed's, never the outlet's logo; "y" has none, so it isn't shown.
        fun art(hero: String?, vararg blocks: app.marquee.tv.news.Article.Block) = app.marquee.tv.news.Article("t", "s", "", "", hero, blocks.toList(), "u")
        assertNull(NewsFeeds.picture(NewsFeeds.linkOut(one[1]), one[1]))
        assertEquals("https://img/x.jpg", NewsFeeds.picture(NewsFeeds.linkOut(one[0]), one[0]))
        assertEquals("https://img/in.jpg", NewsFeeds.picture(art("https://media.npr.org/include/images/facebook-default-wide.jpg", app.marquee.tv.news.Article.Block.image("https://img/in.jpg")), one[1]))
        assertNull(NewsFeeds.picture(art("https://example.org/assets/logo-share.png"), one[1]))
    }

    @Test fun oneStoryPerTopic() {
        fun same(a: String, b: String, places: Set<String> = emptySet()) = NewsFeeds.sameTopic(NewsFeeds.topic(a, places), NewsFeeds.topic(b, places))
        // The same person in the news all day.
        val huang = listOf(
            "Jensen Huang agrees to testify before Congress", "Five ways Jensen Huang’s ouster from Nvidia could damage the AI industry",
            "Trump floats Apple chairman Tim Cook as Jensen Huang's successor", "The rise and fall of Jensen Huang - how the tech superstar became mired in scandal",
            "Nvidia's board preparing to oust CEO Jensen Huang, sources say",
        )
        huang.drop(1).forEach { assertTrue(it, same(huang[0], it)) }
        // One event, many angles.
        val places = NewsFeeds.placeWords("Brooklyn", "New York")
        assertTrue(same("Death toll from building collapse in NYC climbs as site excavation begins", "Brooklyn community shaken after \"catastrophic\" building collapse", places))
        // Two outlets, different wording.
        assertTrue(same("1 killed, 4 injured in shooting in D.C.'s Logan Circle neighborhood", "Suspected gunman shoots 5 people in D.C., killing 1, before dying by suicide"))
        assertTrue(same("Historic SS United States sinks off Florida's coast", "Famed ship SS United States deliberately sunk off Florida coast to become a reef"))
        // Different stories stay, even when they share a company, a place or an everyday word.
        assertTrue(!same("Whoop just launched a social network", "Norwest pushes deeper into AI with new \$4B fund"))
        assertTrue(!same("Sharp swings for Nvidia and oil prices weigh on Wall Street", "Company under scrutiny for ties to Nvidia and China"))
        assertTrue(!same("Death toll from building collapse in NYC climbs", "1 dead, 1 missing and 6 injured after scaffolding collapses on Loop Parkway", places))
        assertTrue(!same("New York veterans get enhanced support under new laws", "New York students will still take Regents exams", places))
        assertTrue(!same("Trump administration announces new tariffs", "Trump administration sued over housing rule"))
    }

    @Test fun onlyPagesThatAreStories() {
        assertTrue(NewsFeeds.isStoryLink("https://www.cbsnews.com/newyork/news/building-collapse-nyc/"))
        listOf(
            "https://www.cbsnews.com/video/bolton-reacts/", "https://www.cbsnews.com/newyork/live-updates/collapse/",
            "https://www.nbcnews.com/select/shopping/brands-rcna1", "https://www.npr.org/transcripts/nx-s1-5555", "https://www.pbs.org/newshour/show/the-week-in-politics",
            "https://www.marketplace.org/episode/2026/12/01/jobs-day", "https://www.cnn.com/2026/11/11/us/live-news/collapse", "ftp://x",
        ).forEach { assertTrue(it, !NewsFeeds.isStoryLink(it)) }
    }

    @Test fun lastDayComesFirstAndOlderOnlyTopsUp() {
        val now = Instant.parse("2026-11-12T15:00:00Z")
        fun h(t: String, hoursAgo: Long?) = Headline(t, "S", "https://example.com/$t", hoursAgo?.let { now.minusSeconds(it * 3600) })
        val (today, older) = NewsFeeds.byAge(listOf(h("a", 1), h("b", 23), h("c", 25), h("d", 70), h("undated", null)), now)
        assertEquals(listOf("a", "b"), today.map { it.title })
        assertEquals(listOf("c", "d", "undated"), older.map { it.title })
        assertEquals(24L, NewsFeeds.RECENT_HOURS)
    }

    @Test fun times() {
        val now = Instant.parse("2026-11-12T15:00:00Z")
        assertEquals("12 min ago", NewsFeeds.ago(Instant.parse("2026-11-12T14:48:00Z"), now))
        assertEquals("3 h ago", NewsFeeds.ago(Instant.parse("2026-11-12T12:00:00Z"), now))
        assertEquals("", NewsFeeds.ago(null, now))
        assertTrue(NewsFeeds.parse("<rss>no items</rss>", "x").isEmpty())
    }
}
