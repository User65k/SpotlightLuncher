# platform/

The adapters, `:platform`: the domain's ports implemented on Android APIs (PackageManager,
SharedPreferences, the system clock and its broadcasts, files), and the images the screens show.
Only `:app` depends on this module; `AppGraph` there creates the adapters, and the features see the
ports only, so a screen can't call an Android data API or create an adapter itself. Why, and the
rules adapters follow: [`../docs/ARCHITECTURE.md`](../docs/ARCHITECTURE.md).

| | |
|---|---|
| Namespace | `com.luncher.launcher.platform` (its R class); the code is in a package per `:domain` topic |
| Depends on | `:domain`, `:ui` (the colors an image is drawn in) |

## Layout

```
platform/
├── build.gradle.kts              luncher.android.library; its dependencies
└── src/
    ├── main/
    │   ├── AndroidManifest.xml   package visibility (below)
    │   ├── java/com/luncher/launcher/
    │   │   ├── appearance/
    │   │   │   └── PreferencesAppearanceSettings.kt AppearanceSettings on SharedPreferences: a key per option, and its stored form; the wallpaper's picture
    │   │   ├── apps/
    │   │   │   ├── PackageManagerInstalledApps.kt   InstalledApps on PackageManager, and LauncherApps for when apps change
    │   │   │   ├── PreferencesAppArrangements.kt    AppArrangements on SharedPreferences: grid, hidden apps and two ordered favorites lines
    │   │   │   ├── PreferencesAppCustomizations.kt  AppCustomizations on SharedPreferences: a file of its own, a JSON object per app (its name; its tile's picture, framing and look)
    │   │   │   ├── PackageManagerAppInfoScreen.kt   AppInfoScreen on PackageManager: whether an activity takes the intent App info starts
    │   │   │   ├── BannerImages.kt                  AppImages<Bitmap>: draws an app's own Banner into a bitmap of the tile's size
    │   │   │   ├── CachedBannerImages.kt            AppImages<Bitmap> in front of BannerImages: each app's own image kept in a file for the next start
    │   │   │   └── FilePreparedTiles.kt             PreparedTiles<Bitmap>: each tile's picture of the library drawn from its working copy in a job, kept in filesDir with its shape, read on the main thread
    │   │   ├── clock/
    │   │   │   └── AndroidClock.kt                  Clock on the system time, settings and time broadcasts
    │   │   ├── content/
    │   │   │   ├── TvProviderContent.kt             TvContent: searchable preview channels and visible programs, read only in a cancellable job
    │   │   │   ├── PreferencesContentSettings.kt    ContentSettings: separate opt-ins, Watch Next filters, channel choices, row order and local program removals
    │   │   │   ├── UriContentArtwork.kt             ContentArtwork<Bitmap>: one bounded local or remote image per job, with bounded memory and encoded-source disk caches
    │   │   │   ├── ContentArtworkDiskCache.kt        validated encoded sources by hashed URI in cacheDir, shared across output sizes and process restarts
    │   │   │   ├── PackageManagerContentSourceImages.kt ContentSourceImages<Bitmap>: a publishing app's logo or icon fitted to a bounded square in a job
    │   │   │   └── AndroidContentLauncher.kt        ContentLauncher: a fresh VIEW intent restricted to the publishing package
    │   │   ├── images/
    │   │   │   └── PixelFiles.kt                    the image caches', the kept wallpaper's and the prepared tiles' file format: a header, then the pixels of one image or a few, compressed
    │   │   ├── pictures/
    │   │   │   ├── FilesPictures.kt                 Pictures and PictureImport<Uri> on files: the library's pictures and their index
    │   │   │   ├── MediaFolderPictures.kt           FolderPictures<Uri, Bitmap> in the drop folders, Android/media/<applicationId>
    │   │   │   ├── FilePictureImages.kt             PictureImages<Bitmap>: draws a picture of the library from its original at a size, framed, dimmed, blurred (the wallpaper)
    │   │   │   ├── WorkingCopies.kt                 the working copies: each picture decoded once, covering half the screen, kept as a JPEG, or a PNG if it's see-through
    │   │   │   ├── WorkingCopyImages.kt             PictureImages<Bitmap> and PreparedPictures on the working copies: what the screens show; why one isn't prepared
    │   │   │   ├── CachedPictureImages.kt           PictureImages<Bitmap> in front of WorkingCopyImages: each picture's thumbnail kept in a file
    │   │   │   ├── PictureFiles.kt                  reading a picture file: its size, upright, its format, whether it's whole; drawing it framed in ARGB_8888
    │   │   │   ├── JpegOrientation.kt               a JPEG's orientation tag, read without ExifInterface
    │   │   │   └── WholeFiles.kt                    whether a JPEG, PNG, WebP or BMP is whole, by its structure, before it's decoded
    │   │   ├── jobs/
    │   │   │   └── BackgroundThreadJobs.kt          Jobs on one thread at background priority, with a priority queue
    │   │   ├── outside/                             asking another app, which may never answer (below)
    │   │   │   ├── OutsideCalls.kt                  the calls that can't be stopped, each on a short-lived thread, at most 10 alive; the clock and the wait for data
    │   │   │   ├── OutsideReader.kt                 asks and reads a Uri another app answers for, giving up when stopped or after 15 s without an answer
    │   │   │   ├── Stop.kt                          tells a job that waits on another app to give up
    │   │   │   └── OutsideCallEnded.kt              the IOException of a wait that gave up, and why
    │   │   └── wallpaper/
    │   │       ├── BlurredWallpaperFrost.kt         WallpaperFrost<Bitmap>: a wallpaper's frosted copy, an eighth of its size, strongly blurred
    │   │       └── FileStoredWallpaper.kt           StoredWallpaper<Bitmap>: the one wallpaper kept, with its frosted copy, a file in the app's private files
    │   └── res/values/colors.xml the card drawn for an app without a banner
    └── test/java/…/              JVM tests (Robolectric), same packages as the code
```

