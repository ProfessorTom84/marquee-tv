package app.marquee.tv.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import app.marquee.tv.Nav
import app.marquee.tv.Screen
import app.marquee.tv.data.AvailKind
import app.marquee.tv.data.Availability
import app.marquee.tv.data.Source
import app.marquee.tv.data.Title
import app.marquee.tv.player.TrailerActivity
import app.marquee.tv.plex.PlexRepo
import app.marquee.tv.recs.DetailData
import app.marquee.tv.tmdb.Person
import app.marquee.tv.ui.MarqueeVm
import app.marquee.tv.ui.components.BakedBackdrop
import app.marquee.tv.ui.components.CalmScroll
import app.marquee.tv.ui.components.Focusable
import app.marquee.tv.ui.components.MediaRow
import app.marquee.tv.ui.components.PillButton
import app.marquee.tv.ui.components.RatingChip
import app.marquee.tv.ui.components.SectionHeader
import app.marquee.tv.ui.components.glass
import app.marquee.tv.ui.screens.ChoiceChip
import app.marquee.tv.ui.theme.C
import app.marquee.tv.ui.theme.T
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A title's page. The first screen is the art with everything about the title set along its bottom edge: what it
 * is and the button that plays it on the left, who made it and what your copy is like on the right, and the top of
 * the next row showing underneath so it's plain there is more. Scrolling brings episodes (with your progress), the
 * cast, more like this, and Plex's related rows.
 */
@Composable
fun DetailScreen(vm: MarqueeVm, nav: Nav, initial: Title) {
    val s by vm.settings.collectAsState()
    var data by remember(initial.id) { mutableStateOf<DetailData?>(null) }
    var loading by remember(initial.id) { mutableStateOf(true) }
    val ctx = LocalContext.current
    LaunchedEffect(initial.id) {
        data = runCatching { vm.detail(initial) }.getOrNull()
        loading = false
    }
    val t = data?.title ?: initial
    val ways = data?.ways ?: initial.availability
    // Have the link into Netflix, Prime Video… ready before Play is pressed.
    LaunchedEffect(t.tmdbId, ways.firstOrNull()) { vm.app.apps.prepare(t, ways.firstOrNull()) }
    val now by produceState(java.time.LocalTime.now()) { while (true) { kotlinx.coroutines.delay(30_000); value = java.time.LocalTime.now() } }
    val showKey = data?.showKey
    DetailPage(
        t, data, ways, loading, now,
        backdrop = { BakedBackdrop(t.backdropUrl, detailScrims, grain = 0.06f) },
        episodes = if (showKey != null) { { Episodes(vm, showKey, t) } } else null,
        onPlay = { w -> vm.app.apps.open(t, w, s) },
        onTrailer = { data?.trailerUrl?.let { TrailerActivity.start(ctx, it) } ?: data?.trailerYoutube?.let { vm.app.apps.openYouTube(it, s) } },
        onOpen = { x -> if (x.youtubeId != null) vm.app.apps.openYouTube(x.youtubeId, s) else nav.go(Screen.Detail(x)) },
    )
}

/** Dark along the left and the bottom, where the words are; the art is left clear top and right. */
val detailScrims = listOf(
    Brush.horizontalGradient(0f to Color(0xE607060B), 0.4f to Color(0x9907060B), 0.68f to Color(0x2607060B), 1f to Color(0x4D07060B)),
    Brush.verticalGradient(0.3f to Color.Transparent, 0.72f to Color(0xCC07060B), 0.95f to C.Ink),
)

/** How much of the first screen the title takes; the rest shows the top of the first row. */
private val HeroHeight = 438.dp

