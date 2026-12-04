# domain/

The launcher's models, rules and ports, in pure Kotlin. What each of them is, what this module may
use, and how it fits with the other modules: [`../docs/ARCHITECTURE.md`](../docs/ARCHITECTURE.md).

| | |
|---|---|
| Package | `com.luncher.domain` |
| Build | [`build.gradle.kts`](build.gradle.kts): Kotlin/JVM (`org.jetbrains.kotlin.jvm`), bytecode level 17 like the Android modules |

## Layout

```
domain/src/
├── main/kotlin/com/luncher/domain/
│   ├── apps/
│   │   ├── LaunchableApp.kt     model: an app's TV launcher activity (package + activity), its identity
│   │   ├── InstalledApp.kt      model: a launchable app with its label, whether it has a banner, and when it was installed or updated, as the device reports it
│   │   ├── AppCustomization.kt  model: what the user set for one app, as stored: its name, its tile's picture
│   │   ├── TileImage.kt         model: a picture of the library on an app's tile, its framing (a PictureChoice) and the tile's look, kept whichever picture is chosen; without a picture, a draft's "the app's own banner"; only a framing its context offers; the look counted only for a see-through picture
│   │   ├── TileLook.kt          model: how a tile shows a see-through picture: its backdrop (none, light or dark glass, frosted) and what the focus follows (the tile's shape, or the picture's)
│   │   ├── TileImageOption.kt   models and rules: the tile image's catalog of options (fit, position, backdrop, focus), each with its values and those its context offers (TileImageContext: what filling a tile cuts from the picture, whether it's see-through)
│   │   ├── AppCustomizations.kt port: where what the user set for each app is kept, and when it changes
│   │   ├── HomeApp.kt           model: an app as the user set it up, the installed app with its AppCustomization; its name, the user's or the label
│   │   ├── InstalledApps.kt     port: the TV apps installed on the device, and when apps change
│   │   ├── AppImages.kt         port: an app's own image drawn at a size, in the UI's image type
│   │   ├── AppArrangement.kt    model: the grid order, hidden apps, and two independently ordered favorites lines, as stored
│   │   ├── AppArrangements.kt   port: where the arrangement is kept, and when it changes
│   │   ├── HomeApps.kt          rule: which apps the home screen shows, in which order, and which are hidden, each with what the user set for it, matched to the installed apps (StoredMatch); the orders by name (NameOrder)
│   │   ├── ArrangedApps.kt      model and rules: the shown and hidden apps (HomeApps); hiding or showing one, and what to store; what to store of what the user set for the apps with one renamed (renamed), its tile's picture chosen (withImage), or pictures deleted (withoutPictures); all of them by the device's label, for Hide apps; what the tiles showing a picture are drawn from, at a tile's size (tileDrawings)
│   │   ├── PreparedTiles.kt     port and models: each tile's picture prepared ahead from its copy and kept, for what it was drawn from (TileDrawing: the picture, its framing, the focus, the tile's size), read on the main thread (PreparedTile: the image, whether it's see-through, the picture's shape at half scale, ShapeMasks)
│   │   ├── PreparedTileImages.kt helper: the tiles' pictures prepared for what they're drawn from (the copy first, then the tile, one job each; given up for the process where one can't be; one found damaged prepared again once), and read; a tile saved in the picker prepared the same way (Saving); what no tile names deleted; one per process, which the home screen and the picker watch; whether it prepares and why
│   │   ├── AppAction.kt         model and rule: what the user can do to an app from its tile's menu (move, hide, add or remove a favorite, rename, a picture for its tile, its info), one type each, and which the menu lists, each available or not (AppMenuEntry)
│   │   ├── MenuHold.kt          rule: how long OK is held before what a long press opens (a tile's menu, a picture's menu): Luncher's own 350 ms (menuHold), or Android's long press where the user lengthened it
│   │   ├── AppNames.kt          rule: the name an app the user renamed keeps (appName), or its own label again; how long it may be (MAX_APP_NAME)
│   │   ├── AppInfoScreen.kt     port: whether the device has the page about an app in its settings, which App info opens
│   │   └── Banner.kt            model and rule: which image a tile shows (the app's banner, or its icon and name; or the picture the user chose, with the tile's look, the app's own where it isn't prepared); what that picture's tile is drawn from (drawing)
│   ├── appearance/
│   │   ├── Appearance.kt        model: how the home screen looks, as far as the user can change it, and Luncher's theme, in parts (docs/ARCHITECTURE.md#appearance)
│   │   ├── TileGeometry.kt      model: where tiles go and how big they are, in dp; their alignment; whether the app names show below the tiles
│   │   ├── AppName.kt           model: an app's name below its tile, never, below the focused one, or always
│   │   ├── VerticalAlignment.kt model: the rows at the top, centered or at the bottom of the height
│   │   ├── HorizontalAlignment.kt model: a row that isn't full at the left, centered or at the right
│   │   ├── TileStyle.kt         model: how each tile is drawn (its corners, whether the focused one is framed or lifted)
│   │   ├── Corners.kt           model and rule: a corner radius or round ends, in pixels for a tile's height
│   │   ├── TopBarAppearance.kt  model: whether the time and the date show, the clock's side of the top bar, the time's side of the date
│   │   ├── Background.kt        model and rule: the wallpaper, a picture of the library or none (a PictureChoice), and how it's drawn; only values its context offers
│   │   ├── Side.kt              model: left or right, the screen's, in every language
│   │   ├── ThemeAppearance.kt   model: Luncher's theme, the accent color and the mode (ThemeMode: dark or light)
│   │   ├── AccentColor.kt       model: the accent colors to choose from, each with its tones, precomputed
│   │   ├── ColorRoles.kt        model and rule: the colors of the menus and settings by what each is for, and the home screen's accent, for a theme (colorRoles)
│   │   ├── AppearanceOption.kt  models and rules: the appearance's catalog of options, each with its values and those its context offers (AppearanceContext); whether it shows on the home screen
│   │   ├── AppearanceOptions.kt models and rule: which options the editor lists, in groups; a group edited apart (the background's)
│   │   └── AppearanceSettings.kt port: the stored appearance, and when it changes
│   ├── options/
│   │   └── Option.kt            model and rules: an option of any model, its values, those a context of its catalog's own offers, stepping through them, around; a stored value it doesn't have read as its default
│   ├── jobs/
│   │   ├── Jobs.kt              port: the background thread; cancelling (Cancellable) a queued job; every job's priority (JobPriority)
│   │   └── LatestRequest.kt     helper: one thing a screen loads in the background, only the latest request counting
│   ├── pictures/
│   │   ├── Picture.kt           model: a picture of the library (PictureId, from its content), its name, size as shown, bytes, when added, whether it's see-through (unknown counts as opaque)
│   │   ├── Pictures.kt          port: the library's pictures, renaming and deleting them, and when they change
│   │   ├── PictureImport.kt     port: adding a picture from a source, slow, cancellable, when its copying starts, and how that went (ImportResult)
│   │   ├── PictureLibrary.kt    rule: the library as the picture editors list it, by name, and what each one is used for
│   │   ├── PictureLimits.kt     rule: the largest picture the library takes (bytes, megapixels), and the most pictures one share brings
│   │   ├── PictureNames.kt      rules: the name a picture keeps (pictureName), a name the library has already (nameClash: the same file, or another), the name a picture renamed keeps or why it can't (renaming), and what a drop folder's listing, or its preview, already tells can't be added (whyRefused)
│   │   ├── ReceivedPictures.kt  helper: the pictures other apps shared, added one at a time in sessions the window that took them last holds; how far it got, then how it went (Outcome), stopped on Cancel; also Add all's, an instance of its own
│   │   ├── PictureFormat.kt     model and rule: the formats a TV may not show (HEIF, AVIF), recognized by a file's header
│   │   ├── Framing.kt           model and rules: how a picture fills a space of another shape (Fit, PicturePosition), which part of it shows, what filling cuts from it (PictureCut: nothing under 1%, its sides, or its top and bottom), and which positions move it then (offeredPositions)
│   │   ├── PictureChoice.kt     model and rules: a picture of the library chosen for something, or none, with its framing; another picture chosen as it is, the stored one as stored, the thing's own values (a tile's look) kept; only a framing that changes anything, whether the fit and the position do
│   │   ├── PictureStyle.kt      model and rule: a picture's framing, dim and blur (Blur: off, then three levels of equal steps), as it's drawn
│   │   ├── PictureUse.kt        model and rule: what a picture is used for (the wallpaper, the installed apps' tiles), and an appearance without deleted pictures
│   │   ├── PictureImages.kt     port: a picture drawn at a size in a style, in the UI's image type; kept or drawn anew, a screen's drawing stopped when it's dropped
│   │   ├── PreparedPictures.kt  port: each picture prepared once for the screens (its working copy), and whether it is for the screen as it is now, or why not (PreparingCause: another screen, or outdated)
│   │   └── FolderPictures.kt    port, model and rule: the pictures in the drop folders, their preview, and the order they're listed in
│   ├── wallpaper/
│   │   ├── WallpaperDrawing.kt  model and rule: what a wallpaper is drawn from (a picture, its style, the screen's size), and why the one kept won't do (DrawingCause); the wallpaper as drawn, with its frosted copy (DrawnWallpaper)
│   │   ├── StoredWallpaper.kt   port: the one wallpaper kept, drawn at the screen's size, with its frosted copy, so a start shows both at once
│   │   ├── WallpaperFrost.kt    port: a wallpaper's frosted copy, small and blurred, the Frosted tiles' backdrop, made with the wallpaper
│   │   └── Wallpaper.kt         helper: the wallpaper as it stands (none, ready, or being drawn and why), one per process, which a screen watches; saving a background (drawn, kept, then stored), and forgetting a deleted picture; the image ready, for a preview of its background
│   ├── clock/
│   │   ├── ClockReading.kt      model: the time, time zone and hour format at one moment
│   │   └── Clock.kt             port: the device's clock, and when what it shows changes
│   ├── settings/
│   │   ├── SettingsEntry.kt     model: the kinds of entry the settings panel lists, one type each
│   │   └── SettingsMenu.kt      rule: which entries the panel lists, in order
│   ├── arrange/
│   │   ├── MoveSession.kt       rule: the user moving one shown app among the others
│   │   └── FavoriteMoveSession.kt rule: moving one shown favorite within or between two independently ordered lines
│   └── layout/
│       ├── TileLayout.kt        how an arrangement of tiles reports sizes and positions
│       ├── TileMoves.kt         how it says where a tile the user moves goes, and which row and place across a tile is at
│       ├── Direction.kt         model: a D-pad arrow
│       ├── TileShape.kt         model and rule: a tile's shape, 16:9, and the corners of a tile drawn at another size, as round for it as the home screen's
│       ├── TileSize.kt          model: a tile's size in px, as TileLayouts lays it out (tileSize)
│       ├── TilePlace.kt         model: where the home screen shows a tile, which it tells the tile banner picker; rule: the screen's middle without one (on)
│       ├── TileGrid.kt          rule: the grid (rows of tiles as wide as a width; the short row first or last, at the left, centered or at the right; at the top, centered or at the bottom of a height; room below each row for the tiles' names), and moves in it
│       ├── TileFavorites.kt     rule: two horizontal favorites lines, never wrapping; empty rows compacted normally, both reserved during editing
│       ├── TileFocus.kt         rule: where each arrow takes the focus among the tiles: along the row, the nearest tile up or down, and back the way it came
│       ├── TileLayouts.kt       rule: the layouts for a TileGeometry, in pixels at a density; picks the arrangement and placement
│       ├── TileMenuPlacement.kt rule: where a tile's menu goes, above, below or beside the tile, inside the screen's room, clear of the tile; how tall it may be, scrolling where it fits whole nowhere
│       └── TopBarLayout.kt      rule: which edge of the top bar each of its items is at, for a TopBarAppearance
├── test/kotlin/…/               unit tests (docs/TESTING.md), same packages as the code
└── testFixtures/kotlin/…/       fakes of the ports, used by the tests of every module
    ├── apps/FakeInstalledApps.kt   fake of the InstalledApps port
    ├── apps/FakeAppArrangements.kt fake of the AppArrangements port: the arrangement in memory
    ├── apps/FakeAppCustomizations.kt fake of the AppCustomizations port: what the user set in memory; named(app, name)
    ├── apps/FakeAppInfoScreen.kt   fake of the AppInfoScreen port: whether the page exists, as the test sets it
    ├── apps/FakeAppImages.kt       fake of the AppImages port: draws what the test says, counting what it drew
    ├── apps/FakePreparedTiles.kt   fake of the PreparedTiles port: the tiles kept in memory, each for its drawing, with the shape a test makes where it asks for one; copies missing or damaged, tiles that can't be kept or don't read, as the test says; the drawings a preview made (made); with ManualJobs, failing if asked to prepare outside a job
    ├── appearance/FakeAppearanceSettings.kt  fake of the AppearanceSettings port: the appearance in memory
    ├── appearance/AppearanceChanges.kt       each option at each value but its default, in a context that offers it: what the catalog-wide tests draw (SAMPLE_WALLPAPER for the background's, wide or tall)
    ├── clock/FakeClock.kt          fake of the Clock port: a fixed time the test moves
    ├── jobs/ManualJobs.kt          fake of the Jobs port: the queued jobs run when the test says, all or the next one, in the real order; their priorities; whether one is running
    ├── pictures/FakePictures.kt    fake of the Pictures and PictureImport ports: the library in memory, each source's answer set by the test; a picture found see-through or not as its copy is made (learn)
    ├── pictures/FakePictureImages.kt  fake of the PictureImages port: draws what the test says, keeps what it drew
    ├── pictures/FakePreparedPictures.kt fake of the PreparedPictures port: every picture prepared but those the test says, for the cause it says, and those it can't; how often it was asked
    ├── wallpaper/FakeStoredWallpaper.kt fake of the StoredWallpaper port: the wallpaper kept in memory
    ├── wallpaper/FakeWallpaperFrost.kt  fake of the WallpaperFrost port: the frosted copy the test makes, and which wallpapers it was asked for
    └── pictures/FakeFolderPictures.kt fake of the FolderPictures port: the drop folders' pictures in memory
```

