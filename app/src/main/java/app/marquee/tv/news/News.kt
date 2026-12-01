package app.marquee.tv.news

import app.marquee.tv.data.Settings
import app.marquee.tv.data.SettingsStore
import app.marquee.tv.net.Http
import app.marquee.tv.net.arr
import app.marquee.tv.net.get
import app.marquee.tv.net.int
import app.marquee.tv.net.str
import app.marquee.tv.net.urlEncode
import app.marquee.tv.weather.WeatherRepo
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** A headline as it comes from a feed, before Marquee has checked that the story can be read on the TV. */
/** [summary] is set for an outlet that publishes its headlines with a summary and keeps the story itself for subscribers (the New York Times). */
data class Headline(
    val title: String, val source: String, val link: String, val published: Instant?, val image: String? = null,
    val summary: String = "", val byline: String = "",
    /** The few lines a feed or search gives with the headline, if any. */
    val blurb: String = "",
)

enum class NewsCategory(val label: String) {
    LOCAL("Local"), STATE("State"), NATIONAL("National"), ECONOMY("Economy"), POLITICS("Politics"), TECH("Tech"), BUSINESS("Business")
}

/** A story Marquee has already opened and read: it's only shown once that worked, so every one opens on the TV. */
@Serializable
data class Story(
    val category: NewsCategory, val title: String, val source: String, val link: String,
    val publishedMs: Long?, val image: String?, val summary: String,
) {
    val published get() = publishedMs?.let(Instant::ofEpochMilli)
}

/** One category's stories; [label] is the place for Local and State ("Brooklyn", "New York"). */
@Serializable
data class NewsSection(val category: NewsCategory, val label: String, val stories: List<Story>) {
    val title get() = if (category == NewsCategory.LOCAL || category == NewsCategory.STATE) "${category.label} · $label" else category.label
}

object NewsFeeds {
    /** Marquee always says what it is. A site that turns it away is simply never shown. */
    const val USER_AGENT = "Marquee TV launcher (news reader)"

    /**
     * Feeds whose links go straight to the story, by category. Public media first (NPR, PBS NewsHour, Marketplace,
     * ProPublica, Stateline, KFF Health News): [blend] takes a story from each feed in turn, in this order. CNN has
     * no feed of its own any more, so its stories come from a news search limited to cnn.com; a search wanders, so
     * "#only=/economy/" after a feed's address keeps just the stories from that section of the site.
     */
    fun national(region: String, nytKey: String = ""): Map<NewsCategory, List<Pair<String, String>>> =
        outlets(region).mapValues { (cat, feeds) ->
            val times = nytSections[cat]?.takeIf { nytKey.isNotBlank() }?.let { NYT to nyt(it, nytKey.trim()) } ?: return@mapValues feeds
            feeds.take(2) + times + feeds.drop(2) // after the first two public-media outlets
        }

    // ---- The New York Times: headlines, pictures and summaries from its own Top Stories service (free key) ----
    const val NYT = "The New York Times"
    private val nytSections = mapOf(
        NewsCategory.NATIONAL to "us", NewsCategory.POLITICS to "politics", NewsCategory.ECONOMY to "business#only=/economy/",
        NewsCategory.TECH to "technology", NewsCategory.BUSINESS to "business",
    )
    private fun nyt(section: String, key: String) =
        "https://api.nytimes.com/svc/topstories/v2/${section.substringBefore('#')}.json?api-key=${key.urlEncode()}" + section.substringAfter('#', "").let { if (it.isEmpty()) "" else "#$it" }
    fun isNyt(url: String) = url.startsWith("https://api.nytimes.com/")
    fun isSearch(url: String) = url.startsWith("https://www.bing.com/news/search")
    /** A story Marquee shows only as its summary: OK opens the story's own page in a browser. */
    fun isSummaryOnly(link: String) = link.startsWith("https://www.nytimes.com/")
    fun isSummaryOnly(link: String, article: Article?) = isSummaryOnly(link) || article?.preview == true

    /** The Times' own list of a section's top stories. Each comes with a summary; the story itself is for subscribers. */
    fun parseNyt(json: String): List<Headline> = Http.json.parseToJsonElement(json)["results"].arr.mapNotNull { r ->
        val title = r["title"].str?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val link = r["url"].str?.takeIf { it.startsWith("https://www.nytimes.com/") } ?: return@mapNotNull null
        val summary = r["abstract"].str?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val picture = r["multimedia"].arr.maxByOrNull { it["width"].int ?: 0 }?.get("url")?.str
        val at = r["published_date"].str?.let { d -> runCatching { java.time.OffsetDateTime.parse(d).toInstant() }.getOrNull() }
        Headline(title, NYT, link, at, picture, summary, r["byline"].str.orEmpty().removePrefix("By ").trim())
    }