@Composable
fun DetailPage(
    t: Title, data: DetailData?, ways: List<Availability>, loading: Boolean, now: java.time.LocalTime,
    backdrop: @Composable () -> Unit,
    episodes: (@Composable () -> Unit)?,
    onPlay: (Availability) -> Unit, onTrailer: () -> Unit, onOpen: (Title) -> Unit,
) {
    val best = ways.firstOrNull()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val playFocus = remember { FocusRequester() }
    val hasTrailer = data?.trailerUrl != null || data?.trailerYoutube != null
    // Focus starts on Play (or Trailer, when there is nothing to play). That button can arrive a moment after the
    // page does, so focus is asked for when it appears, once.
    var focusGiven by remember { mutableStateOf(false) }
    LaunchedEffect(best != null || hasTrailer) {
        if ((best != null || hasTrailer) && !focusGiven) focusGiven = runCatching { playFocus.requestFocus() }.isSuccess
    }

    Box(Modifier.fillMaxSize()) {
        backdrop()
        // As you scroll into the rows, the art dims so they read cleanly.
        Box(Modifier.fillMaxSize().graphicsLayer {
            alpha = if (list.firstVisibleItemIndex > 0) 1f else (list.firstVisibleItemScrollOffset / 300f).coerceIn(0f, 1f)
            compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
        }.background(Color(0xCC07060B)))

        CalmScroll {
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                item("hero") {
                    Row(
                        Modifier.fillMaxWidth().height(HeroHeight).padding(horizontal = 48.dp)
                            // Coming back up to Play shows the whole title again, not just the buttons.
                            .onFocusChanged { if (it.hasFocus && (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0)) scope.launch { list.animateScrollToItem(0) } },
                        horizontalArrangement = Arrangement.spacedBy(40.dp), verticalAlignment = Alignment.Bottom,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(eyebrow(best, t), style = T.eyebrow)
                            if (t.logoUrl != null) AsyncImage(t.logoUrl, t.title, Modifier.height(112.dp).widthIn(max = 440.dp), contentScale = ContentScale.Fit, alignment = Alignment.BottomStart)
                            else Text(t.title, style = T.serif(if (t.title.length > 18) 52.sp else 76.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                RatingChip(t.ratingLabel)
                                t.badge?.takeIf { it.startsWith("RT ") }?.let { RatingChip(it) }
                                Text(
                                    listOfNotNull(
                                        t.badge?.takeIf { t.isPartOfShow }, // "S2 E5", from Continue watching
                                        t.year.ifBlank { null },
                                        if (t.mediaType == "tv") data?.seasonCount?.let { if (it == 1) "1 season" else "$it seasons" } else t.runtimeMin?.let(::duration),
                                        t.contentRating.ifBlank { null },
                                    ).joinToString(" · "),
                                    style = T.sans(11.sp, FontWeight.SemiBold, Color(0xFFE2D6C6)), modifier = Modifier.padding(start = 2.dp),
                                )
                            }
                            Text(t.overview, style = T.sans(13.sp, color = Color(0xFFEFE6DA)).copy(lineHeight = 19.sp), maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 540.dp))
                            val left = timeLeft(t)
                            if (left != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.width(200.dp).height(4.dp).clip(CircleShape).background(Color(0x40FFFFFF))) {
                                    Box(Modifier.fillMaxWidth((t.progress ?: 0f).coerceIn(0f, 1f)).height(4.dp).background(C.Amber))
                                }
                                Text("${duration(left)} left", style = T.sans(10.sp, FontWeight.Bold, C.AmberSoft))
                            }
                            Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (best != null) PillButton(
                                    when (best.kind) {
                                        AvailKind.PLEX -> (if ((t.progress ?: 0f) > 0.02f) "Resume" else "Play") + if (best.quality.contains("4K")) " in 4K" else ""
                                        else -> "Play on ${best.name}"
                                    },
                                    Modifier.focusRequester(playFocus), primary = true, height = 42.dp,
                                    icon = { Icon(Icons.Filled.PlayArrow, null, Modifier.size(16.dp), tint = Color(0xFF120D08)) },
                                ) { onPlay(best) }
                                if (hasTrailer) PillButton(
                                    "Trailer", height = 42.dp, modifier = if (best == null) Modifier.focusRequester(playFocus) else Modifier,
                                    icon = { Icon(Icons.Filled.PlayArrow, null, Modifier.size(13.dp)) }, onClick = onTrailer,
                                )
                                // Everything here is already free to you, so no "best way" box: just the other places it's included.
                                val others = ways.drop(1)
                                if (others.isNotEmpty()) {
                                    Text("Also on", style = T.small, modifier = Modifier.padding(start = 8.dp))
                                    others.forEach { w -> PillButton(if (w.kind == AvailKind.PLEX) "Your Plex" else w.name, height = 32.dp) { onPlay(w) } }
                                }
                            }
                            if (ways.isEmpty() && !loading) {
                                val elsewhere = data?.elsewhere ?: t.elsewhere
                                Text(
                                    if (elsewhere.isNotEmpty()) "Not on your services. Streaming on ${elsewhere.joinToString(", ")}."
                                    else "Not on your services right now.", style = T.small,
                                )
                            }
                        }
                        Facts(facts(t, data, best, now), Modifier.width(268.dp))
                    }
                }
                if (episodes != null) item("episodes") { episodes() }
                val people = data?.people.orEmpty()
                if (people.isNotEmpty()) item("cast") { Cast(people, data?.director) }
                val more = data?.moreLikeThis.orEmpty()
                if (more.isNotEmpty()) item("more") {
                    Column {
                        SectionHeader("More like this", "Similar picks on your Plex and your services", Modifier.padding(start = 48.dp))
                        MediaRow(more, 200.dp, 112.dp, onFocus = {}, onClick = onOpen)
                    }
                }
                data?.rows.orEmpty().forEach { (name, items) ->
                    item("row:$name") {
                        Column {
                            SectionHeader(name, modifier = Modifier.padding(start = 48.dp))
                            MediaRow(items, 170.dp, 96.dp, onFocus = {}, onClick = onOpen)
                        }
                    }
                }
                if (loading) item("loading") { Text("Finding the cast and more like this…", style = T.small, modifier = Modifier.padding(start = 48.dp)) }
            }
        }
    }
}