Packages follow `:domain`'s topics (`appearance/`, `apps/`, `clock/`, `jobs/`, `pictures/`,
`wallpaper/`, and later e.g. `network/`), so the adapter of `com.luncher.domain.clock.Clock` is in `clock/`. What two topics' adapters share
is in a package of its own (`images/`: the caches' file format; `outside/`: asking another app).

## Writing adapters

- **One port each,** named after how it provides it (`PreferencesAppArrangements`), where the
  port is named after what it provides (`AppArrangements`). An image a screen shows is a port too,
  generic in the image type (`AppImages<Bitmap>`), since `:domain` can't name an Android type.
- **Storage formats stay here:** file names, keys and encodings (rule 6 of
  [`ARCHITECTURE.md`](../docs/ARCHITECTURE.md#rules)). A test of the adapter writes the stored
  format out, so a change that breaks what a TV already stored fails
  (`PreferencesAppArrangementsTest`). A value stored by another version that the adapter doesn't
  know reads as a default rather than failing (`PreferencesAppearanceSettings`: that option's
  default, the others as stored). Text the user typed is encoded so that any character survives,
  a line break or a `/` (`PreferencesAppCustomizations`: a JSON object per app, its fields what
  the user set, a field it doesn't know skipped; its tile's image an object of its own, the
  picture, the fit and position, the backdrop and focus, each value by its enum's name, one
  missing, as in an image stored before the look was, its default).
- **Device state that changes** (the time, later the network) is watched only while a listener is
  registered ([`ARCHITECTURE.md`](../docs/ARCHITECTURE.md#background-work-and-changes-while-shown)):
  `AndroidClock` registers its broadcast receiver with the first listener and unregisters it with
  the last.
- **Another app's resources can fail** (uninstalled a moment ago, broken): an adapter returns what
  it can (`BannerImages` draws a card) rather than crashing the home screen.
- **An image file is decoded by the adapter, and freed once drawn.** The bitmap in a `Drawable`
  from Android may be shared through Android's drawable cache, so it can't be freed, and from API
  33 on it stays in memory until a garbage collection, which an idle home screen doesn't get: with
  200 apps on API 36, 260 MB instead of 78 MB. `BannerImages` decodes a banner file at the file's
  own size, draws it scaled to the tile and recycles it; only a banner that isn't an image file (a
  vector, a color) or is a nine-patch goes through a `Drawable`.
- **A cache's format can change freely.** `CachedBannerImages` keeps each tile's image in
  `cacheDir`, one file per app, so a cold start reads it rather than drawing it, which takes a
  large part of a start with many apps. A file that doesn't match (another format version, size,
  install of the app or of Luncher, the app's name as the home screen shows it, which a card
  draws) is drawn and written again, so unlike a stored setting it needs no test of its format
  and no migration, and Android may delete it; renaming an app draws its tile only again.
  Writing waits until the main thread is idle, so it doesn't slow the start that draws, and is
  then a job per image. A tile's picture of the library isn't kept here, but prepared ahead and
  kept for good (`FilePreparedTiles`, [below](#pictures)); its app's own image, which shows while
  it isn't prepared, is. `CachedPictureImages` keeps the pictures' thumbnails the same way, one
  file per picture, in the same file format (`PixelFiles`), but draws them in jobs, so it writes
  each in the job that drew it.
- **Public,** since `AppGraph` in `:app` creates them; no other module depends on this one.

## App arrangement storage

`PreferencesAppArrangements` keeps `AppArrangement` in the `arrangement` preferences file.
`order`, `hidden`, `favorites` and `secondFavorites` each encode one ordered list as a string,
one `package/activity` per line. The favorites keys map to the two flat domain fields; neither
changes the grid order. Missing favorites keys read as empty lists, so arrangements from older
versions need no migration. Saving an empty favorites line removes its key; nonempty lines use
the same encoding as the existing order and hidden list. An absent `order` key still means the
grid is automatic, distinct from an explicitly empty order.

Malformed lines are skipped independently in each list. The adapter retains stored identities
and duplicates as data; `homeApps` owns activity reconciliation, visibility and first-occurrence
deduplication across favorites lines. One save writes all fields in the same preferences edit,
updates the in-memory value and notifies listeners immediately. `PreferencesAppArrangementsTest`
writes the storage format explicitly and checks old arrangements, both new keys, process-restart
round trips, clearing membership, malformed entries and favorites-only notifications.

## Another app's answers

What another app answers may never come: a cloud app on a dead network, a broken one. So an
adapter that asks another app for something (today `FilesPictures`, for a shared picture) asks
through `outside/`, and its job never waits on that app for good
([`ARCHITECTURE.md`](../docs/ARCHITECTURE.md#background-work-and-changes-while-shown), point 6):

- **`OutsideReader` asks and reads, for one job,** and gives up once its `Stop` is set (the user
  cancelled) or the app has answered nothing for 15 s (`LIMIT_MS`). Each answer, the query's, the
  open's or a piece of data, starts that time again, so a slow transfer that goes on isn't cut.
  Giving up throws `OutsideCallEnded`, an `IOException`, so an adapter that handles a failed read
  handles it too.
- **Data is read only once `Os.poll` says some came,** waiting 250 ms at a time, and the job looks
  in between whether to give up. Closing the stream from another thread would be simpler, but it
  doesn't end a read that waits on API 22, 24 and 28 (it does on API 36, the only other level
  measured).
- **A query or an open can't be stopped once made:** the `CancellationSignal` reaches a query, but
  a read-only open goes through the provider's `openTypedAssetFile`, whose default drops it, so
  only a provider that overrides that one sees it. So `OutsideCalls` makes each on a
  short-lived thread of its own (`luncher-outside-N`), which the job waits for until it answers,
  the job is stopped or the time is up, and then leaves to its call. That thread ends when the app
  answers, closing what comes so late, or when the app's process dies, which makes the call
  throw; meanwhile it costs no CPU and some tens of KB, and nothing in Java can end it sooner.
- **At most 10 such threads are alive at once** (`OutsideCalls.MOST`), whoever started them, the
  one a job waits for and those left to their calls; past that a call fails at once. The bound
  guards against a leak, a caller that asks an app that hangs again and again, and isn't a
  setting to tune. A process of its own, which Luncher could kill with its threads, would cost a
  weak TV more than the threads do.
- **One `OutsideCalls` per process,** which `AppGraph` makes and gives each adapter that asks
  another app, so the bound holds for all of them. It also has the clock and the wait for data
  `OutsideReader` uses: a JVM test makes one with its own, as Robolectric's `Os.poll` doesn't
  wait and its clock stands still, and the time another app takes passes when the test says. In
  the tests, `AnotherApp` is another app's provider; it serves files, as Robolectric's pipes are
  files too, which a reader that catches up finds ended.

## Optional TV content

The public adapters are in `com.luncher.launcher.content`. `AppGraph` creates
`TvProviderContent(context, outsideCalls)`, `PreferencesContentSettings(context)`,
`UriContentArtwork(context, outsideCalls)`, `PackageManagerContentSourceImages(context)` and
`AndroidContentLauncher(context)`. The listings and URI-artwork adapters take the same
process-wide `OutsideCalls` as the picture library. Their ports and
models are in `:domain`'s `content/`; consumers submit reads and one artwork load at a time through
`Jobs`, with their request's cancellation predicate. Construction starts no work. Neither feed is
enabled by default, and these adapters create no service and write nothing to the TV provider.

### Listings and access

`TvProviderContent` supports API 26 and later. Earlier devices report `UNSUPPORTED`; a missing
provider reports `UNAVAILABLE`. Reading other apps' searchable listings needs the dangerous
`android.permission.READ_TV_LISTINGS` permission, declared and requested by `:app`; becoming the
default HOME app does **not** grant it. Without the grant, access reports `PERMISSION_REQUIRED`
and no query runs. Even with it, an ordinary launcher cannot see other apps' non-searchable rows.
Empty results can therefore be legitimate: these are published listings, not a way to read an
app's private catalog or viewing history.

The adapter reads only Watch Next, channels of `TYPE_PREVIEW`, and preview programs belonging to
those channels' publishing package. All three require `searchable = 1`. Channels are discovered
regardless of their system `browsable` flag, which records the stock home screen's choice, not
Luncher's. This includes empty channels, so their local toggles remain available before programs
arrive. Watch Next and preview programs still require `browsable = 1`: an individual hidden
program must not reappear just because its channel is enabled locally. Luncher does not change
the system flags or ask publishers to populate empty channels. Queries send no selection,
selection arguments or sort order: AOSP rejects SQL selection from non-privileged readers.
Missing or malformed required fields are skipped;
optional timing and weight fields default safely. Each table is scanned at most 2,000 rows, with
at most 200 Watch Next cards, 60 channels, 40 programs per channel and 600 preview programs in
all. Domain rules decide which of those to show and their order. The projections use the
standard API 26 [TvContract columns](https://android.googlesource.com/platform/frameworks/base/+/android-8.0.0_r1/media/java/android/media/tv/TvContract.java),
including program `browsable`, playback position, duration, Watch Next type and engagement time,
and preview channel id and weight. Optional program metadata uses `logo_uri`, `short_description`
(falling back to `long_description`), `episode_title`, `season_display_number`,
`episode_display_number`, `release_date` and `content_id`. Missing, blank or oversized optional
strings become null without losing the program; every text value is bounded to 8,192 characters.
Season and episode labels and release dates are kept as published, not parsed as numbers or dates.
Both program tables also supply `type`: `isEpisode` is true only for the standard
`TYPE_TV_EPISODE`, even without episode display metadata. Other types, missing/null values and
malformed numbers give false, without losing an otherwise readable program. This flag records
only the published type, not an inference from episode labels; required-field checks stay unchanged.
Both tables supply the standard API 26 `poster_art_aspect_ratio` column independently of `type`.
Its five known enum values become positive width/height ratios in `posterAspectRatio`: 16:9,
3:2, 4:3, 1:1 and 2:3. Missing columns, nulls, unknown values and malformed integers become null,
leaving the UI's default 16:9 shape without losing the program. A program's `type` is never used
to infer its artwork's shape.
`content_id` is the publisher's public identity for copies of the same content, read from both
Watch Next and preview programs and kept verbatim. Compare it only within the publishing package;
the tables' `_id` values are independent row IDs, not shared content identities. AOSP's API 26
[provider projection maps](https://android.googlesource.com/platform/packages/providers/TvProvider/+/android-8.0.0_r1/src/com/android/providers/tv/TvProvider.java)
expose these columns to ordinary readers. `browsable` requires system privilege to **write**, not to read
on a visible row. No private schema-discovery call or system-only write API is used; an OEM's
missing/null required field is still treated as unusable, never as permission to show a row.

A read on the main thread does nothing. A job gives up after five seconds in total, or within a
short wait slice of cancellation. `OutsideCalls` wraps the **whole traversal and cursor close**,
not just the initial query, since moving a remote cursor can block too. A cancelled read signals
the provider; even sending that cancellation is bounded through `OutsideCalls`, since Binder
cancellation can block. An uncooperative provider retains only its bounded outside thread, not
the Jobs thread, and the cursor closes when it eventually returns. A failed read reports
`UNAVAILABLE`. Retry and the result of a permission request must call `TvContent.refresh()` on
main before checking access again: it clears the transient failure, reevaluates provider/grant
availability, and reconciles the observers without querying. Observers for the three tables are
registered with the first listener, removed with the last, and attached by `refresh` after a
grant even if screens kept their existing listeners. A revoked grant detaches them at refresh.
Refreshes, provider notifications and availability changes from reads share coalesced listener
notifications on main. A failed read therefore tells an already-open settings screen to show
Retry; a successful read tells it when access recovers. Unchanged read results do not notify.
A worker posts only a generation-guarded delivery to main, where listener and pending-notification
state are owned: a read begun before refresh cannot restore an old failure, and a queued result
superseded by refresh or a newer read cannot deliver a stale notification. Unavailable or
permission-refused providers are safe to observe. Only `read`, in a consumer job, queries the
provider.

### Settings and opening a card

`PreferencesContentSettings` is a main-thread, process-wide adapter like the appearance store.
It keeps booleans and sets in the private `content` preferences file: `watch_next_enabled`,
`channels_enabled`, `disabled_watch_next_sources`, `disabled_channel_sources`, and
`watch_next_types` (enum names, not ordinals). Missing or incorrectly typed values use that
field's default; unknown type names are ignored, and an empty type set stays empty.
`channel_overrides` and `channel_order` are JSON arrays of objects containing `package` and `id`,
with `enabled` on an override. Invalid entries are skipped independently; a corrupt array uses
that field's default. Package and channel id stay separate, so publishers sharing an id cannot
share a choice. The legacy `disabled_channel_sources` is retained across saves, with individual
choices taking precedence in the domain rather than eagerly migrating an incomplete catalog.
`dismissed_programs` is a JSON array of typed local-removal keys: `package` (a nonblank string),
`watch_next` (a boolean identifying the provider table), and exactly one nonblank string identity,
`content_id` or `intent_uri`. Null or absent unused identities are accepted; ambiguous identities,
wrong types and malformed entries are skipped independently. A missing, corrupt or incorrectly
typed array means no removals, without changing any other setting or migrating legacy choices.
JSON preserves opaque identities including quotes, line breaks and slashes. The domain builds
and matches these keys ([local removals](../domain/README.md#published-tv-content)); the adapter
never updates or deletes provider rows.
Saves copy the input collections, including the dismissal set, use `apply`, and notify each
listener once only if the typed value changed.

`AndroidContentLauncher` parses a card's untrusted intent URI, then rebuilds an `ACTION_VIEW`
intent confined to its publisher. A supplied package or component pointing outside that owner,
or any selector, is refused rather than retargeted. A same-owner explicit activity is preserved
only if PackageManager reports it enabled, exported and belonging to an enabled app; an
invisible, missing or forbidden target fails without an implicit fallback. Explicit VIEW intents
may identify content only through extras, without a data URI. Other launches need a data URI;
file and executable/intent-like schemes remain refused even with a valid explicit target.

Data and MIME type survive. Bounded app-defined scalar extras (strings, booleans, byte/short/char,
int/long and finite float/double) are copied by their actual type: at most 64 extras, keys at most
256 characters and strings at most 4,096. Framework/browser control extras (`android.*`,
`com.android.*`, `browser_fallback_url`) are dropped to avoid routing overrides or origin
spoofing, except the standard `android.intent.extra.START_PLAYBACK` boolean, which TV deep links
use to request playback. A non-boolean value for that key is dropped too. Complex objects,
arrays, nested intents/Bundles, categories, ClipData and every
supplied flag are never forwarded. The only launch flag is `FLAG_ACTIVITY_NEW_TASK`, with no
URI grants. App-defined scalar values are still the publishing activity's to interpret, never
instructions Luncher executes. Android enforces activity permissions, and a missing or
forbidden target returns false.

### Artwork

`UriContentArtwork` accepts `content:` and `android.resource:` streams, or HTTP(S) under the
app's network security policy (`:app` declares `INTERNET` and permits plain HTTP for publishers
such as home media servers). HTTP is unencrypted; this does not disable HTTPS verification or
allow an HTTPS-to-HTTP redirect. No `file:` or other schemes, URL
credentials, HTTPS-to-HTTP redirects, prefetch, cookies added by the adapter, or URL
logging. Only an in-memory image can be returned on main; a memory miss there does no I/O,
even with a disk hit. Construction does not resolve or create the disk cache. The in-memory
LRU holds at most 8 MiB, keyed by URI and display size. Eviction does not recycle an image a view
may still show; consumers must not recycle a returned image while it is shared.

Each load is limited to ten seconds total, 2.5 seconds per connect/read, three redirects, 4 MiB
of encoded bytes, a 20-megapixel source (no side over 16,384 px), and a requested output of at
most 1,048,576 pixels (no side over 2,048 px). Actual streamed bytes are bounded even when the
server lies about its length. Redirects are checked again before each connection. Opens, full
reads, DNS and decode run inside one shared outside call so a stalled source cannot hold the
single Jobs thread indefinitely. Cancellation stops waiting promptly, drops late results and
stops the worker's next read; the connection's own timeouts still apply after the job leaves.

`ContentArtworkDiskCache` keeps the original encoded source in `cacheDir/content-artwork/`,
one file per SHA-256 URI hash, not per output size or consumer. The cache adds no URI metadata
to the original bytes; URL query parameters never enter a filename or log. A source is written
only after both its structural check and a successful decode, and is shared by Watch Next, channels and
Featured across process restarts. Each disk hit goes through the same bounded validation and
decode path as a fetched source. A missing, corrupt, oversized or undecodable entry falls back
to the original URI; a successful fetch replaces it. Cache read, write or access failures do not
discard a successfully fetched image.

The disk budget is 64 MiB, including room reserved for a write's temporary file. The oldest
last successful disk read or write is evicted first until the next source fits; memory hits do
not touch files. A write streams to a unique file in the same directory, then renames it in one
step, so readers see a whole old or new source. Failed or stopped writes remove their temporary
file; the next write or retention also collects temporary files left by a dead process.
Mutations are serialized across adapter instances in one process; readers need no write lock. Sources
stay keyed by URI until retention, eviction or Android's cache cleanup removes them; this is
not a URL-freshness or HTTP-response cache.

`retain(uris, stopped)` runs only in a consumer job and removes every unretained memory size
and encoded source. Use the domain's full eligible-catalog URI union, not the visible rows or
Featured subset ([retention](../domain/README.md#published-tv-content)). The adapter remembers
the retained set so an older concurrent load cannot restore a removed source. Main-thread or
already-stopped retention does nothing. Neither eviction nor retention recycles a bitmap a
view may still show. All disk mutations, including hit timestamps, occur on the waiting job,
never its outside worker: a worker abandoned on cancellation or timeout can only read, and
cannot leave a late cache write after a newer catalog's cleanup.

The picture library's structural `isWhole` checks run on the encoded bytes before decoding,
guarding old decoders against damaged PNGs without making a validation file.
Bounds are read first, then `BitmapFactory.inSampleSize` bounds decoded dimensions and pixels
before allocation. A stoppable stream cancels decoding at its next read. The result is drawn
into a tight ARGB_8888 bitmap preserving the source aspect ratio within the requested width and
height, each side at least one pixel. No transparent padding is added: card and logo views fit
it, while Featured center-crops it. The intermediate bitmap is recycled. Invalid sources and
failures return null. These
listings' small images do not use the picture library's file-based orientation or working-copy
pipeline. `UriContentArtworkTest` and `ContentArtworkDiskCacheTest` cover source reuse,
retention, corruption, failed or stopped writes, eviction and concurrent atomic replacements.
`:app`'s `ContentArtworkPolicyTest` guards the merged
manifest's HTTP opt-in; its instrumented `ContentArtworkTest` decodes a bounded loopback HTTP
poster through the real adapter and Android network policy, without another app or network
service. Injected JVM HTTP connections alone cannot detect Android refusing cleartext traffic.

`PackageManagerContentSourceImages` loads the publishing application's logo, falling back to
its icon if the logo is missing or broken. It does not use a launcher's activity banner or the
user's home-tile customizations. Call `load(packageName, size, stopped)` in a consumer job: main
thread calls, invalid packages and sizes outside 1–512 px return null. The result is a square
ARGB_8888 bitmap at the requested size with the drawable centered, aspect ratio preserved and
unused space transparent. PackageManager owns resource loading; its shared drawable pixels are
never recycled. Only the adapter's output is recycled on a failed or cancelled draw. Missing or
inaccessible apps and resource failures return null if neither image can be drawn. Construction
starts no work; there is no private thread, network request, cache or file.

## Pictures

The picture library ([`feature/settings/README.md`](../feature/settings/README.md#background)) is
these adapters on files, and a cache of its thumbnails; the wallpaper drawn from it is kept by the
last one:

| Adapter | Port | What it keeps, and how |
|---|---|---|
| `FilesPictures` | `Pictures`, `PictureImport<Uri>` | each picture's original file, unchanged, in `filesDir/pictures/`, named after a hash of its content, so the same picture added twice is stored once; and `index.json`, the pictures' names, sizes as shown, when they were added and whether they're see-through (once known: an entry without it, of a picture an earlier version added, counts as opaque), written whole to a new file that then replaces the old one. Whether a picture is see-through comes from its working copy, as it's made: at the import, and as the screens make it again (`WorkingCopyImages` tells it, on the main thread), what comes together kept together, in one write and one call of the listeners, once the screens' jobs queued before have run; once per process, it's read from the copies' headers for the pictures the index doesn't know it of (the process may have ended before the index was written). A name is in the index only: every file kept of a picture, here and by the others below, and the background setting, go by its id, so renaming one writes the index and nothing else. Its format is kept across updates, so `FilesPicturesTest` writes it out. |
| `MediaFolderPictures` | `FolderPictures<Uri, Bitmap>` | it lists the drop folders (below); and keeps the previews it draws while Add from folder shows, one file per picture in `cacheDir/folder-previews/` (`PixelFiles`, the picture, its size and the preview's size and framing in the header), deleted as the screen closes and as it opens anew |
| `FilePictureImages` | `PictureImages<Bitmap>` | nothing: it draws a picture of the library from its original at a size, framed by the domain's `frame`, blurred and dimmed as its `PictureStyle` says: the wallpaper, which is stored for good. `DRAWING` is the drawing's version, up by one with each change to it, so what the others kept the old way is drawn again. |
| `WorkingCopyImages` | `PictureImages<Bitmap>`, `PreparedPictures` | each picture's working copy (`WorkingCopies`), in `filesDir/picture-copies/<picture>`: the whole picture, upright, decoded once and scaled to cover half the screen (what the editors' previews show at most), as a JPEG of quality 92, a few hundred KB, after a header with `FilePictureImages.DRAWING`, the size it covers and whether the picture is see-through. A see-through picture's copy is a PNG instead, so its transparent parts stay so: lossless, alpha included, on every version, and about a JPEG's size for a logo (WebP's lossy alpha blurs edges, and its lossless form exists from API 30 on only). See-through is decided once, as the copy is made: the decoder said the picture has alpha (a JPEG never does, so one cut short, whose missing rows decode transparent, isn't), and the copy, then drawn over nothing, has a pixel that isn't opaque; every other copy is drawn over the background color. The screens' thumbnails and previews are drawn from it, framed, blurred and dimmed in milliseconds at each step of an option, where the original takes a decode of the photo each time; the preview of the background saved is the home screen's own wallpaper instead, shrunk ([`feature/settings/README.md`](../feature/settings/README.md#appearance)). One file per picture, replaced when the screen or the drawing changes; in `filesDir`, which Android doesn't delete, so it's made once. Made again later (another screen) but not written (a full disk), a picture is drawn from its original until it can be. Why one isn't prepared, from its header (`PreparingCause`): another size is another screen; none, or another format or drawing, is outdated. |
| `FilePreparedTiles` | `PreparedTiles<Bitmap>` | each tile's picture of the library, one file per app in `filesDir/tile-pictures/<package>/<activity>`: drawn in a job from its working copy, decoded at about the tile's size (`inSampleSize`, after its header), framed, at the home screen's tiles' size, a see-through picture over nothing, its transparent parts kept, any other over the background; **never from the original**, and never on the main thread, which only reads it. In `filesDir`, which Android doesn't delete as it may a cache, so a start never finds a tile missing that was prepared, and never shows the home screen's window for it. In the `PixelFiles` format: its header what it was made for (the picture, its framing, the tile's size, `FilePictureImages.DRAWING` and the working copies' format), whether it's see-through, and, where the tile's focus follows a see-through picture's shape, the shape's two masks' sizes and places; then the image (ARGB_8888), and the masks (ALPHA_8, `:ui`'s `TileShapes`: a band around the outline and a soft shadow, at half the tile's scale, which their blur hides, for a quarter of the memory; both kept, so turning the focus frame on or off prepares nothing). One kept for another size is for another screen; for anything else, outdated; one whose header is right but whose pixels don't read is damaged. An opaque picture's shape is its tile's, so its focus prepares nothing. A copy that doesn't decode is deleted in the job that found it, to be made again. Which tiles are kept is `PreparedTileImages`' to say: it deletes a tile's file when the tile no longer shows a picture, and, once per process, every file no tile names. |
| `CachedPictureImages` | `PictureImages<Bitmap>` | each picture's thumbnail, as `WorkingCopyImages.keepingSeeThrough` drew it at the picture editors' row size in pixels (a see-through picture's over nothing, from its copy, a PNG with alpha, in a plain style; every other one as the screens draw it, pixel for pixel), in `cacheDir/thumbnails/<picture>`, its size, style and `FilePictureImages.DRAWING` in the header, so it's read at once with the screen's first frame. One file per picture: another size or style replaces it, so another TV leaves no file behind. A change to how thumbnails alone are drawn raises the file's own format, not `DRAWING`, which would draw the wallpaper and the working copies again too. |
| `FileStoredWallpaper` | `StoredWallpaper<Bitmap>` | the wallpaper, drawn at the screen's size, and its frosted copy, in `filesDir/wallpaper`, where Android doesn't delete it as it may a cache; in the `PixelFiles` format, what it was drawn from, `FilePictureImages.DRAWING` and the frosted copy's size in the header, then the wallpaper's pixels and the copy's, so one drawn by another version, or kept before frosted copies were (the file's format before), reads as none and is drawn again. One file only: a new one is written beside it, then replaces it in one step, the two images together. |
| `BlurredWallpaperFrost` | `WallpaperFrost<Bitmap>` | nothing: a wallpaper's frosted copy, the Frosted tiles' backdrop, made in the wallpaper's job. Halved three times, each pixel the average of the 2 x 2 under it, so every pixel of the wallpaper counts (shrunk in one step, a filter reads a few of each 8 x 8, and the rest shows as blocks), then blurred as the Strong blur is, a share of its width. An eighth of the screen holds all the blur leaves: about 130 KB at 1080p, 520 KB at 4K. |

- **Adding a picture is a job,** of `JobPriority.PICTURE_LIBRARY`, as is everything that changes
  the library's files (moving a new picture's file into place, deleting, writing the index), so
  they run in the order they came, and a picture's file is in place before the library names it.
  A picture named as one of the library isn't added (`nameClash`, in `:domain`): the same name
  and size is the same file, another size another picture, and two of one name would be told
  apart by nothing on the screens. It's refused as soon as the source says its name and size,
  before anything is copied; a source that doesn't say its size, once it's copied; and again
  before it's named, for one of that name added meanwhile. Past those checks, `add` reports that
  the copying starts (`copying`): the real work, which the share window shows as a wait, where a
  picture refused at once shows none.
  Adding streams the source into a new file, stopping past the size limit, hashing it on the way;
  a content the library has already, under any name (a picture renamed since, say), is answered
  `AlreadyThere` then, before it's decoded; else it decodes its size, checks the file is whole
  (below), then decodes all of it, once, into its working copy, since a size alone can decode
  where the picture can't (AVIF on API 31), so a picture added is ready for the screens at once;
  a copy that can't be written refuses the picture as `NoSpace` (a full disk, as far as can be
  told: `Bitmap.compress` loses the stream's error). Then, on the main thread, it either finds it
  in the index already or has it and its working copy moved into place and named; one whose file
  or copy can't be moved is `Unreadable`, and what was moved goes too, unless it was there before.
  So every picture added has its working copy. Deleting a picture deletes its file, its working
  copy and its thumbnail. Once per process, a job deletes the files, working copies and thumbnails
  the index doesn't name, which a killed process can leave; an index that can't be read keeps
  every file.
- **What another app gives is read, never trusted.** A source is opened through `ContentResolver`
  as a stream, its name kept as a label only, never as a path. A `file://` Uri is refused
  (`Unreadable`): only an app with storage permission could read it, as older Android versions
  share files, and Luncher asks for none ([`app/README.md`](../app/README.md#manifest-why-each-part-is-there)).
  The one exception is a file of Luncher's own drop folders, which Add from folder passes. It's
  asked and read through `outside/` ([above](#another-apps-answers)), as the app may never answer:
  one that stops sending gives `Unreadable` after 15 s without an answer. A folder, which a file
  manager shares along with the pictures chosen (Material Files), is `Folder`, which the share
  window doesn't count: it's told by its reading failing as a folder's (`EISDIR`), since its type
  doesn't tell it (Material Files names it after the folder's name, as for a file). A folder its
  app refuses to open can't be told from any other failure, and stays `Unreadable`.
- **An import can be cancelled wherever it is** (`add`'s handle): its job taken out of the queue
  if it hasn't started, its reading or its decode stopped, its copy deleted if it's made, and on the main
  thread, the steps that follow see it and stop. A file already moved into place but not yet named
  stays for the next start's cleanup: deleting it could delete the same picture, added again
  meanwhile.
- **A decode stops when it isn't wanted any more.** A picture is decoded through a stream whose
  reads fail once the caller says it's stopped (a screen's request dropped, an import cancelled):
  the decoder then ends at its next read, within milliseconds on API 22 to 36, and what it decoded
  so far is dropped. Nothing else stops one: `BitmapFactory.Options.requestCancelDecode` does
  nothing from API 24 on. So the job thread, one for all of Luncher, is free at once for what the
  user asked for next.
- **A picture is drawn into ARGB_8888, at the size it's shown, upright.** `PictureFiles.draw`
  decodes it at no more than the size needed (`inSampleSize`), into sRGB from API 26 on (an iPhone's
  photo is in Display P3), turns it as its orientation tag says, which BitmapFactory doesn't, and
  draws the framed part into a bitmap of exactly that size, over the home screen's background
  color (for a transparent picture), or over nothing (`Color.TRANSPARENT`), which only a
  see-through picture's working copy is, its tile's prepared picture (`FilePreparedTiles`), and the
  lists' thumbnails of it (`WorkingCopyImages.keepingSeeThrough`); then frees the decoded one.
  The previews and the wallpaper are drawn over the background, and the home screen draws the
  background under a see-through tile. A decoder may give another config
  (16-bit PNG: RGBA_F16 from API 26 on; GIF: none up to 26), which the drawing turns into ARGB_8888.
- **Blur and dim** are drawn into the picture's bitmap, after its framing; dim is a black fill of
  its share. A blurred picture is drawn at half the size: it decodes smaller (a 12 MP photo for a
  1080p screen: 3 MB rather than 12), and blurring and dimming it costs a quarter, which the
  blur's softness hides. It's blurred in place, its strength a share of its width (the domain's
  `Blur.spread`), by three box blurs each way, nearly a Gaussian blur, each a running sum, so a
  stronger blur costs no more: the rows through a line buffer, the columns by a sum per column,
  keeping only the rows the sums still need, so one array of the pixels is all it takes. Then
  it's dimmed and drawn up to the size asked, filtered and dithered, so the dither also covers
  the dim's fill. That takes about half as long as drawing it whole and halving it after, and
  differs from a Gaussian blur at full size by half a level of 255 on average. A blur needs an
  opaque picture, since it doesn't blur alpha: what it blurs is drawn over the background first.
- **The orientation tag** of a JPEG is read by `jpegOrientation`, not `android.media.ExifInterface`,
  whose native code up to Android 6 has known security bugs, while any app can share a crafted
  file. A HEIF photo's is read by `ExifInterface`, which reads HEIF from API 28 on, the first
  version that decodes it, and is written in Java from API 24 on.
- **A format a TV can't decode is named,** from the file's header (`pictureFormatOf`, in
  `:domain`), never its name: HEIF before API 28, AVIF before API 33. Anything else that doesn't
  decode is `NotAPicture`.
- **A picture cut short or damaged is refused before it's decoded,** as `NotAPicture`, and Add
  from folder draws no preview of it. Decoders don't say: from API 24 on, a JPEG, PNG or WebP cut
  short decodes without an error (API 22 refuses one), the missing part black up to API 28,
  transparent from API 30 on; a JPEG with a stray marker in its data decodes gray from there on,
  on every version; a damaged PNG is partly black on API 24 to 26, and on API 22 and 23 its decode
  can run forever without reading, which nothing can stop. `ImageDecoder`'s partial-image callback, from API 28 on, misses the gray
  ones. So `PictureFiles.whole` reads the file's structure first (`isWhole`): a JPEG's segments
  and scans up to its end marker, no marker where its data is, the restart markers in order; a
  PNG's chunks up to its end, with the checksums of those the decoder needs; a WebP's length, as
  its header says; a BMP's pixels up to where its header ends them (a BMP cut short decodes with
  its bottom rows only, the rest black, found on API 28 on 2026-10-22). Other formats are their
  decoder's to judge. It reads the file once more but
  decodes nothing, in a fifth to a tenth of the time the photo's decode takes, through the same
  stream as a decode, so it stops as one does. What follows a JPEG's end (a motion photo's video)
  isn't read. Damage that leaves the structure whole (a flipped bit in a JPEG's data) shows as it
  decodes, as no decoder says either. The library's own pictures aren't checked: they're drawn as
  they decode.

### The drop folders

`Android/media/<applicationId>` on every mounted volume, the TV's storage and each USB drive or SD
card (`Context.getExternalMediaDirs()`, which creates them): a file manager on the TV, or a computer
writing a USB drive, puts pictures there, and Luncher reads them without any permission. Not
`Android/data/<applicationId>`, which file managers can't write from Android 11 on. From Android
16 on, Luncher can open a file there only if the media store names Luncher as its owner. It does
for what another app copies or moves into the folder (a file manager) and for what it finds on a
USB drive written by a computer, since it gives a file there the owner the folder is named
after; not for what adb pushes, whose owner is the shell. `MediaFolderPictures` lists only what
it can read.

## Manifest

| Element | Reason (don't remove without replacing it) |
|---|---|
| `<queries>` for the `android.media.tv` provider | Package visibility (targetSdk 30+): lets `TvProviderContent.access` check whether the optional TV provider exists without a query on the main thread. It grants no listing access; permissions stay in `:app`. |
| `<queries>` for `MAIN`+`LEANBACK_LAUNCHER` | Package visibility (targetSdk 30+): without it `PackageManagerInstalledApps` can't see other apps. Only TV apps: Luncher lists and draws nothing else, and starting an app needs no visibility, so a query for phone apps (`MAIN`+`LAUNCHER`) would only widen what it can see. |
| `<queries>` for `APPLICATION_DETAILS_SETTINGS` with a `package:` Uri | Package visibility (targetSdk 30+): `PackageManagerAppInfoScreen` must see the settings app that shows an app's page, else App info would be dimmed though the page exists. On the emulators that app runs as the system, which every app can see anyway, but a TV's own settings app needn't; starting the page needs no visibility. |