    /** What opens on the TV for such a story: the summary, and where the rest is. Never a page Marquee fetched. */
    fun preview(h: Headline) = Article(
        h.title, h.source, h.byline, h.published?.toString().orEmpty(), h.image,
        listOf(Article.Block.para(h.summary), Article.Block.para("This is the summary ${h.source} publishes with the headline. Press OK to open the story's own page at nytimes.com, which is for subscribers.")),
        h.link, preview = true,
    )

    /**
     * Outlets that are free to read but whose site turns Marquee's reader away. Marquee doesn't get round that: the
     * story is listed by its headline, and OK opens its own page in a browser, as the site serves it.
     */
    val opensOnItsOwnPage = setOf("Marketplace")
    fun linkOut(h: Headline) = Article(
        h.title, h.source, "", h.published?.toString().orEmpty(), h.image,
        listOfNotNull(h.blurb.takeIf { it.length >= 40 }?.let { Article.Block.para(it) },
            Article.Block.para("${h.source}'s site doesn't let Marquee read its stories on the TV. Press OK to open this one on its own page.")),
        h.link, preview = true,
    )

    private fun outlets(region: String): Map<NewsCategory, List<Pair<String, String>>> = mapOf(
        NewsCategory.NATIONAL to listOf(
            "NPR" to "https://feeds.npr.org/1003/rss.xml",
            "PBS NewsHour" to "https://www.pbs.org/newshour/feeds/rss/nation",
            "ProPublica" to "https://www.propublica.org/feeds/propublica/main",
            "CNN" to search("site:cnn.com", region),
            "NBC News" to "https://feeds.nbcnews.com/nbcnews/public/us-news",
            "Stateline" to "https://stateline.org/feed/",
            "CBS News" to "https://www.cbsnews.com/latest/rss/us",
            "The Guardian" to "https://www.theguardian.com/us-news/rss",
            "KFF Health News" to "https://kffhealthnews.org/feed/",
            "ABC News" to "https://abcnews.go.com/abcnews/usheadlines",
        ),
        // The economy as it reaches people (jobs, prices, housing), led by public radio's economics desks.
        NewsCategory.ECONOMY to listOf(
            // Marketplace has no feed of its written stories: they are the pages its programmes' own feeds link to,
            // and what a search of marketplace.org finds. Its episodes (audio) are left out.
            // The search comes first: it gives each story's picture and opening lines, which the programmes' notes don't.
            "Marketplace" to search("site:marketplace.org/story", region) + "#only=/story/",
            "Marketplace" to search("site:marketplace.org", region) + "#only=/story/",
            "Marketplace" to "https://feeds.publicradio.org/public_feeds/marketplace#stories=https://www.marketplace.org/story/",
            "Marketplace" to "https://feeds.publicradio.org/public_feeds/marketplace-morning-report#stories=https://www.marketplace.org/story/",
            "NPR" to "https://feeds.npr.org/1017/rss.xml",
            "PBS NewsHour" to "https://www.pbs.org/newshour/feeds/rss/economy",
            "CNN" to search("site:cnn.com economy", region) + "#only=/economy/",
        ),
        NewsCategory.POLITICS to listOf(
            "NPR" to "https://feeds.npr.org/1014/rss.xml",
            "PBS NewsHour" to "https://www.pbs.org/newshour/feeds/rss/politics",
            "CNN" to search("site:cnn.com politics", region) + "#only=/politics/",
            "NBC News" to "https://feeds.nbcnews.com/nbcnews/public/politics",
            "CBS News" to "https://www.cbsnews.com/latest/rss/politics",
            "The Guardian" to "https://www.theguardian.com/us-news/us-politics/rss",
        ),
        NewsCategory.TECH to listOf(
            "NPR" to "https://feeds.npr.org/1019/rss.xml",
            "Ars Technica" to "https://feeds.arstechnica.com/arstechnica/index",
            "TechCrunch" to "https://techcrunch.com/feed/",
            "NBC News" to "https://feeds.nbcnews.com/nbcnews/public/tech",
            "The Guardian" to "https://www.theguardian.com/us/technology/rss",
            "CBS News" to "https://www.cbsnews.com/latest/rss/technology",
            "ABC News" to "https://abcnews.go.com/abcnews/technologyheadlines",
        ),
        NewsCategory.BUSINESS to listOf(
            "NPR" to "https://feeds.npr.org/1006/rss.xml",
            "NBC News" to "https://feeds.nbcnews.com/nbcnews/public/business",
            "CBS News" to "https://www.cbsnews.com/latest/rss/moneywatch",
            "The Guardian" to "https://www.theguardian.com/us/business/rss",
            "ABC News" to "https://abcnews.go.com/abcnews/moneyheadlines",
        ),
    )

