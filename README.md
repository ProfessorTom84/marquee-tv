# Marquee — an ad-free launcher for Google TV

Marquee replaces the Google TV home screen with one built around what you already pay for:

- **No ads, no sponsored rows, no rentals or purchases.** Every pick is on your Plex, included in a subscription you have, or genuinely free. Ad-supported tiers are never recommended.
- **News, read on the TV:** headlines by category (Local, State, National, Economy, Politics, Tech and Business), each with its picture (a story without one isn't shown). Local comes from the nearest CBS newsroom plus a news search for your city (and, around New York, from WNYC's newsroom, Gothamist, first), State from a search for your state. The national rows lead with public media (NPR, PBS NewsHour, Marketplace's written stories, ProPublica, Stateline, KFF Health News), then CNN, NBC, CBS, ABC, the Guardian, Ars Technica and TechCrunch, and each row takes a story from every outlet in turn rather than from whichever publishes most. Marketplace's site turns Marquee's reader away, so its stories are listed by headline, picture and opening lines, and OK opens the story's own page (in the TV's browser, or Android's built-in web view). Fox (national and local stations) and the BBC are never shown, including in the Local and State searches. The New York Times joins each national row when you add its free API key on the phone setup page (developer.nytimes.com, "Top Stories API"): its headlines with their pictures and the summary the Times publishes for each. Marquee never fetches the stories themselves; pressing OK on one opens its own page at nytimes.com, in the TV's browser app if you have one installed, otherwise in Android's built-in web view, exactly as the site serves it. The Economist is not included: it publishes nothing to read without a subscription. Marquee opens every story in the background first and only lists the ones that read properly, so each one opens in full on the TV, with its photos. Marquee always identifies itself to news sites and never works around one that turns it away; those stories are simply left out.
- **Three home styles:** Dashboard (weather and news headlines up top, your picks below), Cinematic (full-screen title with ad-free trailer previews), and Ambient (artwork, big clock). It can switch automatically by time of day.
- **A sky with something alive in it:** the sky behind everything follows your real weather, sun and moon. The forecast comes from Open-Meteo, and from MET Norway whenever Open-Meteo is down or overloaded, so the weather card doesn't sit empty. Every minute or two something crosses it and is gone, drawn as itself rather than as a shadow: a cardinal, a blue jay, a robin, goldfinches or chickadees (whichever the season brings), a flock of sparrows, crows, Canada geese in a V, a red-tailed hawk circling, a squirrel out along a branch that dips into view under its weight; starlings and bats around sunset; a barn owl, and bats picked out pale against the night, after dark. Each is lit by the hour, and what turns up depends on the season and the weather (butterflies only in the warm months, nothing in a storm). Settings → Weather → *Birds and wildlife* turns it off.
- **Your choice of screensaver:** Google TV's own (Google Photos, art…) or Marquee Ambient, for both idle time and Back on the home screen. Settings shows which one Android will actually run and puts it right if it's out of step. Home closes either one and takes you back to Marquee.
- **A feed built around your services, with the best of your Plex:**
  - **For you** mixes about 50% your services, 20% Plex, 15% YouTube and 15% continue watching, and never shows the same service twice in a row.
  - **A row for each service** ("New on Netflix", "Popular on Max", "Top 10 on Disney+"). Two or three services rotate in each time you come home, taking turns so no service takes over.
  - **"Because you watched…"** takes something you finished on Plex and finds similar titles on Netflix, Hulu and your other services.
  - **Mood and genre rows** ("Easy comedies", "Gripping thrillers", "Under 90 minutes"…) mix all your services; Plex fills gaps instead of leading.
  - **Plex gets two rows:** Continue watching, and one rotating **From your Plex** row (Plex's own hubs, a collection spotlight and recently added, merged), which favours new and unwatched titles.
  - **Feed balance** (Settings → Your services, or the phone setup page): More Plex, Balanced or More services.
  - **Your own row order** (Settings → Home rows): move row groups earlier or later, or hide them. "For you" always comes first; "Back to Marquee's mix" restores the default.
- **Play opens the title itself** in Netflix, Prime Video, Disney+, Hulu, Apple TV and Max. Marquee finds the title's number on that service from Wikidata (free, no key), and from Watchmode as well when you add its free key, which covers more titles and services. When neither knows the title, Marquee opens the app and tells you what to search for.
- **A title's page that uses the whole screen:** the art, with the title and Play along the bottom, who made it, what your Plex copy is like and when it would end if you started now beside it, and the first row already showing underneath.
- **TizenTube (or SmartTube) instead of YouTube:** your preferred YouTube app replaces YouTube everywhere, including the remote's YouTube button. "New from your subscriptions" opens there.
- **Ribbons that change over time:**
  - **Seasonal and holiday ribbons:** Halloween, Thanksgiving, Christmas, New Year's, Valentine's, awards season, May the 4th, summer, back to school and Friday the 13th.
  - **Weather ribbons:** rainy-night comfort picks and snow days.
  - **Time-of-week ribbons:** Friday movie night, easy Sunday, and short episodes before bed.
  - **How seasonal picks are chosen:** your own Plex collections by name (e.g. "Halloween"), then library titles tagged on TMDB (e.g. *halloween*), then genres, then titles included with your services.
- **Plezy support:** play your Plex library in Plezy instead of the Plex app, using Plezy's `plezy://play` links (a recent Plezy is needed; older ones just open). An episode from Continue watching resumes that episode. It can also open Plezy wherever the Plex app would open.
- **"What should we watch?"** A mood, length and type picker. It uses plain filters and ratings, no AI.
- **Performance check** (Settings → Performance check): about 42 seconds in five steps (hands off, hands off again with the sky full of birds, then scrolling as normal, with the sky off, and with plain cards). Marquee reports how smooth it was, what the sky, its wildlife and the card effects cost the graphics chip, whether Android has optimised it since the last update, plus the device, its temperature and memory. The result also shows on the phone setup page.

No AI is used anywhere in this version.

---

## Updates (automatic, from GitHub)

Marquee updates itself from this repo's **Releases**:

1. Bump `versionName` / `versionCode` in `app/build.gradle.kts` and push to `main`. That's all: no tag needed.
2. The **Release** workflow notices the new version, tests, builds and signs the APK (the signing key is the `MARQUEE_KEYSTORE_B64` secret, never committed) and publishes it as release `v<version>`, creating the tag. Pushes that don't change the version don't release anything. (Pushing a `v*` tag, or creating a release on github.com, also still works.)
3. Each TV checks every few hours with its read-only token, verifies the APK is Marquee signed with the same key and newer, then installs it **overnight while the TV is idle** (around 2:30–5 AM, so Android can optimise it before you next watch; after two days of waiting it takes the next idle moment). Settings → Updates shows the status and has *Check now* / *Install now*.

Each TV needs, once: the repo name and a fine-grained, read-only token (this repo only, *Contents: Read*) on its phone setup page, and Marquee installed with itself as installer (`pm install -i app.marquee.tv`) so updates need no confirmation.

**Keep a backup of `marquee-release.jks`.** Without the same key, TVs can't accept updates.

## Adding another TV

Install as below, then copy your whole setup from an existing TV (Plex, keys, services, preferences):

```bash
curl -s http://<TV1-IP>:8765/s/<TV1-code>/export > marquee-settings.json
curl -s --data-binary @marquee-settings.json http://<TV2-IP>:8765/s/<TV2-code>/import
```

(Each TV's code is in its phone setup link: Settings → Accounts & setup.)

---

## 1. Install on your Google TV Streamer

1. On the TV: **Settings → System → About → Android TV OS build**. Click it 7 times to turn on Developer options.
2. **Settings → System → Developer options → USB debugging / Wireless debugging:** turn it on. Note the TV's IP address (**Settings → Network**).
3. On a computer with [Android platform-tools](https://developer.android.com/tools/releases/platform-tools):

```bash
adb connect <TV-IP>:5555          # accept the prompt on the TV
adb install -r marquee-0.2.0.apk
```

Alternatively, copy the APK to the TV with an app like "Send Files to TV" and open it with a file manager.

## 2. Grant the two permissions (one time)

Google TV hides these settings, so grant them with adb:

```bash
# Watch-time stats on the dashboard
adb shell appops set app.marquee.tv GET_USAGE_STATS allow

# Home-button takeover and YouTube redirect
adb shell settings put secure enabled_accessibility_services app.marquee.tv/.system.MarqueeAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

Marquee's accessibility service never reads screen content. It only notices which app came to the front.

Recommended: let Marquee keep the TV's screensaver in step with your choice in Marquee (Settings → Home style → Screensaver: Google TV's, such as Google Photos, or Marquee Ambient). This also lets Marquee switch its Home-button service back on after an update:

```bash
adb shell pm grant app.marquee.tv android.permission.WRITE_SECURE_SETTINGS
```

Without it, Settings → Home style shows which screensaver Android will run when idle and the command to change it.

## 3. Set up from your phone

Open Marquee → **Settings → Accounts & setup** and scan the QR code. Your phone and TV need to be on the same Wi-Fi. Then fill in:

| What | Where to get it | Needed for |
|---|---|---|
| Your services | tick the ones you pay for | everything |
| TMDB key (free) | themoviedb.org → Settings → API | trending, where to watch, artwork |
| OMDb key (optional, free tier) | omdbapi.com | IMDb and Rotten Tomatoes scores |
| Watchmode key (optional, free tier) | api.watchmode.com | Play opens the title itself inside Netflix and other apps |
| City | type it | weather |
| Google OAuth client (TVs and Limited Input devices) + secret | Google Cloud console → enable **YouTube Data API v3** → Credentials | "New from your subscriptions" |
| Preferred YouTube app | dropdown (TizenTube is detected automatically) | YouTube redirect |

Then, on the TV:

- **Link Plex:** go to Settings → Accounts & setup → Link Plex and enter the code at plex.tv/link.
- **Sign in to YouTube:** go to Settings → Accounts & setup → Sign in with Google and enter the code at google.com/device.

## 4. Using it

- **Plex player:** Settings → Home button & players → "Play my Plex library in". Choose Automatic, Plezy or Plex. Automatic uses Plezy when it's installed.
- **Home styles:** Settings → Home style. Turn on "Switch automatically" for Dashboard in the morning, Cinematic in the evening, and Ambient when idle.
- **Profiles:** the round avatar button switches profiles. Kid-safe profiles show only family titles and hide YouTube.
- **Trailer previews (Cinematic):** rest on a Plex title for about 2.5 seconds. Press ⏯ for sound, or OK for details.
- **Detail page:** the "Best way to watch" panel ranks your Plex copy first by picture and sound quality, then your included services.

---

## Known limits

- **Opening streaming titles:** with a Watchmode key, Play opens the title inside the service's app. It depends on the app accepting the link, which most do; if one doesn't, or Watchmode doesn't know the title, Marquee opens the app and shows the title name to search for. Watchmode's dedicated Android TV links are only on its paid plans, so the free plan uses its regular app and web links.
- **Plex deep link:** playback in the Plex app uses a deep link. If your Plex app version ignores it, Marquee opens Plex instead.
- **Plezy links:** opening a title directly uses Plezy's `plezy://play` links. These are only in recent Plezy versions; older ones simply open the app.
- **Seasonal ribbons:** a ribbon only appears once it has at least four titles. With a small library and few services, some seasons may not show up.
- **Trailer previews:** these only auto-play from your Plex server, because they're guaranteed ad-free there. Other trailers open in your preferred YouTube app.
- **Home-button takeover:** this relies on the accessibility service. A future Google TV update could change how well that works. If it breaks, map the Home button with a button-remapping app as a fallback.
- **YouTube watch history:** the YouTube API doesn't share it, so the YouTube share of watch time comes from app usage instead.

## Building from source

Requirements: JDK 17+ and the Android SDK (platform 35).

```bash
./gradlew assembleRelease        # app/build/outputs/apk/release/app-release.apk
./gradlew testDebugUnitTest      # logic tests, screenshot tests, and the home screen driven by remote on a simulated TV
./gradlew recordPaparazziDebug   # renders UI screenshots to app/src/test/snapshots
```

The release build is signed with a development key, `app/marquee-release.jks` (password `marquee-dev`). **Before you sell or distribute it, create your own key** and set `MARQUEE_STORE_PASSWORD` and `MARQUEE_KEY_PASSWORD`.

### Code map

```
app/src/main/java/app/marquee/tv/
  data/        Settings store, models, streaming-service catalog
  plex/        Plex PIN sign-in, server discovery, library, artwork, trailers
  tmdb/        Trending, discover-by-service, where-to-watch (no rent/buy), artwork, OMDb ratings
  youtube/     Google device sign-in, new uploads from subscriptions
  stats/       Weekly watch time from Android usage stats
  recs/        Ranking (no AI), detail page "best way to watch", search
  setup/       Phone setup web page + QR codes
  system/      Accessibility service (home takeover, YouTube redirect), screensaver, boot
  ui/          Compose for TV: Dashboard, Cinematic, Ambient, Detail, News, Search, Settings
```

Fonts: Manrope and Instrument Serif, both under the SIL Open Font License (see `OFL-fonts.txt`).
