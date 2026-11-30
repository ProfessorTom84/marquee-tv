package app.marquee.tv.system

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.widget.Toast
import kotlinx.coroutines.launch
import app.marquee.tv.data.AvailKind
import app.marquee.tv.data.Availability
import app.marquee.tv.data.Providers
import app.marquee.tv.data.Settings
import app.marquee.tv.data.Title

data class TvApp(val label: String, val packageName: String, val banner: Drawable?, val icon: Drawable?)

class Apps(private val context: Context) {
    private val pm = context.packageManager

    /** Optional (Watchmode key): links straight to a title inside its streaming app. */
    var titleLinks: app.marquee.tv.links.TitleLinks? = null
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)

    fun installed(): List<TvApp> {
        val tv = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val phone = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val infos = pm.queryIntentActivities(tv, 0) + pm.queryIntentActivities(phone, 0)
        return infos.distinctBy { it.activityInfo.packageName }
            .filter { it.activityInfo.packageName != context.packageName }
            .map { ri ->
                val ai = ri.activityInfo
                TvApp(
                    label = ri.loadLabel(pm).toString(),
                    packageName = ai.packageName,
                    banner = runCatching { ai.loadBanner(pm) ?: ai.applicationInfo.loadBanner(pm) }.getOrNull(),
                    icon = runCatching { ri.loadIcon(pm) }.getOrNull(),
                )
            }.sortedBy { it.label.lowercase() }
    }

    fun isInstalled(pkg: String) = runCatching { pm.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    /** Ad-free YouTube clients we know about. TizenTube Cobalt is matched by name because its package id varies by build. */
    fun youtubeAlternatives(): List<TvApp> {
        val known = setOf("com.teamsmart.videomanager.tv", "com.liskovsoft.smarttubetv.beta", "com.liskovsoft.smarttubetv")
        return installed().filter { a ->
            a.packageName in known || a.label.contains("TizenTube", true) || a.label.contains("SmartTube", true) ||
                a.packageName.contains("tizentube", true)
        }
    }

    fun preferredYouTube(s: Settings): String? =
        s.youtubePackage.takeIf { it.isNotBlank() && isInstalled(it) } ?: youtubeAlternatives().firstOrNull()?.packageName

    fun launch(pkg: String): Boolean {
        val intent = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
        if (intent == null) { toast("That app isn't installed"); return false }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }

    fun providerPackage(providerId: Int): String? =
        Providers.get(providerId)?.packages?.firstOrNull { isInstalled(it) }

    fun installedProviderIds(): Set<Int> = Providers.all.filter { p -> p.packages.any { isInstalled(it) } }.map { it.id }.toSet()

    /** Opens a YouTube video in the preferred (ad-free) client, falling back to whatever handles the link. */
    fun openYouTube(videoId: String, s: Settings) {
        val uri = Uri.parse("https://www.youtube.com/watch?v=$videoId")
        val pkg = preferredYouTube(s)
        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (pkg != null) {
            val ok = runCatching { context.startActivity(Intent(intent).setPackage(pkg)); true }.getOrDefault(false)
            if (ok) return
            launch(pkg)
            return
        }
        try { context.startActivity(intent) } catch (_: ActivityNotFoundException) { toast("No YouTube app installed") }
    }

    /** Which app plays your Plex library: Plezy when chosen (or installed, on Automatic), otherwise Plex. */
    fun plexPlayerPackage(s: Settings): String = when (s.plexPlayer) {
        "PLEX" -> Providers.PLEX_PACKAGE
        "PLEZY" -> Providers.PLEZY_PACKAGE
        else -> if (isInstalled(Providers.PLEZY_PACKAGE)) Providers.PLEZY_PACKAGE else Providers.PLEX_PACKAGE
    }

    fun plexPlayerName(s: Settings) = if (plexPlayerPackage(s) == Providers.PLEZY_PACKAGE) "Plezy" else "Plex"

    /** Plays a Plex item in Plezy through its plezy://play link. False when this Plezy doesn't take links. */
    private fun openPlezy(title: Title, s: Settings): Boolean {
        val uri = Uri.parse(plezyLink(title, s.plexMachineId) ?: return false)
        return runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(Providers.PLEZY_PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
        }.getOrDefault(false)
    }

    /** Plays a Plex item in your chosen player; opens the app if the installed version doesn't support the link. */
    fun openPlex(title: Title, s: Settings) {
        if (plexPlayerPackage(s) == Providers.PLEZY_PACKAGE) {
            if (!openPlezy(title, s)) launch(Providers.PLEZY_PACKAGE)
            return
        }
        val key = title.plexKey
        if (key != null && s.plexMachineId.isNotBlank()) {
            val uri = Uri.parse("plex://server://${s.plexMachineId}/com.plexapp.plugins.library/library/metadata/$key")
            val ok = runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(Providers.PLEX_PACKAGE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
            }.getOrDefault(false)
            if (ok) return
        }
        launch(Providers.PLEX_PACKAGE)
    }

    fun open(title: Title, a: Availability? = title.bestAvailability, s: Settings) {
        when {
            title.youtubeId != null -> openYouTube(title.youtubeId, s)
            a == null -> toast("Not available on your services yet")
            a.kind == AvailKind.PLEX -> openPlex(title, s)
            a.providerId != null -> {
                val pkg = providerPackage(a.providerId)
                if (pkg == null) toast("${a.name} isn't installed on this TV") else openInService(title, a, a.providerId, pkg)
            }
        }
    }

    /**
     * Opens the title itself inside the service's app when a link to it is known (see TitleLinks); otherwise opens
     * the app and says what to search for.
     */
    private fun openInService(title: Title, a: Availability, providerId: Int, pkg: String) {
        fun fallback() { launch(pkg); toast("Opening ${a.name}. Search for \"${title.title}\"") }
        val links = titleLinks
        if (links == null || title.tmdbId == null) return fallback()
        scope.launch {
            val urls = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { links.linksFor(title, providerId) }.getOrDefault(emptyList()) }
            for (u in urls) if (openLink(u, pkg)) return@launch
            fallback()
        }
    }

    /** Called when a title's page opens: has the link ready by the time Play is pressed. */
    fun prepare(title: Title, a: Availability?) {
        val links = titleLinks ?: return
        if (a?.providerId == null || title.tmdbId == null || title.youtubeId != null) return
        scope.launch { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { links.prepare(title) } }
    }

    /** Opens a link in one specific app, if that app says it can handle it. */
    private fun openLink(url: String, pkg: String): Boolean {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (pkg.startsWith("com.netflix")) i.putExtra("source", "30") // what Netflix's TV app expects from a launcher
        if (i.resolveActivity(pm) == null) return false
        return runCatching { context.startActivity(i); true }.getOrDefault(false)
    }

    /**
     * Opens a web page as its site serves it: in the TV's browser app when there is one (your own browser, set up
     * your way), otherwise in Android's built-in web view. Google TV's placeholder that only says "no app can open
     * this" doesn't count as a browser.
     */
    fun openWebPage(url: String) {
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val handler = view.resolveActivity(pm)?.packageName
        val real = handler != null && handler != context.packageName && !handler.contains("stubs") && handler != "android"
        if (real && runCatching { context.startActivity(view); true }.getOrDefault(false)) return
        runCatching { app.marquee.tv.news.WebPageActivity.start(context, url) }.onFailure { toast("Couldn't open the page") }
    }

    /** Opens Google TV's own settings (or a specific page of them). */
    fun openSystemSettings(action: String = android.provider.Settings.ACTION_SETTINGS) {
        val ok = runCatching { context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)
        if (!ok) runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_LONG).show()

    companion object {
        /**
         * Plezy's link for a Plex item (its README, "plezy:// links"). The item itself on your server when Marquee
         * knows it, so an episode from Continue watching resumes that episode; otherwise the movie or show by its
         * TMDB or IMDb number, which Plezy looks up on whichever server has it (a show resumes at the next episode).
         */
        fun plezyLink(title: Title, machineId: String): String? {
            val kind = if (title.mediaType == "tv") "show" else "movie"
            val params = when {
                title.plexKey != null && machineId.isNotBlank() -> listOf("server=$machineId", "id=${title.plexKey}")
                title.tmdbId != null -> listOf("type=$kind", "tmdb=${title.tmdbId}")
                title.imdbId != null && Regex("tt\\d+").matches(title.imdbId) -> listOf("type=$kind", "imdb=${title.imdbId}")
                else -> return null
            }
            return "plezy://play?" + params.joinToString("&")
        }

        val stockLaunchers = setOf(
            "com.google.android.apps.tv.launcherx", "com.google.android.tvlauncher", "com.google.android.leanbacklauncher",
        )
        @Suppress("unused")
        fun pmFlags() = PackageManager.GET_META_DATA
    }
}