    /**
     * Outlets that are never shown, whichever feed or search a story arrived by: Fox (its national channels and
     * its local stations) and the BBC.
     */
    private val unwantedName = Regex("\\b(fox|bbc)\\b", RegexOption.IGNORE_CASE)
    private val unwantedSite = Regex("^((my)?fox(?!boro)[a-z0-9]*|bbc|bbci)$")
    fun isUnwanted(source: String, link: String): Boolean {
        if (unwantedName.containsMatchIn(source)) return true
        val host = runCatching { java.net.URI(link).host }.getOrNull()?.lowercase() ?: return false
        return host.split('.').any { unwantedSite.matches(it) }
    }

    /** CBS's local newsrooms, each with its own local-news feed. */
    class Station(val slug: String, val name: String, val lat: Double, val lon: Double)
    val stations = listOf(
        Station("newyork", "CBS New York", 40.71, -74.01), Station("losangeles", "CBS Los Angeles", 34.05, -118.24),
        Station("chicago", "CBS Chicago", 41.88, -87.63), Station("philadelphia", "CBS Philadelphia", 39.95, -75.17),
        Station("texas", "CBS Texas", 32.78, -96.80), Station("sanfrancisco", "CBS Bay Area", 37.77, -122.42),
        Station("boston", "CBS Boston", 42.36, -71.06), Station("detroit", "CBS Detroit", 42.33, -83.05),
        Station("minnesota", "CBS Minnesota", 44.98, -93.27), Station("miami", "CBS Miami", 25.76, -80.19),
        Station("colorado", "CBS Colorado", 39.74, -104.99), Station("sacramento", "CBS Sacramento", 38.58, -121.49),
        Station("pittsburgh", "CBS Pittsburgh", 40.44, -80.00), Station("baltimore", "CBS Baltimore", 39.29, -76.61),
        Station("atlanta", "CBS Atlanta", 33.75, -84.39),
    )

    /** The local newsroom for where you are, if one is within about 150 km. */
    fun nearestStation(lat: Double, lon: Double, maxKm: Double = 150.0): Station? {
        if (lat.isNaN() || lon.isNaN()) return null
        fun km(s: Station): Double {
            val dLat = Math.toRadians(s.lat - lat); val dLon = Math.toRadians(s.lon - lon)
            val a = Math.sin(dLat / 2).let { it * it } + Math.cos(Math.toRadians(lat)) * Math.cos(Math.toRadians(s.lat)) * Math.sin(dLon / 2).let { it * it }
            return 6371 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
        }
        return stations.minByOrNull(::km)?.takeIf { km(it) <= maxKm }
    }

    /** A news search as a feed. Its links carry the story's own address (see [unwrap]). */
    fun search(query: String, region: String) =
        "https://www.bing.com/news/search?q=${query.urlEncode()}&format=rss&mkt=en-${region.uppercase().ifBlank { "US" }}"

    /** The feeds for a category, for this home. Local and State need your city (Settings → Weather). */
    fun feedsFor(cat: NewsCategory, s: Settings, state: String): List<Pair<String, String>> = when (cat) {
        NewsCategory.LOCAL -> if (s.cityName.isBlank()) emptyList() else listOfNotNull(
            // Public radio's local newsroom first, where there is one: WNYC's written news is published as Gothamist.
            nearestStation(s.latitude, s.longitude)?.takeIf { it.slug == "newyork" }?.let { "WNYC / Gothamist" to "https://gothamist.com/feed" },
            nearestStation(s.latitude, s.longitude)?.let { it.name to "https://www.cbsnews.com/${it.slug}/latest/rss/local-news" },
            "Local news" to search(listOf(s.cityName, state).filter { it.isNotBlank() }.distinct().joinToString(" "), s.region),
        )
        NewsCategory.STATE -> if (state.isBlank()) emptyList() else listOf(
            "State news" to search("\"$state\" state news", s.region),
            "State news" to search("\"$state\" governor", s.region),
            "State news" to search("\"$state\" legislature", s.region),
        )
        else -> national(s.region, s.nytKey)[cat].orEmpty()
    }