Packages are by topic (`appearance/`, `apps/`, `arrange/`, `clock/`, `jobs/`, `layout/`,
`pictures/`, `settings/`, `wallpaper/`, `content/`), each holding the models, rules and ports of that topic.

## Favorites lines

`AppArrangement.favorites` and `secondFavorites` are flat lists of app identities, empty by
default, independent of `order` and `hidden`. `homeApps` matches the two favorites lists together,
separately from the grid and hidden list, using the same activity-rename rules. The first
occurrence wins across the lines, including saved entries of absent apps. `ArrangedApps.favorites`
and `secondFavorites` expose only shown apps, with the same customization and identity as the grid;
hidden and unavailable favorites stay saved and return to their line when available again.

`favorite(app)` appends a shown app to the first saved line unless either line already names it.
`unfavorite(app)` removes it from both. `withFavorites(first, second)` replaces the shown favorites,
rejects inputs that are not shown, and keeps the first duplicate across both inputs. Saved hidden
and absent favorites stay in their original line after the nearest retained predecessor, or
first. These helpers return `AppArrangement` to save; they do not mutate `ArrangedApps` or fix an
automatic grid order. Hiding, showing and grid moves preserve both saved favorites lines.

`appActions` takes `inFavorites = false` by default. The grid adds an Add/Remove favorite toggle
after Hide. A favorites menu lists Move, Remove favorite, Rename, Tile banner and Info, never Hide;
Move is available even with a single favorite, which can move between lines.