private fun duration(min: Int) = if (min >= 60) "${min / 60}h ${min % 60}m" else "${min}m"

/** Minutes still to watch, for something you're part-way through. */
private fun timeLeft(t: Title): Int? {
    val p = t.progress?.takeIf { it > 0.02f && it < 0.98f } ?: return null
    return t.runtimeMin?.let { (it * (1f - p)).toInt().coerceAtLeast(1) }
}

/**
 * The facts beside the title: who made it, what kind of thing it is, what your copy is like and when it would end
 * if you pressed Play now. Whatever isn't known is left out; with nothing known the panel isn't drawn.
 */
internal fun facts(t: Title, data: DetailData?, best: Availability?, now: java.time.LocalTime): List<Pair<String, String>> = buildList {
    data?.director?.let { add((if (it.role == "Creator") "Created by" else "Directed by") to it.name) }
    val cast = data?.people?.map { it.name }?.ifEmpty { null } ?: t.cast
    if (cast.isNotEmpty()) add("Starring" to cast.take(3).joinToString(", "))
    if (t.genres.isNotEmpty()) add("Genres" to t.genres.take(3).joinToString(", "))
    if (best?.kind == AvailKind.PLEX && best.quality.isNotEmpty()) add("Your copy" to best.quality.joinToString(" · "))
    val minutes = if (t.mediaType == "tv" && !t.isPartOfShow) null else timeLeft(t) ?: t.runtimeMin
    if (minutes != null && best != null) add("Start now" to "Ends at ${now.plusMinutes(minutes.toLong()).format(java.time.format.DateTimeFormatter.ofPattern("h:mm a"))}")
}