    /** Stories from the last [RECENT_HOURS] fill the rows; older ones (never past [OLDEST_HOURS]) only top up a row with fewer than [MIN_ROW]. */
    const val RECENT_HOURS = 24L
    const val OLDEST_HOURS = 72L
    const val MIN_ROW = 4

    /**
     * Outlets that publish a few considered pieces a day rather than a stream: their stories count as current for
     * three days, not one, and in a row they take two turns to everyone else's one. Otherwise a day's news from the
     * busy outlets leaves room for one of theirs at most.
     */
    val unhurried = setOf("Marketplace")
    fun turns(outlet: String) = if (outlet in unhurried) 2 else 1

    /** Splits headlines into current (the last 24 hours; three days for [unhurried] outlets) and older. Undated ones count as older. */
    fun byAge(list: List<Headline>, now: Instant = Instant.now()): Pair<List<Headline>, List<Headline>> {
        val day = now.minusSeconds(RECENT_HOURS * 3600); val threeDays = now.minusSeconds(OLDEST_HOURS * 3600)
        return list.partition { it.published != null && it.published.isAfter(if (it.source in unhurried) threeDays else day) }
    }

    /** A story's picture: the article's main one, else the first inside it, else the feed's. Never the outlet's logo; null if there is none. */
    fun picture(a: Article, h: Headline): String? =
        listOf(a.heroImage, a.blocks.firstOrNull { it.kind == Article.Kind.IMAGE }?.url, h.image).firstOrNull { !it.isNullOrBlank() && !ArticleReader.isStandInImage(it) }

    /** One outlet's headlines from all the feeds and searches it was gathered by: each story once, in the copy that has its picture. */
    fun oneOutlet(lists: List<List<Headline>>): List<Headline> =
        lists.flatten().groupBy { it.link }.values.map { same -> same.maxWith(compareBy({ it.image != null }, { it.blurb.length })) }

    /** Pages that aren't a story to read: videos, rolling live updates, shopping guides. */
    private val notAStory = Regex("/(video|videos|watch|live|live-updates|live-news|live-blog|liveblog|transcript|transcripts|episode|episodes|newshour/show|select|shopping|gallery|photos|podcast|podcasts)/", RegexOption.IGNORE_CASE)
    fun isStoryLink(link: String) = link.startsWith("http") && !notAStory.containsMatchIn(link)

    /** Search-feed links wrap the story's address in a "url" parameter; everything else is returned as is. */
    fun unwrap(link: String): String {
        if (!link.contains("bing.com/news/apiclick")) return link
        val raw = Regex("[?&]url=([^&]+)").find(link)?.groupValues?.get(1) ?: return link
        return runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(link)
    }

