package app.marquee.tv

import app.marquee.tv.links.TitleLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleLinksTest {
    @Test fun watchmodeNamesMapToOurServices() {
        assertEquals(8, TitleLinks.providerFor("Netflix"))
        assertEquals(9, TitleLinks.providerFor("Prime Video"))
        assertEquals(337, TitleLinks.providerFor("Disney+"))
        assertEquals(1899, TitleLinks.providerFor("Max"))
        assertEquals(1899, TitleLinks.providerFor("HBO MAX"))
        assertEquals(350, TitleLinks.providerFor("AppleTV+"))
        assertEquals(531, TitleLinks.providerFor("Paramount+"))
        assertEquals(386, TitleLinks.providerFor("Peacock Premium"))
        // Sold through another app: not a link into that service's own app.
        assertNull(TitleLinks.providerFor("Max Amazon Channel"))
        assertNull(TitleLinks.providerFor("Paramount+ Amazon Channel"))
        assertNull(TitleLinks.providerFor("Tubi TV"))
    }

    @Test fun netflixTitleLinksBecomeWatchLinks() {
        assertEquals("https://www.netflix.com/watch/80057281", TitleLinks.forTv("https://www.netflix.com/title/80057281"))
        assertEquals("https://www.netflix.com/watch/80057281", TitleLinks.forTv("http://netflix.com/gb/title/80057281"))
        assertEquals("https://www.hulu.com/watch/abc", TitleLinks.forTv("https://www.hulu.com/watch/abc"))
    }

    @Test fun wikidataNumbersBecomeLinksIntoEachApp() {
        val links = TitleLinks.fromWikidataIds(listOf(
            "P9751" to "umc.cmc.javg04xbn3eonbgfvnaqmodk", "P7596" to "52m6nx7HoP5F", "P13902" to "entity-05eb6a8e-90ed-4947-8c0b-e6536cbddd5f",
            "P6467" to "05eb6a8e-90ed-4947-8c0b-e6536cbddd5f", "P1874" to "80057281", "P14462" to "amzn1.dv.gti.84aa074e-d217-477f-9242-3e62c961c14b",
            "P8298" to "show/93ba22b1-833e-47ba-ae94-8ee7b9eefa9a",
        ))
        assertEquals(listOf("https://www.netflix.com/watch/80057281"), links[8])
        assertEquals("https://app.primevideo.com/detail?gti=amzn1.dv.gti.84aa074e-d217-477f-9242-3e62c961c14b", links[9]!!.first())
        // Disney+'s current kind of link is tried before its older one.
        assertEquals(listOf("https://www.disneyplus.com/browse/entity-05eb6a8e-90ed-4947-8c0b-e6536cbddd5f", "https://www.disneyplus.com/series/-/52m6nx7HoP5F"), links[337])
        assertEquals(listOf("https://www.hulu.com/series/05eb6a8e-90ed-4947-8c0b-e6536cbddd5f"), links[15])
        assertEquals(listOf("https://tv.apple.com/show/umc.cmc.javg04xbn3eonbgfvnaqmodk"), links[350])
        assertEquals("https://play.hbomax.com/show/93ba22b1-833e-47ba-ae94-8ee7b9eefa9a", links[1899]!!.first())
        // Max's old numbers open nothing now, and anything that isn't a plain number or id is left alone.
        assertTrue(TitleLinks.fromWikidataIds(listOf("P8298" to "feature/urn:hbo:feature:GXdu2VgPdq5uAuwEAADak", "P1874" to "80057281&x=1", "P7595" to "a b")).isEmpty())
    }

    @Test fun plezyPlaysTheVeryItemWhenItIsKnown() {
        fun t(type: String, key: String?, tmdb: Int?, imdb: String? = null) = app.marquee.tv.data.Title("x", app.marquee.tv.data.Source.PLEX, "X", mediaType = type, plexKey = key, tmdbId = tmdb, imdbId = imdb)
        // An episode from Continue watching: that episode on your server, not a search for a show by the wrong number.
        assertEquals("plezy://play?server=abc123&id=4411", app.marquee.tv.system.Apps.plezyLink(t("tv", "4411", null), "abc123"))
        assertEquals("plezy://play?server=abc123&id=77", app.marquee.tv.system.Apps.plezyLink(t("movie", "77", 603), "abc123"))
        // Without the server's id, or for a title Marquee only knows from TMDB: by its number, on whichever server has it.
        assertEquals("plezy://play?type=movie&tmdb=603", app.marquee.tv.system.Apps.plezyLink(t("movie", "77", 603), ""))
        assertEquals("plezy://play?type=show&imdb=tt0903747", app.marquee.tv.system.Apps.plezyLink(t("tv", null, null, "tt0903747"), "abc123"))
        assertNull(app.marquee.tv.system.Apps.plezyLink(t("tv", null, null), "abc123"))
    }
}