`FavoriteMoveSession(arranged, app)` copies the two shown favorites lines once. `first` and
`second` are live read-only lists, `heldRow` is logical line 0 or 1, and `heldIndex` is local to
that line. Left/Right swap neighbors without wrapping; Down from the first line or Up from the
second removes the held app and inserts it at the same index, clamped to the other line's length,
including zero. Other vertical moves and horizontal edges return false. A successful move sets
`moved`, even if later moves return to the initial order. Both lists have capacity for all shown
favorites, so arrows need no new lists or backing arrays. `arrangement()` returns an independent
saved snapshot through `withFavorites`, retaining unavailable entries and leaving the grid alone.

`TileLayouts.favorites(firstCount, secondCount, width, height, editing = false)` shares the grid's
`tileSize(width)`, gap and name room, but puts favorites at the top left independently of grid
alignment. Each line scrolls horizontally instead of wrapping; flattened indices list the first
line then the second. `slot` remains in half-columns, like `TileMoves`; `row` always reports logical
line 0 or 1. Empty lines take no height normally, so a lone second line is visually promoted.
Editing reserves both row heights, including insertion targets, but adds no placeholder indices.
`indexToward` and `atEdge` refer only to existing tiles, even during editing; an empty row accepts
an app through `FavoriteMoveSession`, not a focus move. Vertical navigation clamps to the last
existing tile, whereas a held app may be inserted after that tile.