@Composable
private fun Facts(rows: List<Pair<String, String>>, modifier: Modifier = Modifier) {
    if (rows.isEmpty()) return
    Column(modifier.glass(RoundedCornerShape(16.dp), tint = Color(0x8C0D0B12)).padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(11.dp)) {
        rows.forEach { (label, value) ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label.uppercase(), style = T.label)
                Text(value, style = T.sans(12.sp, FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun eyebrow(best: Availability?, t: Title): String = when (best?.kind) {
    AvailKind.PLEX -> "ON YOUR PLEX"
    AvailKind.INCLUDED -> "INCLUDED WITH ${best.name.uppercase()}"
    AvailKind.FREE, AvailKind.WITH_ADS -> "FREE ON ${best.name.uppercase()}"
    null -> if (t.isElsewhere) "NOT ON YOUR SERVICES" else ""
}

// ---------------- Seasons & episodes (from your Plex, with your progress) ----------------

@Composable
private fun Episodes(vm: MarqueeVm, showKey: String, show: Title) {
    val s by vm.settings.collectAsState()
    val seasons by produceState(emptyList<PlexRepo.Season>(), showKey) { value = withContext(Dispatchers.IO) { vm.app.plex.seasons(showKey) } }
    if (seasons.isEmpty()) return
    // Open on the season you're in the middle of (the first with unwatched episodes).
    var chosen by remember(seasons) { mutableStateOf(seasons.firstOrNull { it.watched < it.episodes } ?: seasons.last()) }
    val episodes by produceState(emptyList<PlexRepo.Episode>(), chosen.key) { value = withContext(Dispatchers.IO) { vm.app.plex.episodes(chosen.key) } }
    val row = rememberLazyListState()
    LaunchedEffect(episodes) {
        val next = episodes.indexOfFirst { !it.watched }
        if (next > 0) row.scrollToItem(next)
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader("Episodes", "${chosen.title} · ${chosen.watched} of ${chosen.episodes} watched", Modifier.padding(start = 48.dp))
        if (seasons.size > 1) LazyRow(contentPadding = PaddingValues(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(seasons, key = { _, x -> x.key }) { _, x ->
                ChoiceChip((if (x.index == 0) "Specials" else "Season ${x.index}") + if (x.episodes > 0 && x.watched >= x.episodes) "  ✓" else "", x.key == chosen.key) { chosen = x }
            }
        }
        LazyRow(state = row, contentPadding = PaddingValues(horizontal = 48.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            itemsIndexed(episodes, key = { _, e -> e.key }) { _, e ->
                EpisodeCard(e) {
                    vm.app.apps.openPlex(Title(id = "plex:${e.key}", source = Source.PLEX, title = show.title, mediaType = "tv", plexKey = e.key), s)
                }
            }
        }
    }
}

@Composable
private fun EpisodeCard(e: PlexRepo.Episode, onClick: () -> Unit) {
    Focusable(Modifier.width(230.dp), onClick = onClick) { f ->
        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
            val shape = RoundedCornerShape(10.dp)
            Box(
                Modifier.fillMaxWidth().height(129.dp).graphicsLayer { val k = if (f) 1.05f else 1f; scaleX = k; scaleY = k }
                    .clip(shape).background(Color(0x22FFFFFF)).border(if (f) 2.dp else 0.dp, if (f) Color(0xF2FFF0DC) else Color.Transparent, shape),
            ) {
                if (e.thumb != null) AsyncImage(e.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color(0xB3000000))))
                Text("E${e.index}", style = T.sans(11.sp, FontWeight.ExtraBold), modifier = Modifier.align(Alignment.BottomStart).padding(9.dp))
                e.minutes?.let { Text("${it}m", style = T.sans(10.sp, FontWeight.Bold, C.TextDim), modifier = Modifier.align(Alignment.BottomEnd).padding(9.dp)) }
                if (e.watched) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(20.dp).clip(CircleShape).background(Color(0xCC1E2A20)), contentAlignment = Alignment.Center) {
                    Text("✓", style = T.sans(11.sp, FontWeight.ExtraBold, C.Good))
                }
                e.progress?.let { p ->
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x40FFFFFF))) {
                        Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).height(3.dp).background(C.Amber))
                    }
                }
            }
            Text(e.title, style = T.sans(11.sp, FontWeight.Bold, if (f) C.Text else C.TextDim), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (f && e.summary.isNotBlank()) Text(e.summary, style = T.small, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ---------------- Cast ----------------

@Composable
private fun Cast(people: List<Person>, director: Person?) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader("Cast & crew", modifier = Modifier.padding(start = 48.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            val all = listOfNotNull(director) + people
            itemsIndexed(all, key = { i, p -> "${p.id}:$i" }) { _, p ->
                Focusable(Modifier.width(96.dp), onClick = {}) { f ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            Modifier.size(78.dp).graphicsLayer { val k = if (f) 1.08f else 1f; scaleX = k; scaleY = k }
                                .clip(CircleShape).background(Color(0xFF2A2433)).border(if (f) 2.dp else 1.dp, if (f) C.Amber else C.Stroke, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(p.name.split(' ').mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString(""), style = T.sans(18.sp, FontWeight.Bold, C.TextDim))
                            if (p.photoUrl != null) AsyncImage(p.photoUrl, p.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        }
                        Text(p.name, style = T.sans(10.sp, FontWeight.Bold), maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Text(p.role, style = T.sans(9.sp, color = C.TextDim), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