    /**
     * Reads an RSS feed's items: title, outlet, link, date and a picture if the feed gives one. Handles CDATA,
     * HTML entities, Google's " - Outlet" title suffix and search-feed links. Plain string matching, no XML
     * library, so it's tested on the JVM.
     */
    fun parse(xml: String, defaultSource: String): List<Headline> =
        Regex("<item\\b[^>]*>(.*?)</item>", RegexOption.DOT_MATCHES_ALL).findAll(xml).mapNotNull { m ->
            val item = m.groupValues[1]
            fun tag(name: String) = Regex("<$name\\b[^>]*>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL).find(item)?.groupValues?.get(1)?.let(::clean)
            val source = (tag("News:Source") ?: tag("source"))?.takeIf { it.isNotBlank() } ?: defaultSource
            var title = tag("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if (title.endsWith(" - $source")) title = title.removeSuffix(" - $source").trim()
            val link = unwrap(tag("link").orEmpty())
            Headline(title, source, link, tag("pubDate")?.let(::date), image(item), blurb = tag("description").orEmpty().take(400))
        }.toList()

    /**
     * The written stories a programme's feed links to: each episode's notes list its stories as links. The date is
     * the one in the story's address (/story/2026/11/30/…), since an episode can point back at an older story.
     */
    fun parseLinkedStories(xml: String, source: String, prefix: String): List<Headline> =
        Regex("href=\"(${Regex.escape(prefix)}[^\"#?]+)[^\"]*\"[^>]*>(.*?)</a>", RegexOption.DOT_MATCHES_ALL).findAll(decode(xml)).mapNotNull { m ->
            val title = clean(m.groupValues[2]).takeIf { it.length >= 12 } ?: return@mapNotNull null
            val day = Regex("/(\\d{4})/(\\d{2})/(\\d{2})/").find(m.groupValues[1])?.let { d ->
                runCatching { java.time.LocalDate.of(d.groupValues[1].toInt(), d.groupValues[2].toInt(), d.groupValues[3].toInt()).atTime(17, 0).toInstant(java.time.ZoneOffset.UTC) }.getOrNull()
            }
            Headline(title, source, m.groupValues[1], day)
        }.distinctBy { it.link }.toList()

    /** A picture from the feed item: media:thumbnail / media:content, an image enclosure, or the search feed's image. */
    private fun image(item: String): String? {
        val media = Regex("<(?:media:thumbnail|media:content|enclosure)\\b([^>]*)>").findAll(item).mapNotNull { m ->
            val attrs = m.groupValues[1]
            val url = Regex("\\burl=\"([^\"]+)\"").find(attrs)?.groupValues?.get(1)?.let(::decode) ?: return@mapNotNull null
            val type = Regex("\\b(?:type|medium)=\"([^\"]+)\"").find(attrs)?.groupValues?.get(1).orEmpty()
            if (type.startsWith("video") || url.contains(".mp4") || url.contains(".m3u8")) null else url
        }.firstOrNull()
        return media ?: Regex("<News:Image>(.*?)</News:Image>").find(item)?.groupValues?.get(1)?.let(::clean)
    }

    /**
     * Several outlets' headlines as one list: each outlet's newest, in the order the outlets are listed, then each
     * one's second newest, and so on. So a row draws on every outlet rather than on whichever publishes most often.
     * (Repeats of a topic are dropped later, once a story has read.)
     */
    fun blend(lists: List<List<Headline>>, max: Int, turns: List<Int> = emptyList()): List<Headline> {
        val sorted = lists.map { l -> l.sortedByDescending { it.published ?: Instant.EPOCH } }
        val at = IntArray(sorted.size)
        val out = LinkedHashMap<String, Headline>()
        while (out.size < max && sorted.indices.any { at[it] < sorted[it].size }) {
            sorted.forEachIndexed { i, l -> repeat(turns.getOrElse(i) { 1 }) { l.getOrNull(at[i]++)?.let { out.putIfAbsent(it.link, it) } } }
        }
        return out.values.take(max)
    }

    // ---- One story per topic ----
    /** Words that say nothing about what a headline is about, or that are in half the day's headlines. */
    private val commonWords = setOf(
        "that", "with", "from", "after", "over", "says", "said", "will", "have", "this", "what", "their", "about", "could", "would", "more",
        "than", "into", "amid", "been", "were", "they", "your", "when", "where", "which", "while", "year", "years", "first", "news", "live",
        "video", "watch", "update", "updates", "before", "here", "just", "some", "most", "many", "week", "today", "know", "report", "reports",
        "trump", "president", "white", "house", "senate", "congress", "court", "supreme", "state", "states", "united", "government", "federal",
        "administration", "police", "officials", "official", "people", "american", "americans", "america", "democrat", "democrats",
        "republican", "republicans", "city", "county", "national", "world", "plan", "plans", "make", "makes", "show", "shows", "does", "being",
    )

    /**
     * What a headline is about: its meaningful words, without [placeWords] (your city and state, which are in most
     * local headlines). Word endings are folded, so "Huang's" = "Huang", "shooting" = "shoots", "killed" = "killing".
     */
    fun topic(title: String, placeWords: Set<String> = emptySet()): Set<String> =
        title.lowercase().replace(Regex("[’']s\\b"), "").replace(Regex("[^a-z0-9 ]"), " ").split(' ')
            .filter { it.length > 3 && it !in commonWords && it !in placeWords }
            .map(::stem).toSet()

    private fun stem(w: String): String {
        var t = w
        t = when {
            t.length > 5 && t.endsWith("ing") -> t.dropLast(3)
            t.length > 4 && t.endsWith("ed") -> t.dropLast(2)
            t.length > 4 && t.endsWith("es") -> t.dropLast(2)
            t.length > 4 && t.endsWith("s") && !t.endsWith("ss") -> t.dropLast(1)
            else -> t
        }
        return if (t.length > 4 && t.endsWith("e")) t.dropLast(1) else t
    }

    /** Two headlines are the same topic when they share two meaningful words ("Jensen" + "Huang", "building" + "collapse"). */
    fun sameTopic(a: Set<String>, b: Set<String>) = (a intersect b).size >= 2

    fun placeWords(city: String, state: String) =
        (city + " " + state).lowercase().replace(Regex("[^a-z0-9 ]"), " ").split(' ').filter { it.length > 2 }.toSet()

    /** The distinctive words of a headline, to spot the same story told by two outlets. */
    fun subject(title: String) = title.lowercase().replace(Regex("[^a-z0-9 ]"), "").split(' ').filter { it.length > 3 }.take(6).toSet()
    fun sameSubject(a: Set<String>, b: Set<String>) = a.isNotEmpty() && (a intersect b).size >= 3

    private fun clean(s: String): String {
        var t = s.trim()
        if (t.startsWith("<![CDATA[")) t = t.removePrefix("<![CDATA[").removeSuffix("]]>")
        t = t.replace(Regex("<[^>]+>"), "") // stray markup
        return decode(t).replace(Regex("\\s+"), " ").trim()
    }

    private fun decode(s: String): String =
        Regex("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos|nbsp);").replace(s) { m ->
            when (val e = m.groupValues[1]) {
                "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; "nbsp" -> " "
                else -> runCatching {
                    val code = if (e.startsWith("#x")) e.drop(2).toInt(16) else e.drop(1).toInt()
                    String(Character.toChars(code))
                }.getOrDefault(m.value)
            }
        }

    private fun date(s: String): Instant? = runCatching { ZonedDateTime.parse(s.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant() }.getOrNull()

    /** "12 min ago", "3 h ago", "yesterday". */
    fun ago(t: Instant?, now: Instant = Instant.now()): String {
        t ?: return ""
        val min = java.time.Duration.between(t, now).toMinutes().coerceAtLeast(0)
        return when {
            min < 1 -> "just now"
            min < 60 -> "$min min ago"
            min < 24 * 60 -> "${min / 60} h ago"
            min < 48 * 60 -> "yesterday"
            else -> "${min / (24 * 60)} days ago"
        }
    }
}

class NewsRepo(private val store: SettingsStore) {
    suspend fun sections(): List<NewsSection> {
        val s = store.value
        return NewsBuilder.sections(s, stateFor(s))
    }

    /** Your state or region, from your city (looked up once and remembered). */
    private suspend fun stateFor(s: Settings): String {
        if (s.stateName.isNotBlank() || s.cityName.isBlank()) return s.stateName
        val found = runCatching {
            WeatherRepo.searchPlaces(s.cityName).minByOrNull { Math.abs(it.lat - s.latitude) + Math.abs(it.lon - s.longitude) }?.state
        }.getOrNull().orEmpty()
        if (found.isNotBlank()) store.update { it.copy(stateName = found) }
        return found
    }
}

/** Builds the news from the feeds (no Android needed, so it can be run and checked off the TV). */
object NewsBuilder {
    private val gate = Semaphore(4) // at most four stories being opened at once

    /**
     * The news, by category. Every story has already been opened and read in the background (and kept, so it
     * opens at once): anything a site won't serve, paywalls, video-only pages and aggregator pages never appear.
     */
    suspend fun sections(s: Settings, state: String, perCategory: Int = 8): List<NewsSection> = coroutineScope {
        val now = Instant.now()
        val places = NewsFeeds.placeWords(s.cityName, state)
        val fresh = now.minusSeconds(NewsFeeds.OLDEST_HOURS * 3600)
        val report = java.util.concurrent.CopyOnWriteArrayList<FeedReport>()
        refusals.clear()
        val candidates = NewsCategory.entries.map { cat ->
            async {
                val lists = NewsFeeds.feedsFor(cat, s, state).map { (label, url) ->
                    async { label to run {
                        val only = url.substringAfter("#only=", "")
                        val stories = url.substringAfter("#stories=", "")
                        val address = url.substringBefore('#')
                        var problem = ""
                        runCatching {
                            if (NewsFeeds.isNyt(address)) NewsFeeds.parseNyt(Http.getText(address, mapOf("User-Agent" to NewsFeeds.USER_AGENT), cacheMinutes = 30))
                            else (if (NewsFeeds.isSearch(address)) searchFeed(address) else Http.getText(address, mapOf("User-Agent" to NewsFeeds.USER_AGENT), cacheMinutes = 20)).let { xml ->
                                if (stories.isNotEmpty()) NewsFeeds.parseLinkedStories(xml, label, stories) else NewsFeeds.parse(xml, label)
                            }
                        }
                            .getOrElse { e -> problem = (e as? app.marquee.tv.net.HttpException)?.let { "turned Marquee away (HTTP ${it.code})" } ?: "no answer (${e.javaClass.simpleName})"; emptyList() }
                            .filter { only.isEmpty() || it.link.contains(only) }
                            .also { report += FeedReport(cat, label, it.size, problem) }
                            .filter { NewsFeeds.isStoryLink(it.link) && !NewsFeeds.isUnwanted(it.source, it.link) && (it.published == null || it.published.isAfter(fresh)) }
                    } }
                }.awaitAll()
                // An outlet gathered by several feeds or searches takes its turns as one outlet.
                val outlets = lists.groupBy({ it.first }, { it.second }).mapValues { NewsFeeds.oneOutlet(it.value) }
                cat to NewsFeeds.blend(outlets.values.toList(), 80, outlets.keys.map { NewsFeeds.turns(it) })
            }
        }.awaitAll().toMap()

        // A story belongs to one row: the most specific category that has it keeps it.
        val claimed = mutableListOf<Set<String>>(); val links = mutableSetOf<String>()
        val assigned = listOf(NewsCategory.LOCAL, NewsCategory.STATE, NewsCategory.ECONOMY, NewsCategory.POLITICS, NewsCategory.TECH, NewsCategory.BUSINESS, NewsCategory.NATIONAL)
            .associateWith { cat ->
                candidates[cat].orEmpty().filter { h ->
                    val k = NewsFeeds.subject(h.title)
                    val dup = h.link in links || claimed.any { NewsFeeds.sameSubject(k, it) }
                    if (!dup) { links += h.link; claimed += k }
                    !dup
                }
            }

        NewsCategory.entries.map { cat ->
            async {
                val label = when (cat) { NewsCategory.LOCAL -> s.cityName; NewsCategory.STATE -> state; else -> cat.label }
                // The last 24 hours first. Older stories (up to three days) only top up a row that would be nearly empty.
                val (today, older) = NewsFeeds.byAge(assigned[cat].orEmpty(), now)
                val stories = mutableListOf<Story>()
                readable(cat, today, perCategory, stories, places)
                if (stories.size < NewsFeeds.MIN_ROW) readable(cat, older, NewsFeeds.MIN_ROW, stories, places)
                NewsSection(cat, label, stories)
            }
        }.awaitAll().filter { it.stories.isNotEmpty() }.also { sections ->
            val shown = sections.flatMap { sec -> sec.stories.map { sec.category to it.source } }.groupingBy { it }.eachCount()
            // One line per outlet, however many feeds and searches its stories were gathered from.
            lastReport = report.groupBy { it.category to it.outlet }.map { (k, parts) ->
                val answered = parts.filter { it.problem.isBlank() }
                FeedReport(k.first, k.second, parts.sumOf { it.headlines }, if (answered.isEmpty()) parts.first().problem else "", shown[k] ?: 0, refusals[k.second] ?: 0)
            }.sortedBy { it.category.ordinal }
        }
    }

    /** How one outlet did the last time the news was built: for the phone setup page, to see why an outlet is missing. */
    data class FeedReport(val category: NewsCategory, val outlet: String, val headlines: Int, val problem: String, val shown: Int = 0, val pagesRefused: Int = 0) {
        val line get() = "${category.label.padEnd(9)} ${outlet.padEnd(16)} " + when {
            problem.isNotBlank() -> problem
            headlines == 0 -> "answered, but with no stories"
            outlet == "Local news" || outlet == "State news" -> "$headlines headlines from the search"
            pagesRefused != 0 && outlet in NewsFeeds.opensOnItsOwnPage -> "$headlines headlines, $shown shown as headlines that open on its own page (its story pages turn Marquee's reader away: HTTP $pagesRefused)"
            pagesRefused != 0 && shown == 0 -> "$headlines headlines, none shown: its story pages turn Marquee away (HTTP $pagesRefused)"
            shown == 0 -> "$headlines headlines, none shown (its pages weren't written articles, or the row was already full)"
            else -> "$headlines headlines, $shown shown"
        }
    }
    /**
     * A news search now and then answers with nothing in it. It is asked up to three times, and if it still gives
     * nothing, its last good answer is used, so the outlets found by search (CNN, Marketplace, Local, State) don't
     * drop out of the news for one bad answer.
     */
    private val lastSearch = java.util.concurrent.ConcurrentHashMap<String, String>()
    private suspend fun searchFeed(address: String): String {
        repeat(3) { n ->
            val xml = runCatching { Http.getText(address, mapOf("User-Agent" to NewsFeeds.USER_AGENT)) }.getOrDefault("")
            if (xml.contains("<item")) { lastSearch[address] = xml; return xml }
            if (n < 2) kotlinx.coroutines.delay(1500)
        }
        return lastSearch[address].orEmpty()
    }

    @Volatile var lastReport: List<FeedReport> = emptyList()
    private val refusals = java.util.concurrent.ConcurrentHashMap<String, Int>() // outlet → the code its story pages refused with

    /**
     * Fills [out] up to [want] stories from [cands] (newest first), opening each to make sure it reads properly.
     * One story per topic: a candidate about something already in the row is skipped, and when the newest story on
     * a topic can't be read, the next one on that topic gets its turn.
     */
    private suspend fun readable(cat: NewsCategory, cands: List<Headline>, want: Int, out: MutableList<Story>, places: Set<String>) = coroutineScope {
        val have = out.map { NewsFeeds.topic(it.title, places) }.toMutableList()
        var pending = cands
        var tried = 0
        val limit = want * 3
        // An outlet whose first three stories all couldn't be read (it is turning Marquee away, or publishes only
        // audio) is left alone for the rest of this row, so it can't use up the tries the other outlets need.
        val read = HashMap<String, Int>(); val unread = HashMap<String, Int>()
        fun givenUp(source: String) = source != "Local news" && source != "State news" && (read[source] ?: 0) == 0 && (unread[source] ?: 0) >= 3
        while (out.size < want && pending.isNotEmpty() && tried < limit) {
            val batch = mutableListOf<Pair<Headline, Set<String>>>(); val later = mutableListOf<Headline>()
            for (h in pending) {
                val t = NewsFeeds.topic(h.title, places)
                when {
                    givenUp(h.source) -> Unit
                    have.any { NewsFeeds.sameTopic(t, it) } -> Unit // already have this topic
                    batch.size < want - out.size && batch.none { NewsFeeds.sameTopic(t, it.second) } -> batch += h to t
                    else -> later += h
                }
            }
            if (batch.isEmpty()) break
            tried += batch.size
            batch.map { (h, t) ->
                async {
                    // A headline that came with its summary is shown as that; its page is never fetched.
                    if (h.summary.isNotBlank()) Triple(h, t, NewsFeeds.preview(h).also { ArticleStore.put(h.link, it) })
                    else gate.withPermit {
                        val a = ArticleReader.read(h.link)
                        val code = ArticleStore.refused(h.link)
                        if (code != 0) refusals[h.source] = code
                        // Refused, by an outlet that is free to read: listed by its headline, to open on its own page
                        // (and kept, with the refusal, so that card opens and the page isn't asked for again).
                        Triple(h, t, a ?: if (code != 0 && h.source in NewsFeeds.opensOnItsOwnPage) NewsFeeds.linkOut(h).also { ArticleStore.put(h.link, it, refused = code) } else null)
                    }
                }
            }.awaitAll().forEach { (h, t, a) ->
                // Stories kept from before are checked again: a transcript read last week is still a transcript.
                val ok = a != null && !NewsFeeds.isUnwanted(a.site, h.link) && !ArticleReader.isTranscript(a.blocks)
                (if (ok) read else unread).merge(h.source, 1, Int::plus)
                // Every story shown has a picture: its own, one from the article, or the one its feed gave.
                val picture = if (a != null) NewsFeeds.picture(a, h) else null
                if (a != null && ok && picture != null) {
                    have += t
                    out += Story(
                        cat, h.title, h.source.takeIf { it != "Local news" && it != "State news" } ?: a.site, h.link, h.published?.toEpochMilli(),
                        picture,
                        a.blocks.firstOrNull { it.kind == Article.Kind.PARA }?.text.orEmpty().take(260).takeIf { !a.preview || h.summary.isNotBlank() || h.blurb.length >= 40 }.orEmpty(),
                    )
                }
            }
            pending = later
        }
    }
}