`FavoritesTest`, `FavoriteMoveSessionTest`, `TileFavoritesTest` and `AppActionTest` cover membership,
independent orders, hidden/uninstalled restoration, activity reconciliation, movement, geometry
and menus. Persistence is tested in `:platform`.

## Published TV content

`content/` holds the immutable `ContentCatalog`, channels and programs, the TV-listings access
state, and ports for listings (`TvContent`), URI artwork (`ContentArtwork`), publishing apps'
logos or icons (`ContentSourceImages`), safe playback launches (`ContentLauncher`) and the user's
controls (`ContentSettings`). Listings and images are slow reads in jobs, with a cancellation
predicate. `ContentProgram` optionally carries a logo URI, description, episode title, season and
episode display numbers, release date and public content ID, alongside playback duration.
`posterAspectRatio` is an optional positive poster width/height ratio; unknown metadata is null,
leaving the UI's default 16:9 shape. The content ID identifies copies within a publishing package;
row IDs belong to separate provider tables. `isEpisode` preserves the published episode type even when the optional labels are
missing. Display numbers stay strings because publishers may use labels rather than digits;
dates stay as published.
`TvContent.refresh` rechecks access after a permission change or an explicit retry and notifies
listeners on main, even when the access state is unchanged. Android is watched only while there
are listeners.

