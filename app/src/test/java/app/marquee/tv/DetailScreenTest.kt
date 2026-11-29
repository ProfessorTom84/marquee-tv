package app.marquee.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import app.marquee.tv.data.AvailKind
import app.marquee.tv.data.Availability
import app.marquee.tv.data.Source
import app.marquee.tv.data.Title
import app.marquee.tv.recs.DetailData
import app.marquee.tv.tmdb.Person
import app.marquee.tv.ui.detail.DetailPage
import app.marquee.tv.ui.detail.detailScrims
import app.marquee.tv.ui.detail.facts
import app.marquee.tv.ui.theme.MarqueeTheme
import com.android.resources.Density
import com.android.resources.ScreenOrientation
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** A title's page as it opens: the first screen, before anything is scrolled. */
class DetailScreenTest {
    @get:Rule
    val paparazzi = Paparazzi(
        deviceConfig = DeviceConfig.PIXEL_5.copy(
            screenWidth = 1920, screenHeight = 1080, xdpi = 320, ydpi = 320,
            density = Density.XHIGH, orientation = ScreenOrientation.LANDSCAPE, softButtons = false,
        ),
        maxPercentDifference = 1.0,
        environment = app.cash.paparazzi.detectEnvironment().copy(compileSdkVersion = 34),
    )

    private val plex = Availability(AvailKind.PLEX, "Living Room", quality = listOf("4K", "Dolby Vision", "Dolby Atmos"), score = 115)
    private val netflix = Availability(AvailKind.INCLUDED, "Netflix", 8, score = 50)
    private val movie = Title(
        "m", Source.PLEX, "Dune: Part Two", year = "2024", runtimeMin = 166, contentRating = "PG-13", ratingLabel = "IMDb 8.5", badge = "RT 92%",
        genres = listOf("Science Fiction", "Adventure"), availability = listOf(plex, netflix), progress = 0.4f,
        overview = "Paul Atreides unites with Chani and the Fremen while seeking revenge against the conspirators who destroyed his family. " +
            "Facing a choice between the love of his life and the fate of the universe, he must prevent a terrible future only he can foresee.",
    )
    private val people = listOf("Timothée Chalamet" to "Paul Atreides", "Zendaya" to "Chani", "Rebecca Ferguson" to "Jessica", "Javier Bardem" to "Stilgar",
        "Josh Brolin" to "Gurney Halleck", "Austin Butler" to "Feyd-Rautha", "Florence Pugh" to "Princess Irulan", "Dave Bautista" to "Rabban")
        .mapIndexed { i, (n, r) -> Person(i, n, r, null) }
    private val data = DetailData(movie, movie.availability, "trailer", null, emptyList(), emptyList(), people, Person(99, "Denis Villeneuve", "Director", null))
    private val evening = java.time.LocalTime.of(20, 5)

    private fun page(t: Title, d: DetailData?, loading: Boolean = false) = paparazzi.snapshot {
        MarqueeTheme {
            DetailPage(
                t, d, d?.ways ?: t.availability, loading, evening,
                // A stand-in for the artwork (the test has no network): light, so the scrims have something to darken.
                backdrop = {
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFFB8793E), Color(0xFFE6B877), Color(0xFF7C8DA8)))))
                    detailScrims.forEach { Box(Modifier.fillMaxSize().background(it)) }
                },
                episodes = null, onPlay = {}, onTrailer = {}, onOpen = {},
            )
        }
    }

    @Test fun movieOnPlex() = page(movie, data)

    /** A title only on a service, while the cast and the rows are still on their way. */
    @Test fun movieOnAService() = page(movie.copy(availability = listOf(netflix), progress = null, cast = emptyList()), null, loading = true)

    @Test fun factsSayWhatIsKnown() {
        assertEquals(
            listOf("Directed by" to "Denis Villeneuve", "Starring" to "Timothée Chalamet, Zendaya, Rebecca Ferguson", "Genres" to "Science Fiction, Adventure",
                "Your copy" to "4K · Dolby Vision · Dolby Atmos", "Start now" to "Ends at 9:44 PM"), // 99 of 166 minutes left
            facts(movie, data, plex, evening),
        )
        // A show has no single running time; an unknown title says nothing rather than something made up.
        assertEquals(emptyList<Pair<String, String>>(), facts(Title("x", Source.STREAMING, "X", mediaType = "tv", runtimeMin = 50), null, netflix, evening))
    }
}
