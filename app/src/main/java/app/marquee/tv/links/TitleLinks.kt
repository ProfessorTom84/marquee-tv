package app.marquee.tv.links

import app.marquee.tv.data.SettingsStore
import app.marquee.tv.data.Title
import app.marquee.tv.net.Http
import app.marquee.tv.net.arr
import app.marquee.tv.net.get
import app.marquee.tv.net.str
import app.marquee.tv.net.urlEncode
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Links straight to a title inside a streaming app ("Play on Netflix" opens that show, not just Netflix).
 *
 * Two sources, asked together when you press Play and kept for a week:
 *  - Watchmode (api.watchmode.com), when its optional key is on the phone setup page: the service's own link for
 *    your country. Rentals, purchases and cable-login sources are ignored, like everywhere else in Marquee.
 *  - Wikidata (query.wikidata.org), which needs no key: the title's number on Netflix, Prime Video, Disney+, Hulu,
 *    Apple TV and Max, for the many titles whose page lists one. Marquee builds the link from the number.
 */
class TitleLinks(private val store: SettingsStore) {
    /** Best-first links for this title on this service. Empty when neither source knows it. */
    suspend fun linksFor(t: Title, providerId: Int): List<String> = coroutineScope {
        val watchmode = async { withTimeoutOrNull(4_000) { runCatching { fromWatchmode(t, providerId) }.getOrNull() }.orEmpty() }
        val wikidata = async { withTimeoutOrNull(4_000) { runCatching { fromWikidata(t)[providerId] }.getOrNull() }.orEmpty() }
        (watchmode.await() + wikidata.await()).map { forTv(it) }.distinct()
    }

    /** Looks the title up on Wikidata ahead of time (it is free), so Play doesn't have to wait for it. */
    suspend fun prepare(t: Title) { runCatching { fromWikidata(t) } }

    private suspend fun fromWatchmode(t: Title, providerId: Int): List<String> {
        val key = store.value.watchmodeKey.trim()
        val tmdb = t.tmdbId ?: return emptyList()
        if (key.isBlank()) return emptyList()
        val id = (if (t.mediaType == "tv") "tv-" else "movie-") + tmdb
        val region = store.value.region.ifBlank { "US" }
        val list = Http.get("https://api.watchmode.com/v1/title/$id/sources/?apiKey=$key&regions=$region", cacheMinutes = 7 * 24 * 60)
        return list.arr
            .filter { it["type"].str in setOf("sub", "free") && providerFor(it["name"].str ?: "") == providerId }
            .flatMap { s -> listOfNotNull(s["android_tv_url"].str, s["android_url"].str, s["web_url"].str) }
            .filter { it.startsWith("http") || it.contains("://") }
            .distinct()
    }

    /** Service → links, from the numbers on the title's Wikidata page (found by its TMDB number). */
    private suspend fun fromWikidata(t: Title): Map<Int, List<String>> {
        val tmdb = t.tmdbId ?: return emptyMap()
        val byTmdb = if (t.mediaType == "tv") "P4983" else "P4947"
        val query = "SELECT ?p ?v WHERE { ?i wdt:$byTmdb \"$tmdb\" . VALUES ?p { ${wikidataIds.joinToString(" ") { "wdt:$it" }} } ?i ?p ?v }"
        val found = Http.get(
            "https://query.wikidata.org/sparql?format=json&query=${query.urlEncode()}",
            mapOf("User-Agent" to USER_AGENT, "Accept" to "application/sparql-results+json"), cacheMinutes = 7 * 24 * 60,
        )["results"]["bindings"].arr.mapNotNull { b ->
            val prop = b["p"]["value"].str?.substringAfterLast('/') ?: return@mapNotNull null
            prop to (b["v"]["value"].str ?: return@mapNotNull null)
        }
        return fromWikidataIds(found)
    }

    companion object {
        /** Marquee always says what it is (as it does to news sites). */
        const val USER_AGENT = "Marquee TV launcher (title links)"

        /** Wikidata's properties for a title's number on each service, in the order their links are tried. */
        val wikidataIds = listOf("P1874", "P14462", "P8055", "P13902", "P7595", "P7596", "P6466", "P6467", "P9586", "P9751", "P8298")

        private val plainId = Regex("""[A-Za-z0-9._-]+""")
        private val maxId = Regex("""(movie|show)/[0-9a-f-]{36}""")

        /** (Wikidata property, value) pairs → service → links into that service's app, best first. */
        fun fromWikidataIds(found: List<Pair<String, String>>): Map<Int, List<String>> {
            val out = LinkedHashMap<Int, MutableList<String>>()
            fun add(provider: Int, vararg urls: String) { out.getOrPut(provider) { mutableListOf() } += urls }
            found.sortedBy { wikidataIds.indexOf(it.first) }.forEach { (prop, v) ->
                // Max's older numbers ("feature/urn:hbo:…") no longer open anything; its current ones are checked below.
                if (prop == "P8298") { if (maxId.matches(v)) add(1899, "https://play.hbomax.com/$v", "https://play.max.com/$v"); return@forEach }
                if (!plainId.matches(v)) return@forEach
                when (prop) {
                    "P1874" -> if (v.all { it.isDigit() }) add(8, "https://www.netflix.com/watch/$v")
                    "P14462" -> add(9, "https://app.primevideo.com/detail?gti=$v", "https://watch.amazon.com/detail?gti=$v")
                    "P8055" -> add(9, "https://app.primevideo.com/detail?asin=$v", "https://watch.amazon.com/detail?asin=$v")
                    "P13902" -> add(337, "https://www.disneyplus.com/browse/$v")
                    "P7595" -> add(337, "https://www.disneyplus.com/movies/-/$v")
                    "P7596" -> add(337, "https://www.disneyplus.com/series/-/$v")
                    "P6466" -> add(15, "https://www.hulu.com/movie/$v")
                    "P6467" -> add(15, "https://www.hulu.com/series/$v")
                    "P9586" -> add(350, "https://tv.apple.com/movie/$v")
                    "P9751" -> add(350, "https://tv.apple.com/show/$v")
                }
            }
            return out
        }

        /** Watchmode's service names → Marquee's provider ids (TMDB's). */
        fun providerFor(watchmodeName: String): Int? {
            val n = watchmodeName.lowercase().filter { it.isLetterOrDigit() }
            // "Paramount+ Amazon Channel", "Starz Roku Channel"…: subscriptions sold through another app.
            if (n.endsWith("channel")) return null
            return when {
                n.startsWith("netflix") -> 8
                n.startsWith("primevideo") || n.startsWith("amazonprime") || n == "amazon" -> 9
                n.startsWith("disney") -> 337
                n.startsWith("hulu") -> 15
                n == "max" || n.startsWith("hbomax") -> 1899 // not "Max Amazon Channel", which plays in Prime Video
                n.startsWith("appletv") -> 350
                n.startsWith("paramount") -> 531
                n.startsWith("peacock") -> 386
                n.startsWith("starz") -> 43
                n.startsWith("crunchyroll") -> 283
                n.startsWith("kanopy") -> 191
                else -> null
            }
        }

        /**
         * Netflix's TV app opens a title from its watch link (the same number as the title link) and starts it,
         * which is what "Play on Netflix" means. Other services' links are used as given.
         */
        fun forTv(url: String): String =
            Regex("""https?://(www\.)?netflix\.com/(?:[a-z-]+/)?title/(\d+)""").find(url)?.let { "https://www.netflix.com/watch/${it.groupValues[2]}" } ?: url
    }
}