`ContentPreferences` keeps two independent, default-off opt-ins: Watch Next and app channels.
Watch Next has per-package exclusions and four independent type filters. Channels are identified
by `ChannelId` (package and provider id), with individual boolean overrides and a saved row order.
An explicit channel choice overrides the legacy `disabledChannelSources` package exclusion only
for that channel: its siblings and future channels remain excluded. No catalog load silently
migrates or discards those legacy choices. None of these controls writes another app's content
or changes the stock launcher's configuration.

`dismissedPrograms` stores local removals as `DismissedProgram` keys. `ContentProgram.dismissal()`
uses the package, whether `watchNextType` is present (Watch Next rather than preview), and the
nonblank public content ID; without one, it uses the exact intent URI instead. Only one identity
field is set, and neither is trimmed or interpreted. This survives republished row IDs and, with
a content ID, changed actions; fallback removals require the same action. All channel copies with
the same key are removed, without hiding another app's content or its Watch Next counterpart.

`ContentSources` derives Watch Next's actual publishers from the unfiltered catalog, not the
installed app list. `contentSourceNames` supplies device labels, deduplicating launcher activities
without home-screen renames; publishers with no launchable activity use their package names.
`orderedChannels` gives the settings and home screen one order, including disabled channels in
the settings. `movedChannel` exchanges adjacent published rows without wrapping, keeps absent
identities in storage, and appends new channels in default order.

`contentRows` applies those controls, excludes hidden source apps and Luncher itself as told by
the screen, rejects empty titles/actions and cross-owner channel cards, filters local dismissals,
removes duplicates and omits empty rows. Watch Next comes first, most recently engaged first; channels follow the saved
order, then source name and id for new channels, their cards by descending published weight. At most 12 rows and 20 cards per row
bound the rendered catalog. Models may hold more: the adapter also bounds what it reads.

`contentArtworkUris(catalog, preferences, excludedPackages)` unions every nonblank poster,
thumbnail and logo URI still named by eligible programs. It applies the same source, type,
channel-ownership, override, hidden-package and local-dismissal rules, but no row, card or
Featured selection limits. A URI shared by programs or feeds remains until none of their
eligible programs names it. Once a catalog is current, consumers call
`ContentArtwork.retain(uris, stopped)` in `Jobs` to prune memory and disk artwork; an initial
empty catalog while a restart's first read is pending must not clear the persistent cache.
Retention does not load or prefetch artwork. `FakeContentArtwork.retained` records independent
sets without deleting the fake's reusable `images` fixtures.

`featuredPrograms` selects up to ten NEW Watch Next entries while Watch Next and its NEW
type are enabled, in descending engagement time then id. Independently, enabled app channels
append at most four eligible entries each, in saved channel order (package and id for new
channels), with cards by descending published weight then id. Both sources require a title,
action, publisher and poster or thumbnail, and apply their own source/channel controls and the
screen's hidden/own package exclusions. Both sources filter local dismissals before their limits.
Channel entries do not consume the ten-release limit.

After selection, the final candidates are grouped by publishing package and interleaved round-robin:
first one entry from each app, then each app's second entry, skipping exhausted apps. App order
follows the first occurrence in the selected list; each app keeps its order across Watch Next and
all its channels. This changes only presentation order, not eligibility, deduplication or limits.

Channel candidates exclude copies already in enabled, usable Watch Next content, before its row
cap and without requiring its artwork. Dismissed Watch Next entries remain in this blocker set:
removing a Continue card must not immediately recommend another episode of its show. Matching is
package-scoped: public content IDs when both exist, otherwise the action or, for non-episodes,
the trimmed case-insensitive title. Different
explicit IDs keep same-title films distinct. The published episode type or an episode title,
season or episode number identifies an episode; a matching show title on either side then
excludes every channel episode or series card of that show. This depends on the publisher supplying consistent show titles. Copies across
channels and the selected NEW releases are also omitted without consuming a channel's four
places. Preview row IDs never collide with Watch Next row IDs.

The shared fakes, including `FakeContentSourceImages` (images by package and recorded size
requests), live in `src/testFixtures/…/content/`, with rule and fixture tests next to the
other domain tests. The Android adapters and URI security rules belong to
[`platform/`](../platform/README.md#optional-tv-content); the rows and their focus behavior to
[`feature/home/`](../feature/home/README.md), their controls to
[`feature/settings/`](../feature/settings/README.md).

## Writing models, rules and ports

- Models are immutable (`data class` with `val`s).
- Rules are plain functions or classes that take models and return models. They have no side effects,
  so they're testable without fakes. The exceptions are the rules that follow the user's key
  presses, `MoveSession`, `FavoriteMoveSession` and `TileFocus`: they keep state (the held app, the last move) and
  change it in place, so a key press allocates nothing
  ([`ARCHITECTURE.md`](../docs/ARCHITECTURE.md#rules), rule 5). It's still pure Kotlin, tested the
  same way.
- A helper the screens share that isn't a rule lives with its topic too: `LatestRequest`, in
  `jobs/`, the "latest request wins" of
  [`ARCHITECTURE.md`](../docs/ARCHITECTURE.md#background-work-and-changes-while-shown), built on the
  `Jobs` port and tested with `ManualJobs`; `Wallpaper`, in `wallpaper/`, state that outlives a
  screen, one per process, built on `StoredWallpaper`, `PictureImages`, `WallpaperFrost`,
  `AppearanceSettings` and `Jobs`, and tested with their fakes; `ReceivedPictures`, in `pictures/`, the shared pictures
  being added, built on `PictureImport` and tested with `FakePictures`; and `PreparedTileImages`,
  in `apps/`, the tiles' pictures prepared ahead and read, one per process too, built on
  `PreparedPictures`, `PreparedTiles` and `Jobs`, and tested with their fakes.
- Ports are interfaces named after what they provide (`InstalledApps`), not how
  (`PackageManagerApps`); adapters in `:platform` implement them. A port whose result is a UI type
  this module can't name is generic in it (`AppImages<Image>`), and so is one that takes an
  Android type (`PictureImport<Source>`, a Uri in the app). A slow port answers later, on the main
  thread, through a function it's given (`PictureImport.add`), with a sealed result each screen
  handles in an exhaustive `when` (`ImportResult`). One a screen may stop waiting for returns a
  `Cancellable`, whose KDoc says what cancelling stops (`PictureImport.add`: no answer, nothing
  added). A port has no default methods: the app's code is desugared for API 22, which moves a
  default's body out of the interface, and a fake in the instrumented tests' APK, built apart,
  calls it in the interface (`AbstractMethodError` on every API level). What's said from a port's
  answers is an extension function beside it (`PreparedPictures.isPrepared`).
- A port for state that changes while it's shown (`Clock`, `AppearanceSettings`, `AppArrangements`,
  `AppCustomizations`, `InstalledApps`, `Pictures`) is a port you can watch
  ([`ARCHITECTURE.md`](../docs/ARCHITECTURE.md#background-work-and-changes-while-shown)).
