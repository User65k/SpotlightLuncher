# feature/home/

SpotlightLuncher's home screen, `:feature:home`: the top bar with the time and the settings entry,
favorites and the app grid, their menus and moving apps, optional TV content and Featured, and
the wallpaper behind them. What a feature module holds and may use: [`../README.md`](../README.md); the
rules it follows: [`../../docs/ARCHITECTURE.md`](../../docs/ARCHITECTURE.md).

| | |
|---|---|
| Package | `com.luncher.launcher.home` |
| Depends on | `:domain`; `:ui`; `:feature:settings`, for `SettingsActivity`'s class and `TileBannerActivity.intent`, the screens it starts, and the settings panel's names, which the message that every app is hidden refers to |

## Layout

```
feature/home/
├── build.gradle.kts              luncher.android.library and Roborazzi; its dependencies
├── lint.xml                      lint's exceptions for this module's files
└── src/
    ├── main/
    │   ├── AndroidManifest.xml   HomeActivity, and how it behaves (below)
    │   ├── java/com/luncher/launcher/home/
    │   │   ├── HomeGraph.kt      the ports the home screen needs; Activity.graph
    │   │   ├── HomeActivity.kt   the home screen: reads the apps, shows those not hidden, opens them
    │   │   ├── TopBarView.kt     the top bar: the clock and the settings entry where the appearance puts them
    │   │   ├── ClockView.kt      the top bar's time and date, following the Clock port
    │   │   ├── OutlinedTextView.kt  a text on the wallpaper, with :ui's WallpaperOutline around it
    │   │   ├── HomeBody.kt      favorites and Featured above content; slides to the separate app grid
    │   │   ├── HomeFeatured.kt  cancellable poster/logo jobs, slideshow navigation, content action and rotation
    │   │   ├── FeaturedContentView.kt  captions and focus outline; FeaturedArtworkView draws slides behind the whole screen
    │   │   ├── HomeContent.kt   content opt-ins, provider changes and channel row editing; cancellable reads and visible artwork
    │   │   ├── ContentRowView.kt  horizontal published-content cards, their focus and bounded artwork
    │   │   ├── AppTilesView.kt   places the tiles where the domain's TileLayout says; scrolls
    │   │   ├── AppTileView.kt    one app: its image, or its picture as prepared, read, with its look, drawn by :ui's TilePainter;
    │   │   │                     focus zoom with a frame or a lift and shadow; its name; held while moved; drawn again once
    │   │   │                     its picture is prepared
    │   │   ├── TilePaints.kt     what every tile draws with: the painter, the name, the corners, the focus frame on or off, the shadow's outline
    │   │   ├── HomeWallpaper.kt  the wallpaper, the window's background, as the process's Wallpaper says
    │   │   ├── HomeWorking.kt    the one window while the wallpaper is drawn again or the tiles' pictures prepared, saying why
    │   │   ├── TileMenu.kt       a tile's menu: the domain's AppActions for its app, those the device can't do
    │   │   │                     dimmed, in a window above, below or beside it, its corners following the tiles'
    │   │   ├── SharedTileImage.kt  one app's pixels and masks, shared by its grid and favorites tiles
    │   │   ├── FavoriteMoveMode.kt  favorite-line moves, empty drop targets, and saving through FavoriteMoveSession
    │   │   └── MoveMode.kt       moving a grid app: keys to the domain's MoveSession, the top bar's title and hint
    │   └── res/                  the focused tile's zoom, or zoom and lift (animator/), the settings gear (its focus
    │                             disc is set in code, in the accent; its dip while pressed, animator/), home_activity.xml, the tile menu's layouts, theme
    │                             (Theme.Luncher.Home.Menu) and animations (anim/), home_* dimensions and strings, and their
    │                             translations in values-el/ and values-ar/ (docs/TRANSLATIONS.md)
    └── test/
        ├── java/…/home/          JVM tests; TestHomeGraph.kt: the ports a test gives the screen, and
        │                         the tests' Application (named in resources/robolectric.properties)
        └── screenshots/home/     reference images, committed
```

Everything but `HomeActivity` and `HomeGraph` is `internal`. The JVM tests' `TestHomeGraph` has
fakes of the ports but the real `BannerImages`, so the screenshots show tiles as the app draws
them, and a real `Wallpaper` over a kept wallpaper in memory (`FakeStoredWallpaper`); the
screenshots of a wallpaper draw it with the real `FilePictureImages` too.

## Manifest

The module declares `HomeActivity` and how it behaves; the intent filters that make it the home
screen and list it among the TV's apps are the app's ([`app/README.md`](../../app/README.md#manifest-why-each-part-is-there)).
The build merges the two.

| Element | Reason (don't remove without replacing it) |
|---|---|
| `launchMode="singleTask"` | Pressing Home returns to the same instance instead of stacking new ones. |
| `stateNotNeeded`, `clearTaskOnLaunch`, `excludeFromRecents` | Standard for home activities: always starts clean, never in Recents. |
| `screenOrientation="landscape"` | TVs are landscape. |
| `exported="true"` | Android starts it for Home and from the TV's app list; a shared picture opens it one of those two ways ([`settings/README.md`](../settings/README.md#adding-a-picture)). |
| `theme="@style/Theme.Luncher"` | Set on the activity rather than only on the app, so the JVM tests, which have no app manifest, show it as the app does. |
| `windowSoftInputMode="adjustNothing"` | The keyboard the [rename dialog](#renaming-an-app) opens doesn't slide the home screen up behind it to keep a low tile in sight (wallpaper, clock and all, a black band below); the dialog moves instead. |
| `supportsRtl="true"` | As the app declares it ([why](../../app/README.md#manifest-why-each-part-is-there)), so the JVM tests follow a right-to-left language as the app does: there the home screen still stays left to right. |

A home screen must not close on Back; how `HomeActivity` ignores it on every Android version is
explained in its comments.

## The home screen

The grid and favorites' copies of each app share one `SharedTileImage`: the rendered bitmap,
prepared masks and fixed shaders, refreshed once when its size or prepared picture changes.
Their focus, held styling, placement and frosted backdrop remain independent. The state is kept
only by the live tile views, not in another process-wide image cache.

### Favorites and apps

Favorites are the default app surface. `home_favorites` uses `AppTilesView` with the domain's
`TileFavorites` layout: two independently ordered horizontal lines, with the second hidden when
empty except in `FavoriteMoveMode`. Both lines retain the grid's tile size and appearance and
scroll horizontally rather than wrapping. A lone populated second line is compacted visually;
editing restores both logical lines so an app can move back to the first.

Each populated line has a non-focusable All Apps indicator against the screen's left edge:
`FavoriteAppsIndicator` draws a 22 dp dark translucent pill with rounded right corners, a thin
light contour and the `home_apps` grid icon, all at 80% opacity. Only the focused line's pill
is shown: it sits at x = 0 while that line's first card is focused and slides to −12 dp at
later cards, without fading. It hides immediately when focus leaves the line. The pill stays
at the edge as the favorites scroll horizontally, follows its line vertically, and is hidden
while moving an app. The empty page's Apps entry uses the same icon above its label.

`HomeBody` keeps `home_apps`, the full app grid, on a separate sliding page. An inactive page is
invisible and excluded from focus and accessibility search. Left or Right at a favorite line's
respective edge opens the grid at the opposite edge of the corresponding grid row (the second
favorites line uses grid row two, or row one if there is no second row). Back or Left/Right
outward at any grid row's edge returns to the departed favorite or its nearest remaining
neighbor. An edge return slides in the direction pressed; Back reverses the entry slide. With no favorites, `home_apps_entry` opens the grid and stays reachable even with no
shown apps. Home ends editing, closes menus and panels, and restores the startup view from
anywhere: the favorites page scrolled to the top, with its first displayed favorite focused, or
the Apps entry when there are none. Back still restores the departed favorite. Featured and published-content rows stay
on the favorites page; the top bar is shared by both pages. Each slide updates the tile origins
so frosted backdrops and menu placement follow their actual positions. Entering the grid cancels
Featured's pending artwork and rotation until the favorites page returns, keeping the ready slide.

Hold OK on a favorite to open its menu, which offers Move and Remove from favorites instead of
Hide. The grid's long-press menu offers Add to favorites or Remove from favorites without changing
grid order. Adding a favorite leaves the app in the grid; removing a favorite neither hides nor
uninstalls the app. While moving a favorite, Left/Right reorders its line and Up/Down transfers it
between the two lines. `FavoriteMoveSession` owns these changes; `FavoriteMoveMode` forwards the
keys, holds the tile, shows empty drop targets, and saves on OK, Back or stopping. Membership and
both line orders live in `AppArrangement`, preserving hidden or temporarily missing apps
independently of grid order.

INFO on either app page invokes the same App info action as the tile's menu, only when that
settings page exists. PROG_RED (the remote's red button) toggles the focused grid app's favorite
membership through the same arrangement rules. Both act once on a tracked, uncancelled release,
not while moving an app or channel; neither acts on content cards or the settings gear, and
PROG_RED does nothing on favorites or the Apps entry.

### The app grid

The top bar stays in place on both pages, with the time and date in the device's language and
hour format. Below it, the full app grid contains the TV apps (activities with `MAIN` + `LEANBACK_LAUNCHER`) as tiles of
their banners, which scroll: by name, as the device's language sorts words, until the user
reorders them, as many per row as fit at about
`TileGeometry`'s tile width (154 dp: five on a 16:9 TV, more on a screen wider in dp, e.g. 1080p
at 160 dpi). An app's name is the one the user gave it, where they did, else its label: below
its tile, on the card drawn for an app without a banner, in the order by name, and for a screen
reader (the tile's description, its menu's pane title). OK opens the focused app. Each part does
one job, so a new arrangement, image source or top bar item changes one of them:

| Part | Job |
|---|---|
| `homeApps` (`:domain`) | which apps show, in which order, and which are hidden: the installed apps matched to the stored `AppArrangement` ([Hidden apps](../settings/README.md#hidden-apps)), each a `HomeApp` with what the user set for it, matched the same way (a reinstalled app, or one whose update renamed its activity, keeps its name) |
| `AppCustomizations` (`:domain`), `PreferencesAppCustomizations` (`:platform`) | what the user set for each app (its name, its tile's picture), and when it changes; kept apart from the arrangement |
| `Appearance` (`:domain`) | how the home screen looks, as the user set it in the [appearance editor](../settings/README.md#appearance), in parts: `TileGeometry` (the tiles' width, the gap between them, their vertical and horizontal alignment, whether the app names show: below the focused tile, below every tile, or not at all), `TileStyle` (their corners: a radius, 16 dp by default, or round ends; the focus frame: on by default, else the focused tile lifted), `TopBarAppearance` (whether the time and the date show, the clock's side, the time's side of the date), `Background` (the wallpaper: a picture of the picture library, or none, its fit, position, dim and blur). [Below](#appearance): how each part is applied. |
| `AppearanceSettings` (`:domain`), `PreferencesAppearanceSettings` (`:platform`) | the stored appearance, and when it changes |
| `TileLayout`, `TileLayouts` (`:domain`) | where each tile goes and how big it is; `TileGrid` lays out the full app list, while `TileFavorites` keeps two independent horizontal lines. The grid has with as many columns as fit tiles of about the geometry's width (`TileGrid.columnsFor`), so tiles keep their size next to the top bar's text on any screen. `TileLayouts` is the only place that picks the arrangement, for the tiles' places and for moving an app alike. |
| `TileFocus` (`:domain`) | where each arrow takes the focus among the tiles ([below](#focus)) |
| `AppTilesView` | lays tiles out where the `TileLayout` says, moves the focus where the `TileFocus` says, and scrolls to the focused one; holds the `TilePaints` its tiles share |
| `bannerFor` (`:domain`) | which image a tile shows: the app's banner, the card of its icon and name for an app without one, or a picture of the library the user chose for it ([below](#a-tiles-picture)) |
| `AppImages` (`:domain`), `CachedBannerImages` and `BannerImages` (`:platform`) | draws the app's own image into a bitmap of the tile's size, or reads the one an earlier start drew |
| `PreparedTileImages`, `PreparedTiles` (`:domain`), `FilePreparedTiles` (`:platform`) | a tile's picture, prepared ahead in jobs and kept, read as the tile is drawn ([below](#a-tiles-picture)) |
| `AppTileView`, `TilePainter` (`:ui`) | draws that bitmap, a see-through picture's look, the focus zoom with the frame or the lift ([below](#appearance)), with the corners `TilePaints` gives, and its app's name below it if the geometry says (while focused, or always); while its app is [moved](#moving-an-app), a white frame |
| `Clock` (`:domain`) | what time it is, in which time zone and hour format, and when that changes |
| `AndroidClock` (`:platform`) | reads those from Android, and watches the time broadcasts only while something listens |
| `ClockView` | formats a reading in the device's language; the time and the date side by side, in the order the top bar gives, either or both hidden |
| `topBarLayout` (`:domain`), `TopBarView` | which edge of the top bar the clock and the settings entry are at, the time's side of the date, and whether each of the two shows; the view moves its items there |
| `HomeActivity` | reads the apps, their arrangement and what the user set for them in `onStart`, so a change made while it was hidden shows as soon as it's visible again, even behind the settings panel; when the shown apps changed, creates tiles for new ones (an updated app is new: its banner may have changed; so is a renamed one, or one whose tile's picture changed, whose tile alone is drawn again) and drops the others. Without tiles, says why: nothing installed, or everything hidden. Starts the clock and follows the wallpaper, the tiles' pictures being prepared, the appearance, the arrangement, the names and the installed apps in `onStart`, and stops all seven in `onStop`: an app hidden or shown in the settings, or hidden from its tile's menu, shows at once, and so does an app renamed, given a picture, installed, updated or removed; moving an app saves without reading the apps again, and an app changed while moving one shows when that ends. When the focused app is gone (hidden, removed), the focus goes to the tile now in its place, or the last one; without tiles, to the settings entry. Opens the [settings panel](../settings/README.md#the-settings-panel) on OK on the gear or on the Menu key. A long press of OK on a tile opens [its menu](#a-tiles-menu); [moving an app](#moving-an-app) gets every key first while it's on. |

### A tile's picture

A tile shows its app's banner, or, for an app without one, a card of its icon and name; or a
picture of the library the user chose for it (`AppCustomization.image`, a `TileImage`: the
picture, filled from its middle or a side, or stretched, and the tile's look), which `bannerFor`
gives as `Banner.Picture`, with the app's own image to show where the picture isn't prepared. The
picture is **prepared ahead, and only read here**: drawn in a job from the picture's working copy,
decoded at about the tile's size, never from the original, a photo whose decode would hold up
the start, and kept for good (`FilePreparedTiles`, in the app's private files), so the home
screen's main thread never decodes a picture. It's prepared at Save in the tile banner picker
([`settings/README.md`](../settings/README.md#tile-banner)), and by the home screen behind its
window where it isn't for the tile as it is ([below](#preparing-the-tiles-pictures)). What a
tile's picture is prepared for is its drawing (`TileDrawing`): the picture, its framing, what the
tile's focus follows, and the tile's size (`:ui`'s `homeTileSize`, the size `TileLayouts` gives
in the screen's width less the home screen's padding at the sides, which `:ui` holds, so the
picker prepares the same size; `HomeLayoutTest` checks the tiles laid out are that size). Its
backdrop isn't: it's drawn live. Kept with the image: whether it's see-through, and, where the
focus follows a see-through picture's shape, that shape's masks at half scale, which the tile's
look is drawn with ([below](#appearance)).

A tile whose picture isn't prepared for its drawing (none yet, the TV switched resolution, an
update draws pictures otherwise) shows its app's own image, kept as that, so the picture shows as
soon as it's prepared. One that doesn't read (damaged) shows its app's own image, and is prepared
again, once. A tile that no longer shows a picture (the app uninstalled, its picture deleted from
the library, [`settings/README.md`](../settings/README.md#background), or its own banner chosen
again) has what was prepared of it deleted.

### Preparing the tiles' pictures

The home screen prepares the missing tiles' pictures, behind its window. At each read of the apps,
and when the appearance gives the tiles another size, it tells `PreparedTileImages` (`:domain`,
one per process, made by `AppGraph`, the same the tile banner picker saves through) what every
installed app's tile showing a picture is drawn from, hidden ones' too, so showing an app again
never waits (`ArrangedApps.tileDrawings`). Those not prepared for it are prepared in jobs
(`JobPriority.PICTURE_SCREENS`), the picture's working copy first where it isn't made for the
screen, then the tile, while the window says why: "Fitting the tile banners to this screen…" when
each one is for a tile of another size, "Processing tile banner…" while a tile saved in the
picker isn't done yet (the user went home meanwhile), else "Updating the tile banners…". It's the
wallpaper's window, which says the wallpaper's cause first when both are due
([below](#the-wallpaper)), and takes every key. It asks only when what the tiles are drawn from,
or their size, changed since, so a return to the home screen costs nothing.

A working copy found damaged as a tile is prepared is deleted and made again at once, then the
tile; found damaged again, the tile is given up. So is a tile that doesn't read. A tile that can't
be prepared (its picture's original unreadable, a full disk) is given up until Luncher starts
again, keeping its app's image, so nothing is tried again and again; saving it again in the
picker tries once more. As each tile is prepared, it's drawn again
(`AppTileView.followPreparing`), nothing else laid out. The preparing goes on when the home screen
stops, and its tiles show their pictures when it's back. What's kept is what the tiles show: a
tile that leaves them has its file deleted, in a job, and the first preparing of a process deletes
every file no tile names.

### The top bar

`home_top_bar` in `home_activity.xml`, a `TopBarView`, holds the clock at one edge and the settings
gear at the other: by default the clock at the left, the time before the date, and the gear at the
right; the appearance can swap them, and hide the time, the date or both. With both hidden, the
gear is at the right, wherever the clock's side says. The domain's `topBarLayout` decides where
each goes, so the editor's preview shows them alike, and the settings panel opens on the gear's
side ([`settings/README.md`](../settings/README.md#the-settings-panel)). A hidden time or date is invisible, not gone:
the bar keeps its height, so the tiles below it never move. Left and right are the screen's in every language
([why](../../app/README.md#manifest-why-each-part-is-there)); later items (e.g. status
indicators) go with the settings gear. The time always gets its room first; a date too long for
what's left ends in "…". Each item that shows device state
that changes (the time, later e.g. the network) gets it from a port you can watch
([`ARCHITECTURE.md`](../../docs/ARCHITECTURE.md#background-work-and-changes-while-shown)), with a
fake in `:domain`'s test fixtures that the test moves
([`FakeClock`](../../domain/src/testFixtures/kotlin/com/luncher/domain/clock/FakeClock.kt)), and is
a view with `start(port)` and `stop()`, called from `HomeActivity`'s `onStart` and `onStop`.

Everything the home screen draws straight on the wallpaper (the bar's items, the title and hint
while moving an app, the message without apps) has a thin dark edge (`:ui`'s `WallpaperOutline`, which
the editors' preview of the home screen draws too), so it reads on any picture, a white one too:
0.75 dp past the shape, in the plain background's color at 80 %, so on the plain background it
doesn't show. It's drawn under the shape, so it never thins it, and only when the shape is drawn,
so it costs no memory and no time between redraws. An outlined text's padding has room for the
edge, so its view never cuts it. A new item in the bar brings its own: a text is an
`OutlinedTextView`; an icon, a vector, draws the same path stroked in `wallpaper_outline` first,
as the gear does (`home_settings.xml`). `HomeOutlineTest` draws each item of the bar, and the
message without apps, alone on white, and fails for one without it. The secondary texts (the date,
the hint, the message without apps) are 70 % white on the plain background, and an opaque light
grey (`text_secondary_on_picture`) over a picture (`HomeWallpaper` says when one shows):
translucent, they took a light picture's colors, muddy inside their dark edge. The editors'
preview draws the date's block alike.

The bar itself isn't focusable. An item that should be reachable with the D-pad (the settings
gear) is a focusable view in it. Up from the first favorites line reaches a ready featured
slideshow, then the gear; without a slideshow, and from the grid, it reaches the gear directly ([Focus](#focus)). In the bar, Left and Right move only among its
items, in the order they're laid out, and do nothing at its ends, where Android's search would go
on to a tile below; Down goes back to the tiles. Focus in the bar stays there when the apps change
on a return to the home screen; otherwise it stays on the same app.

What keeps it light:

- **One bitmap per tile, at the tile's size.** A banner resource is usually 640×360 px or more;
  only the scaled copy is kept, and drawing a tile copies it once. A see-through picture whose
  focus follows its shape adds its two masks, at half the tile's scale, one byte a pixel. Its
  glass costs no pass of its own at rest: it's in the picture's pass, so only the focused tile,
  and the one the focus leaves, draw it apart. Frosted is the costliest look: two passes at rest
  (the frost with its tint, then the picture), and drawn again at each frame of a scroll.
- **Only new apps cost a bitmap.** Coming back to the home screen, or an app changing while it's
  shown, reads the app list again, but keeps the tiles, their bitmaps and the focus when it's the
  same; when an app was installed or updated, only its tile is new. Changes are heard from
  Android, not looked for: nothing runs between them, and a burst of them (an app store's
  updates) reads the list once.
- **Nothing allocated per key press in Luncher's code.** `TileFocus` keeps its last move in place;
  the zoom (and the lift), and its dip while OK is held, is a state animator created with each
  tile (the gear's, with the view), as are the name's fade and the hold that opens the menu; scrolling reuses one `Scroller`.
  Android 5 still allocates inside its animators each time they start, about 2 KB a focus move.
- **Layout passes only when the tiles change.** Focus, zoom and scrolling redraw without
  measuring or laying out again. The clock's text changes once a minute, which lays out the top
  bar only, not the tiles.
- **Nothing runs while the home screen is hidden.** The clock's broadcast receiver exists only
  from `onStart` to `onStop`, and the wallpaper, the appearance and the arrangement are followed
  only then; a wallpaper being drawn goes on, as it's the process's
  ([below](#the-wallpaper)).

### Appearance

The home screen reads the user's `Appearance` in `onStart`, then again whenever the port says it
changed, until `onStop`, and hands each part to the one view that draws it. Each view compares its
part with `==` against the one it has, so an unchanged part costs nothing: every return to the home
screen reads an equal appearance. What a change costs depends on the part:

| Part | Goes to | A change costs |
|---|---|---|
| `TileGeometry` | `AppTilesView.tileGeometry` | a new layout from `TileLayouts` (it's an input of the layout, with the width, the height and the number of tiles), and a layout pass; new banner bitmaps only for tiles whose size changes, so a new placement, or the name shown, draws none |
| `TileStyle` | `AppTilesView.tileStyle` | the radius and the focus frame in the `TilePaints` all tiles share, and a redraw; the frame turned on or off also gives each tile the state animator that lifts it or not: no layout pass, no new bitmaps |
| `TopBarAppearance` | `TopBarView.appearance` | the bar's items moved (focus on the gear stays), and a layout pass of the bar only |
| `Background` | `HomeWallpaper.show` | the window's background: the picture kept at the screen's size, or drawn again in the background while a window says so ([below](#the-wallpaper)); nothing else is laid out or drawn anew |

The appearance editor, and the background editor it opens, cover the home screen whole, so the
home screen is stopped while the user changes it, and applies the result once, when it comes back
([`ARCHITECTURE.md`](../../docs/ARCHITECTURE.md#appearance)); a background saved there is drawn
before it's stored, so it's ready by then.

Where the tiles go is the layout's decision (`TileLayouts`, from the geometry's alignments): rows
keep the apps' order and are as wide as the space, and a row that isn't full goes at the left,
in the middle or at the right. In the middle, it keeps the other rows' gaps, so it's half a column
off them when the tiles it lacks are an odd number. The rows go at the top of the space below the
top bar, in its middle (with three rows, the second in the middle; with two, the gap between them)
or at its bottom, if they fit it; otherwise they start at the top and scroll. Centered or at the
bottom, a full bottom row puts the short row first rather than last.

Every tile is drawn by `:ui`'s `TilePainter`, one the tiles share (in `TilePaints`), from the
tile's own `TileParts`, made with each new bitmap: the home screen and the tile banner picker's
preview draw the same way, and a frame is drawn one way only. With rounded corners (the default),
each tile fills a rounded rectangle with its bitmap through a shader made with the bitmap, when
its size changes; the focus and held frames follow the same corners. The radius in pixels is the domain's (`Corners`): at most
half the tile's height, which is what round ends are, so they're half circles on any screen. A new
radius draws the same bitmaps, so no banner is drawn again. Drawing allocates nothing, with or
without rounded corners.

The focused tile zooms by 1.15 (`home_tile_focus.xml`, `:ui`'s `FOCUSED_TILE_ZOOM`). With the focus frame on
(`TileStyle.focusFrame`, the default), it has a frame in the theme's accent, its vivid tone
(`ColorRoles.homeAccent`, Orange by default), drawn inside its edge, so it's as big framed as not.
With the frame off, it rises toward the viewer instead, at the same zoom (`translationZ`,
`:ui`'s `tile_lift`, in `home_tile_lift.xml`), so
Android's renderer casts its shadow from its outline, a rounded rectangle with the tiles' corners
(`TilePaints.tileOutline`, from :ui's `TilePainter.outline`), a pixel inside the tile's edge, its
radius a pixel less. Under an opaque outline Android leaves the shadow out up to the outline's edge
(from API 28 on, as a rectangle with square corners), so an outline exactly the tile's left the
pixels its anti-aliased edge only partly covers over bare wallpaper: a bright sliver along the
bottom edge and in the bottom corners, up to 62 levels in 255 on API 28 to 36. A pixel inside,
the shadow is whole up to the edge and a pixel smaller, which doesn't show. The shadow is the
GPU's, as for any raised view since Android 5: no blurred bitmap, no software layer, nothing drawn
per frame in Luncher's code; `AppTilesView` doesn't clip its tiles, so it shows past the tile. A
held tile has a white frame, with the frame on or off, and the same zoom: the white frame tells it
apart from one only focused.

While OK is held on the focused tile, it dips a little: its zoom eases back to 1.10 in 80 ms, and
a lifted tile comes down to half its lift (`:ui`'s `tile_lift_pressed`); once the press ends, it
comes back in the focus's own time. So the press shows at once, before the app opens or, after the
hold, the menu ([A tile's menu](#a-tiles-menu)): without it, the tile showed nothing until then.
It's an item of each state animator, for the pressed state, so a press only starts animators made
with the tile. A short press opens the app as OK is released, the dip shown by then; on a long
press, the menu takes the focus, Android ends the tile's press, and the tile zooms back while the
menu grows out of it. The settings gear in the top bar dips too (to 0.88, `home_settings_press.xml`,
a state animator of the gear's view), so a press of OK on it shows before the panel opens; the
Menu key, which also opens the panel, presses nothing. While the panel is over it, the home
screen's window has the panel's closing animation (`Animation.Luncher.Home.UnderPanel`), as Android
reads it from there, and its own again a moment after it's back
([why](../../ui/README.md#the-design-system)): that one is what the Home key plays, coming back from an app.

A see-through picture of the library has the tile's look (`TileLook`, set in the [tile banner
picker](../settings/README.md#tile-banner)), which the painter draws; an opaque picture, or an
app's own image, has none, and looks as above, whatever look is stored. Behind the picture, inside
the tile's rounded shape, its **backdrop**: nothing (None), a white glass (Light glass, 12 %
white, 26 % focused, the default), a black one (Dark glass, 30 %, 45 % focused), or the wallpaper
behind the tile, blurred, under 10 % white, 20 % focused (Frosted; without a wallpaper, Light
glass). Its **focus** follows the tile, as every tile's, or the picture's shape:
- **Tile, framed:** the frame inside the tile's edge, as on every tile, around the glass.
- **Tile, lifted:** Android's shadow of the tile's outline, lighter (the outline's alpha at 0.3),
  since it shows through the glass; Frosted's whole, as an opaque tile's, while there's a
  wallpaper: its frost is opaque, so nothing shows through it. Without a backdrop, a light card
  (22 % white) comes with the focus: Android's shadow would otherwise show through the picture's
  see-through parts as a dark box behind nothing.
- **Shape, framed:** no frame inside the edge; a band in the accent around the picture's shape,
  drawn from the shape's band mask, prepared with the tile.
- **Shape, lifted:** the tile zooms, but doesn't rise (`home_tile_focus`, no outline shadow): the
  picture casts its own soft shadow, from its shadow mask, under it, darker and lower as the focus
  comes.

The glass, the band and the picture's shadow come and go with the focus, in the zoom's time,
through the animator the name fades with: made once per tile, and run only for a tile whose look
follows the focus, or whose name fades. The frame shows at once, as it always did. A held tile has
its white frame, not the band. The masks, at half the tile's scale, are drawn twice their size,
filtered, through matrices made with the tile's parts; the glass is a rounded rectangle in a paint
kept for it, and at rest, in the picture's own pass, through a shader made with the parts
([`../../ui/README.md`](../../ui/README.md#layout)): drawing a look allocates nothing either.
The tile's look changes how its state animator lifts it, so it's chosen again with a new style
and with a new bitmap (the picture prepared, which the app's own image stood in for).

A Frosted tile draws its part of the wallpaper's frosted copy ([below](#the-wallpaper)), which
covers the window as the wallpaper does: the painter moves and scales the canvas so its space is
the copy's, the tile's zoom undone around its middle, and draws the tile's shape there, through a
shader made once with the copy, the tint composed in (`TileFrost`); a shader's matrix changed at
each draw would make Android build the shader again. So the tile needs where it is in the window:
`AppTilesView` keeps the origin of its tiles there, found as it's laid out and scrolled, and a
tile adds its own place. Android doesn't draw a view again when it only moves or zooms
(scrolling, the focus's zoom, the held tile's, an app moved), so the Frosted tiles draw
themselves again then, and only they: `AppTilesView` tells them as it scrolls or is laid out, a
tile as its zoom changes (`setScaleX`, its `animate()`) or it's placed elsewhere (`onLayout`). A new
wallpaper, or none, draws them again too.

With the app name shown (`TileGeometry.appName`, Off by default), a tile draws its app's name
centered below it, in the primary text color, cut with "…" to the tile's width, outlined as
everything on the wallpaper is ([The top bar](#the-top-bar)): When focused, the focused tile only,
the name fading in and out with the focus in the zoom's time; Always, every tile, at all times,
nothing fading. It's drawn
with the tile, past its bottom edge, so it zooms and lifts with it; its text is cut once per tile
size, and the fade is an animator made with the tile, so a focus move only starts it. The rows leave
it room, the same either way: `TilePaints.nameHeight`, the gap and a line of text at the largest zoom a tile gets,
measured by `:ui`'s `TileName` (which the [appearance editor's
preview](../settings/README.md#appearance) measures with too), is the room `TileLayouts` keeps below
each row, the last one too, so a name never covers the next row, and the rows at the bottom end that
much higher. Scrolling to a focused tile shows its name too. The room doesn't change where the focus
or a moved app goes.

### The wallpaper

The `Background` part's picture is the window's background (`HomeWallpaper`), behind the top bar
and the tiles, at the screen's size, filling the screen at the position the user chose, or
stretched, dimmed and blurred as set. It's drawn once and kept, apart from the image caches, as
one file in the app's private storage (`StoredWallpaper`,
[`platform/README.md`](../../platform/README.md#pictures)), so a start reads it on the main thread
and the home screen's first frame has it, as the tiles' images. The editors' previews draw it too,
shrunk, while it's of their background (`Wallpaper.readyFor`), so it's in theirs at once as well
([`feature/settings/README.md`](../settings/README.md#appearance)).

`Wallpaper`, in `:domain`, says what the wallpaper is: none, ready, or being drawn and why. One
per process, it's the same for every screen, and the home screen follows it from `onStart` to
`onStop`. When the one kept won't do, `Wallpaper` draws it again in the background, the first job
in line (`JobPriority.WALLPAPER`), the latest request winning, and replaces the kept one when it's
done. Meanwhile the home screen shows its plain color, and a window over it (`WorkingDialog`, from
`:ui`) says why, taking every key, Back too, so the wait reads as one, not as a screen that's
stuck: "Fitting the background to this screen…" for a screen of another size (the TV switched to
4K, say), "Updating the background…" when the one kept is of something else, was drawn by another
version, or is lost. The window shows for half a second at least, so it never just flashes. It's
the home screen's one window for a wait (`HomeWorking`): while the [tiles'
pictures](#preparing-the-tiles-pictures) are prepared too, it says so once the wallpaper is drawn,
its message changed, never closed and opened again in between. A
drawing goes on when the home screen stops, and shows when it's back. A wallpaper saved in the
background editor is drawn the same way; if the user goes home before it's done, the window says
"Processing background…", as the editor's did.

With the wallpaper comes its frosted copy, the [Frosted tiles'](#appearance) backdrop
(`WallpaperFrost`): an eighth of the screen's size, strongly blurred, made in the same job right
after the wallpaper is drawn, from it, kept in the same file and read with it, so a wallpaper is
never ready without it, and a start has both at once. It's made with every wallpaper, Frosted
tiles or not: it's small, and saving a tile's look never waits for it. A wallpaper kept before
frosted copies were reads as none, and is drawn again once ("Updating the background…").

A picture that's gone (deleted in a picture editor, which sets the wallpaper to none, or its
file lost) is no wallpaper, and without one, none is kept: asked for none, `Wallpaper` deletes the
kept file. The wallpaper takes about 8 MB of memory at 1080p while shown, its frosted copy about
130 KB.

| Part | Job |
|---|---|
| `Background` (`:domain`) | the picture, or none, and how it's drawn: fit, position, dim, blur |
| `WallpaperDrawing`, `whyDraw` (`:domain`) | what a wallpaper is drawn from (the picture, its style, the screen's size), and why the one kept won't do |
| `Wallpaper` (`:domain`) | the wallpaper as it stands, one per process, made by `AppGraph`: reads the one kept, draws it again when it won't do, saves a new background (drawn, then stored), forgets a deleted picture |
| `StoredWallpaper` (`:domain`) / `FileStoredWallpaper` (`:platform`) | the one wallpaper kept, with its frosted copy, a file replaced in one step |
| `WallpaperFrost` (`:domain`) / `BlurredWallpaperFrost` (`:platform`) | the wallpaper's frosted copy, made in the wallpaper's job |
| `PictureImages` (`:domain`) / `FilePictureImages` (`:platform`) | draws the picture at the screen's size, keeping nothing |
| `HomeWallpaper` | the window's background as `Wallpaper` says, and the frosted copy to the tiles (`AppTilesView.frost`) |
| `HomeWorking` | the window while the wallpaper is drawn or the tiles' pictures prepared (`PreparedTileImages`, a tile saved in the picker among them), as both say: the wallpaper's cause first |
| `WorkingDialog` (`:ui`) | that window: a spinning wheel and why, taking every key, half a second at least |

### Focus

Within the full app grid, Left and Right go to the next tile along the row; at its ends,
`HomeBody` returns to the favorites page ([above](#favorites-and-apps)). Up and Down go to the
next row's tile nearest across, which in full rows is the one right above or below; of two as
near, which a centered row half a column off puts on either side, the left one. Right after a move
Up or Down, the opposite key goes back to the tile it came from, even where another is as near or
nearer, so Down then Up is always a round trip; a move Left or Right forgets the way back. Up out
of the first row reaches the top bar. On the favorites page it first reaches a ready
[featured slideshow](#featured-new-releases), or the bar directly without one; Down from the
bottom favorites line reaches optional content when present ([below](#optional-content-rows)).
Down out of the full app grid's bottom row stays there.

`TileFocus` (`:domain`) decides tile-to-tile navigation; `AppTilesView` asks it in `focusSearch`, and forgets
its last move whenever a tile moves. Android's own search would go to the nearest view that way
anywhere on the screen: past a row's end to a tile of another row, and to the settings gear, which
on a 1080p TV ends a pixel right of the last tile, as the tiles' width rounds down. It only takes
Up out of the tiles when no ready slideshow supplies that edge. `HomeBody` handles the page
handoffs and the favorites' Featured and content edges.

### Optional content rows

Published content stays on the [favorites page](#favorites-and-apps), never in the separate app
grid, which keeps its own tiles, alignment, menus, stored order, move mode and scrolling.
`HomeBody` gives favorites the viewport below the fixed top bar, less a ready Featured header
where one exists. Without one it has the original viewport height. Published content follows
this whole section, starting at the body's original height. Down from the bottom favorites line
reaches the first content card; Up returns to the tile it left, or a remaining tile if that app
was removed. With no favorites, Down from the Apps entry reaches content, and Up returns to that
entry. Down from the settings gear reaches the active app page, not a content card that scrolling
has put closer to it. An app being moved never leaves its app surface for content.

#### TV listings access

Watch Next and app channels require Android 8.0 or newer with a compatible TV listings provider.
Both master switches are off by default. In **Settings → TV content**, allow access to TV listings,
then enable Watch Next, app channels, or both. **Watch Next apps** selects publishing apps;
Watch Next's type filters are Continue watching, Next episode, New and Watchlist. **Channels**
controls individual published channels. These choices affect only SpotlightLuncher: channels need
not be enabled on the stock home screen, and empty published channels can be toggled before their
apps add content. Published channels are on unless individually disabled; the **App channels**
master switch controls whether they show. Watch Next stays above the app channels.

In Channels, Right on a channel starts reordering, Up/Down moves it, and Left, OK or Back ends
editing. A channel hidden from the home screen can be re-enabled in this same settings list.
Home-screen row editing is described [below](#reading-and-showing-content); both screens share
one saved order and visibility.

TV listings access is requested only from the content settings; being the default home app does
not itself grant it. Firmware without a working permission prompt may need an ADB grant, if its
provider supports the standard permission:

```bash
adb shell pm grant io.github.user65k.spotlightluncher android.permission.READ_TV_LISTINGS
```

For a debug build use `io.github.user65k.spotlightluncher.debug`. This grant does not expose private
or non-searchable listings, and cannot add a missing TV provider. These are installed application
IDs, not the unchanged Kotlin namespace or activity class names.

#### Reading and showing content

`HomeContent` follows `ContentSettings` from `onStart` to `onStop`. With both master opt-ins off,
no provider is watched or read, and no content changes the layout. With an opt-in, `TvContent`
is watched over the same lifetime. Once subscribed, home calls its main-thread
`refresh` to recheck the grant and provider recovery, then returns. The required notification
starts the one initial read, whether it arrives synchronously or is posted to main; home never
starts a second read alongside it. Resuming from a panel while still started rechecks it too;
the first resume after start skips this duplicate check. Neither check runs with both opt-ins
off or after home stops. Access other than `AVAILABLE` leaves no rows and opens no permission
dialog: permission is managed in settings. Reads run through `LatestRequest` at
`JobPriority.CONTENT`; results return through a main-thread `Handler`. A
new event drops the old request, and stopping home cancels queued work and prevents late results
from reaching its views.

`contentRows` in `:domain` supplies the order, filters and bounds, including the per-source
controls, individual channel choices and ordering, and Watch Next types. The screen passes source
names and excludes SpotlightLuncher and packages whose launchable activities are all hidden. It renders only the domain's bounded rows and cards.
A card's title and the Watch Next source label use the same outlined text as the top bar.
Long titles end in an ellipsis without focus and use Android's repeating marquee only while the
card and its window have focus; opening a menu or leaving the card restores the ellipsis without
changing the row's geometry. The marquee's outline follows both scrolling copies through
`TextView`, tinted with a solid shader so Android 16's paint copies keep the stroke dark. Switching
modes rebuilds an already-laid-out one-line title within its own bounds, without laying out its
ancestors and cancelling the body's normal smooth scroll. Real text, font and size changes still
request layout normally.
Channel cards omit the visible source label because their heading already identifies the app;
the source stays in each card's accessibility label. A channel row with any descriptions reserves
one full-width, fixed two-line description area below its cards. Only the focused card supplies
its text; a card without a description or focus leaving the row clears it to `INVISIBLE`, keeping
the slot and row geometry. Rows with no descriptions and Watch Next reserve no such area. The
focused card also exposes its own description to accessibility, never a neighboring card's.

Cards use the published `posterAspectRatio`, defaulting to 16:9 when absent or invalid, with
`FIT_CENTER` artwork rather than a landscape crop. The poster's bounding box and the image-to-image
gap come from the app grid's `TileLayouts`, using the same viewport width and `TileGeometry`.
Landscape artwork matches an app tile to the pixel; portrait cards become narrower rather than
taller. The card's focus frame lies outside that box and does not add to the image gap. Appearance
changes resize existing rows, and artwork loads follow the newly displayed dimensions. Mixed
shapes align their captions at the bottom of the strip. Watch Next and app channels share an
8 dp gap between the heading and the card strip. Each row has 16 dp of bottom gap in addition
to the strip's bottom focus-zoom clearance.

Only content the source apps publish and make readable can appear; some apps publish nothing a
third-party launcher can read. This is not access to a streaming service's whole catalog. OK calls
`ContentLauncher.open` with the published program; its publishing app handles playback, sign-in
and subscriptions, and a refused action shows a translated toast. Home neither parses nor starts
a program's launch intent itself. When a Watch Next program provides a positive duration, a small
accent-colored progress bar lies flush with the poster's
bottom and sides, clipped with it by the same rounded outline. Its published playback position
is clamped to that duration; unknown durations and channel cards have no bar. The overlay changes
neither the card's size nor its focus behavior.

Holding OK on a card opens `HomeActivity`'s `MenuDialog` with **Remove from list**, explicitly
noting that it only hides the item in SpotlightLuncher. `OkHold` consumes the release so it cannot
also open the program. The action saves `program.dismissal()` in `ContentPreferences.dismissedPrograms`
through `ContentSettings`, never writing to the app's provider. Its identity is the package
and provider table (Watch Next or preview), plus the public content ID or, without one, the exact
intent URI, not a provider row ID. A republished row therefore stays hidden while that identity
matches. Matching channel copies disappear together, but their Watch Next counterpart remains
separate ([domain matching rules](../../domain/README.md#published-tv-content)).

Each `ContentRowView` scrolls horizontally without wrapping at its ends. Up and Down move between
rows. A channel's first focused card shows `icon_chevron_back` at the physical screen's left edge,
independent of the strip's horizontal scroll. Left enters row reordering: `icon_trash` and
`expand_all` replace the chevron, Up/Down swap the channel with the adjacent shown channel,
Left hides it, and Right, OK or Back ends editing. The swapped rows slide to their new positions,
keeping their card views, focus and loaded artwork; another arrow continues from the positions
currently drawn. The body scrolls with the swap instead of jumping to its end. Focus navigation
uses each row's current index after a move. The first card keeps focus as its row moves;
Watch Next is never editable. `HomeContent` forwards moves to the domain's `movedChannel` and
hides through the existing individual channel choice, so settings and home share one saved
order and visibility without changing the publisher's lists. A held Left cannot hide on entry,
and the release after an exit cannot launch a card. Home, stopping, opening the app grid or
losing the edited channel ends editing. Hiding or removing the focused row selects the next row
at its index, or the preceding last row, then the departed favorite if no content remains.
The body scrolls to show the row, leaving room for the focused card's zoom and the TV's overscan
margin; row targets use the column's and row's positions
in body content coordinates, independent of how far the body has already scrolled. The top bar
never scrolls. Outside editing, a provider refresh keeps focus on the same row and program where
they remain, otherwise a nearby card or the grid. During editing, focus stays on the channel's
first card even if the publisher moves another program ahead of it.
An app-list change does not take focus away from content. Body scrolling also updates the grid's
window origin, which its Frosted tiles and tile-menu/picker placement use.

#### Artwork and privacy

Remote artwork requests disclose the device's IP address and the requested image URL to the
image host. SpotlightLuncher adds no account, analytics or tracking service. Turning off both
content features stops these requests; the app grid and picture library still work offline.
HTTPS and plain HTTP artwork are supported, including images from home media servers. HTTP is
unencrypted: others on the network may read or alter the picture and its URL, including any
access parameters the publisher puts in it. HTTPS certificate verification stays enabled, and
HTTPS-to-HTTP redirects are refused.

Artwork is requested only for cards on screen, at their displayed image dimensions, one image
per `LatestRequest` job at `JobPriority.CONTENT_ARTWORK`. A source app's own banner or icon card
shows immediately through `HomeGraph.appBanners`, the uncached app-owned images: content-sized
placeholders must never replace the grid-sized files kept by `appImages`. The visible placeholders
are shared by package and card dimensions rather than decoded per program. An
accessible `content://` or `android.resource://` thumbnail is requested before a poster, and stays
if the poster fails. Only a remote thumbnail is a fallback after the poster, never a retry of the
local thumbnail. A successful poster replaces the local image and skips any remote-thumbnail
fallback; failure keeps the last image or source placeholder. Unsupported URIs, including
`file://`, queue no artwork job. This small request plan is made with the card, not on each scroll
into view; visible cards reuse their source image and image drawable as the body scrolls. Off-screen
cards cancel their requests and release their bitmaps; home stopping does that for every card
and clears the shared placeholders. Only metadata and focus survive in the views after a return.

The shared URI artwork adapter caches Watch Next, channel and Featured images across app restarts,
sharing an image wherever the same URI is used, independently of those visible views. Cache bounds,
eviction and Android's cache cleanup are described with [the adapter](../../platform/README.md#artwork).
`HomeContent` owns cache retention for rows and Featured together: a separate `LatestRequest`
at `JobPriority.CONTENT`
calls `contentArtworkUris` and `ContentArtwork.retain` in a job. It uses the full eligible
catalog with the current filters and hidden/own package exclusions, never row/card limits,
Featured picks or visibility. Thus a shared URI survives as long as any eligible program
names it, including off-screen programs and ones outside the slideshow's selection.

A start or restart marks the kept metadata pending for retention until a fresh catalog read
is delivered; its initial empty value must not erase the adapter's persistent cache. Both
feeds disabled, or unavailable listings access, are authoritative empty states and can queue
cleanup without loading a catalog, including after a setting changed while home was stopped.
Otherwise source/type filters, channel choices, local removals and hidden publishers prune
from the current catalog immediately, ahead of the next provider read. Changed listings,
including a fresh empty result or a provider disappearance, replace that retained catalog.

Equal retention inputs do not queue another sweep; channel ordering and source labels do
not change those inputs. Scrolling, switching to the app grid, slideshow selection and
merely stopping home never prune eligible sources. A newer retention request cancels the
obsolete one, and stopping cancels pending or running cleanup without submitting an empty
set. A cancelled sweep is retried on return once a fresh catalog, or a known empty state,
is authoritative. Cache retention is cancellable best-effort work, not a transaction that
rolls back deletions already made.

#### Tests

`ContentCardViewTest` checks playback fractions, invalid times, unknown duration, flush clipped
progress, grid-sized poster proportions, inactive title ellipses, focused-only title marquees,
accessible source labels and short/held OK behavior. `OutlinedTextViewTest` compares the marquee's
fill and outline pixels with ordinary text through scrolling and repetition on API 28, 33 and 36.
`ContentRowViewTest` checks mixed-shape alignment and focus targets, the fixed description slot,
clearing it on focus loss or row replacement, focused-only accessible descriptions, and actual
edge-indicator pixels in and out of row reordering, after scrolling and in RTL.
`HomeContentTest` checks synchronous and posted initial refresh notifications, cache-port
separation, jobs, lifecycle cancellation (queued, running and
already-posted results), filters, focus handoffs and restoration, already-scrolled row coordinates,
app and channel move modes, animated swaps with unequal row heights, rapid reversals, retained
cards and artwork, safe key releases, channel hiding and loss during editing, launching,
artwork fallback and visible images reused while scrolling. `HomeContentLayoutTest`
checks the grid stays unchanged and focused cards stay visible on every supported TV and in each
language, on API 33 and 36. `ContentRowScreenshotTest` captures the first-card chevron, row
reordering controls and a later-card focus against synthetic artwork. The general home-screen
screenshots use the default, disabled opt-ins.

For real-key integration tests in `:app`, the stable IDs are `home_body`, `home_apps`,
`home_content_rows`, `home_content_heading`, `home_content_card`, `home_content_artwork`,
`home_content_progress`, `home_content_title` and `home_content_item_description`. A row's tag is
its domain ID (`watch_next` or `channel:<package>:<channel-id>`); a card's tag is
`<package>:<program-id>`. IDs within rows repeat,
so scope a card matcher to its row. Exercise grid/favorites page handoffs, Down from favorites or
the Apps entry into content, both horizontal content edges, Up back to the departed favorite or
Apps entry, OK, settings toggles while home is started, and
Home/return during a queued or running artwork load. The content menu's real-key checks cover
held OK without launching, cancelling the menu, and removals surviving provider refreshes and
leaving and returning to home. `HomeContentTest` also compares both rows' poster sizes and image
gaps with the app grid after appearance changes, and checks that long titles really move, follow
focus and stop under a card's menu. It saves focused Watch Next and channel screenshots in the
usual additional test output for inspection.

### Featured new releases

`featuredPrograms` in `:domain` combines NEW Watch Next releases with up to four eligible
entries from each enabled app channel. Each source follows its own opt-ins; channel slides do
not require Watch Next or its NEW type. Watched content and other episodes of watched shows are
excluded from channel candidates, as described in [`:domain`](../../domain/README.md#published-tv-content).
Local removals are filtered before either source's limits, so they do not consume slide slots.
Final candidates alternate between publishing apps, one item per app each round, keeping the
first-seen app order and each app's candidate order; multiple channels of an app share that turn.
Dismissed but otherwise enabled, usable Watch Next entries still block channel copies and other
episodes of their show: removing Continue must not bring the show back through Featured.
`HomeContent` passes candidates to `HomeFeatured` before its unchanged-row fast path, so a
filtered poster disappears immediately even when the ordinary rows do not change. No second
provider read or observer is needed.

The header stays above favorites on their page, follows the same source filters and hidden apps,
and never takes initial focus. Up from the first favorites line (or the Apps entry) reaches it;
Left/Right moves backward/forward with wraparound, skipping unusable artwork, and OK opens the shown program
through `ContentLauncher`. Down returns to the departed app, or a remaining tile if it was
removed; Up reaches the settings entry. A focused header keeps focus when the apps refresh;
filtering it away returns focus to the grid. While the opted-in catalog or its first slide loads,
`FeaturedContentView` stays `INVISIBLE`, reserving the same caption space as a ready slide so
neither favorites line moves when the text appears. It takes no focus and exposes no accessibility
entry until a poster and the branding attempts have completed. With both opt-ins off, no eligible
candidates or all artwork attempts failed, it stays `GONE`, reserving no space. The poster falls
back to a thumbnail, and a published logo to the source app's logo or icon through
`ContentSourceImages`; a missing logo leaves the source name. All images
load in separate `LatestRequest` jobs at `JobPriority.FEATURED_ARTWORK`, below visible cards and
startup work. Artwork requests preserve their ratio within 1280×720 and one million pixels;
source logos are bounded to 512×512. No view starts a worker or performs package lookups.

Complete poster/logo/caption slides crossfade over 600 ms, rotating every ten seconds when
more than one candidate remains usable and the slideshow isn't focused. Focus cancels pending
automatic image work and completes any fade so OK always acts on a stable selection. Manual
navigation replaces pending manual work; leaving focus starts a fresh full interval after the
selected slide is ready. Optional episode, season, release date, duration and
description come from the provider. Short headers omit secondary lines rather than clipping
text. `FeaturedContentView` owns the focus outline, fitted to the visible source logo/name and
title only; episode details and description stay outside it. Independent left and bottom alpha
masks reveal the actual wallpaper, with the bottom fully transparent before the TV's bottom
overscan margin; no solid backdrop is substituted. Drawing reuses the masks, crop and paints.
Clearing drops image references without recycling bitmaps shared with another consumer.

The caption area, loading or ready, takes at most 220 dp or 40% of the body viewport, with the grid
using the rest. Only that caption area reserves body space. `FeaturedArtworkView` is the first root sibling
in `home_activity.xml`, behind the top-bar/body column and above the wallpaper. It starts at the
screen's top, including behind the fixed clock and settings, and draws the artwork at 80% of
the screen's height, aligned to the right edge so its right side is not cropped away. It extends
behind the grid without being clipped by its scrolling. Separating the artwork changes neither caption placement nor
the grid's reserved viewport. `HomeBody` translates the root artwork by `-scrollY`, so captions
and artwork scroll away together on the way to content rows while the top bar stays fixed; those
rows still use the full body viewport. The root artwork stays `INVISIBLE` but measured before
the first slide. The header is measured against the whole body, not its previous measured height,
to size artwork requests without changing its reserved caption space. Rotation and
loads pause when the body scrolls away from the top; a ready header keeps its space meanwhile. Changes
to candidates or geometry cancel stale work, and stopping home cancels loads, posted results
and rotation and clears both halves of a fade. A fresh access-checked candidate list is needed
on return before loading can resume. Failed images are tried only once per input/size/session.

`HomeFeaturedTest` covers background jobs, fallbacks, bounded retries, rotation and cancellation,
including separate Watch Next and preview row-ID namespaces; `HomeFeaturedIntegrationTest` checks
actual activity startup with stable favorites bounds throughout catalog, poster and logo loading,
channel-only slides, watched-show updates and filter changes even with unchanged rows, lifecycle
and grid/content focus. The instrumented `HomeContentTest` checks
Left/Right handoffs and the appwise round-robin order with three synthetic publishers. `HomeFeaturedLayoutTest` checks the shared viewport and
caption bounds on every supported TV and language at API 33 and 36. `FeaturedContentViewTest`
checks root-layer feathers, caption-only focus bounds, crossfade timing and optional metadata;
its screenshots use synthetic media and a colored wallpaper to expose an opaque fade.

## A tile's menu

A long press of OK on an app's tile opens its menu (`TileMenu`), a small panel above the tile, or
below it where there's no room above, centered on it inside the TV's overscan margin and below
the top bar, so the clock, the date and the settings entry always show; where centered it would
leave that margin (a row's first or last tile), its edge lines up with the tile's edge on that
side. Where it fits neither above nor below (a longer menu, a short screen such as 720p at 320
dpi), it goes beside the tile, on the side with more room, level with it. Where it fits whole
nowhere (a middle column's tile on that screen, or more entries than the screen is tall), it
takes the most room there is beside, above or below the tile, and its entries scroll in it as the
settings panel's do (`LookAheadScrollView` in a `ScrollFrame`, [`ui/README.md`](../../ui/README.md#the-design-system)):
whole rows, a row ahead of the focus, the list sliding under a focus that stays put, fading out
where there's more. So it never covers its tile, but where not even two rows have room anywhere
(a row's middle tile in the middle of that screen): there two rows, scrolling, on the roomier
side, over the tile's edge by as little as they can. It lists
what the user can do to that app, with no title, the first entry focused; OK on one closes the menu and does it,
Back closes it. An entry the device can't do is listed all the same, dimmed as the settings'
unavailable entries are, so the menu reads the same on every TV: the focus passes it by, and OK
can't reach it. The tile stays focused and zoomed next to it, so it's clear which app it's for
without a title; the app's name is for screen readers only, the menu's pane title (from API 28
on), not the window's title, which would rename the window Android names after its activity.
Its corners are as round as the tiles' (the appearance's corner radius), so it looks of a piece
with them, up to a panel's 28 dp: a pill, or 32 dp, gets 28 dp, as rounder would make a small
menu look like a pill; its entries' corners are concentric with its own where that's round
enough, else a third of the menu's, at least 2 dp: 2 dp for tiles of 4 and 8 dp, 4 dp for 12,
concentric from 16 dp; square in a square menu (`menuCorner`, `entryCorner`). No other
panel follows the tiles.

| Entry | Does |
|---|---|
| Move | [moves the app](#moving-an-app); not offered while it's the only app shown |
| Hide | hides the app at once, first among the hidden apps; the [Hide apps](../settings/README.md#hidden-apps) list shows it again |
| Rename | asks for a name of the user's own for the app, which the home screen shows wherever it names the app ([below](#renaming-an-app)) |
| Tile banner | opens the tile banner picker ([`settings/README.md`](../settings/README.md#tile-banner)), full-screen over the home screen, where a picture of the library is chosen for the tile and framed, its preview showing the tile where it is here (`AppTilesView.placeOf`, a `TilePlace`: its place in the window, scrolled as it shows); the home screen, stopped meanwhile, shows the tile as stored once it's back ([above](#a-tiles-picture)) |
| App info | opens the app's page in the device's settings (its storage, permissions, force stop, uninstall), in a task of its own, as another app; Back returns to the home screen (with the menu still open where the page is a side panel over it, [below](#how-the-menu-comes-and-goes)), which shows what changed there (an app uninstalled or disabled) as any change of the apps. Dimmed where the device has no such page, as on the Android TV 5.1 (API 22) emulator, whose settings have only the list of all apps. A settings app gone since the menu opened gets a message instead |

| Part | Job |
|---|---|
| `AppAction`, `appActions` (`:domain`) | which actions there are, and which the menu of an app lists, in order, each with whether it can be chosen (`AppMenuEntry.available`), from facts of the device it's given |
| `appName`, `ArrangedApps.renamed` (`:domain`) | the name a renamed app keeps, or none; what to store of what the user set for the apps with it |
| `AppInfoScreen` (`:domain`), `PackageManagerAppInfoScreen` (`:platform`) | whether the device has the page App info opens, asked as each menu opens, since a settings app can be disabled meanwhile |
| `tileMenuPlacement` (`:domain`) | where the menu goes: above the tile as it's drawn (zoomed, its name below it), below where there's no room, across centered, or in line with the tile's edge where centered would leave the room; beside it, level with it, where it fits neither above nor below; `tileMenuHeight`: how tall it may be, the most room there is where it fits whole nowhere |
| `menuHold` (`:domain`) | how long OK is held before what a long press opens opens (a tile's menu here, a picture's menu in the editors): Luncher's own 350 ms, or Android's long press where the user lengthened it |
| `AppTileView` | times that hold, from OK down on the tile (`:ui`'s `OkHold`, the same hold a picture's row has), and long-clicks itself; `focusedBounds`: where the tile is drawn on the screen while it has focus, for `tileMenuPlacement`, at the focused zoom, not the dip it has while OK is held |
| `TileMenu` | the menu's window: an entry for each action with its icon and label from exhaustive `when`s over `AppAction`, dimmed and out of the focus's way where it isn't available, placed where the rule says, with the animation of the side it's on ([below](#how-the-menu-comes-and-goes)); in the theme's colors, its corners following the tiles' (`style`, `menuCorner`) |
| `HomeActivity` | opens the menu on a long press, and does what an entry says, in an exhaustive `when` too: Move starts `MoveMode`, Hide stores the arrangement with the app hidden, which shows as any change of it does, Rename asks for the name (`:ui`'s `NameDialog`) and stores it, Tile banner starts the picker for the app and the tile's place (`TileBannerActivity.intent`), App info starts the device's page for the app |

A new action is a type of `AppAction`, listed by
`appActions`, which then doesn't compile in `:feature:home` until the menu has its label and icon,
and `HomeActivity` what it does. One the device may not be able to do is listed with
`available` false rather than left out, from a fact `appActions` takes as a parameter, which
`HomeActivity` reads from a port as the menu opens (App info: `AppInfoScreen`); one that only
changes nothing in some state (Move, with one app shown) is left out.

The menu is styled like the settings ([`ui/README.md`](../../ui/README.md#the-design-system)):
its entries (`ListEntry`, rows of a list) turn inverse while focused, keeping their size as a list's rows do,
and it takes the theme's colors,
light or dark, as the settings panel does. The home screen applies the theme as it follows the
appearance (`showTheme`, only when the theme part changed): the accent on the tiles' focus frame
(`AppTilesView.accent`) and on the gear's focus disc, the colors on the menu and on the window
that says the wallpaper is being drawn or the tiles' pictures prepared (`HomeWorking.roles`). Light or dark leaves the home
screen itself dark, on its wallpaper.

The menu is a dialog, a window of its own, so Android keeps the keys and the focus in it while it
shows, and the tile under it keeps its focus. The home screen behind it isn't paused, so it still
follows the apps and their arrangement: a change of the shown apps (an app installed meanwhile)
closes the menu, whose tile may be gone. Home, and anything that stops the home screen, closes it
too.

The long press is Luncher's own, 350 ms (`menuHold`, `:domain`): sooner than Android's (500 ms, and
400 from Android 11 on), and still well over a short press of OK on a remote, which opens the app.
Where the user lengthened Android's long press in the accessibility settings, theirs is kept. The
tile times it (`AppTileView`, with `:ui`'s `OkHold`, which a picture's row in the editors uses the same
way): as OK goes down, it posts a runnable made with it; when that runs,
with OK still down, it cancels Android's own long press, still to come, which would open the menu a
second time, and long-clicks the tile. Leaving the tile, the window losing the focus or the tile's
release cancel it. The long press's release opens nothing: it mostly goes to the menu's window,
which ignores a release without its press; but from Android 12 on, until the menu is drawn and
takes the focus, the home window keeps it, and a release that soon reaches the tile, which then
only ends its press: Android's handling would click the tile, and open the app as the menu shows.

The menu is made the first time it opens, and kept for the next ones, which only add its entries
again: nothing is made before the user asks for it.

### How the menu comes and goes

The menu comes out of its tile: as it opens, it fades in while it grows from 92% of its size out
of the middle of its edge that faces the tile (its bottom edge above the tile, its left edge right
of it, also where it lines up with a row's first or last tile), in 100 ms; as it closes, it fades
out in 80 ms, which delays nothing, as an entry's action starts at once. Tile banner and App info,
which start a screen, keep it up meanwhile (`Handover.toScreen`, [`ui/`](../../ui/README.md#the-design-system)),
taking no key but Back: closed at once, it would leave the home screen bare until the screen comes,
longer for the device's settings, another app. The picker covers the home screen, and the menu
closes unseen once it has; App info is a side panel over the home screen on Android TV, so there the
menu stays under it, and is there as it was when the user comes back; where App info covers the
screen whole, the menu is gone by then. These are window
animations of its own (`anim/home_menu_enter_*`, a style for each side, `Animation.Luncher.Home.Menu.*`;
its exit is every floating panel's, `:ui`'s `anim/panel_exit`, [`ui/`](../../ui/README.md#the-design-system)),
which `TileMenu.placeAt` chooses from the side `tileMenuPlacement` gives, in an exhaustive `when`:
the theme's own would grow every menu from the same edge. They replace Android's dialog fade,
which is slower, and slides too on Android 16.

Android 5.1 and 6.0 play no app dialog's window entrance (their exit, yes), so with a window
animation alone the menu would pop in there. On those, the menu plays the same entrance in its
window (`:ui`'s `WindowEntrance`, as the dialogs do), on its decor, which draws the panel's background too, starting as it's
first drawn: on a slow TV the first frame of a process can come after the animation would have
ended. Its window keeps the exit.

Both follow Android's animation settings: the window's animations the window animation scale,
the entrance in the window the animator duration scale. With animations off, the menu shows and
goes at once.

On Android 9, a menu whose window gets a key as it's added (OK released just as it opens) can be
left without its window focus, deaf even to Back; `TileMenu.show` has `:ui`'s `WindowFocus` ask
Android for it again a moment later, as the dialogs do ([`ui/`](../../ui/README.md#the-design-system)).

### Renaming an app

Rename asks for the app's new name in a dialog in the middle of the screen, over the home screen
dimmed, as the picture library's dialogs are: `:ui`'s `NameDialog`, the same one the background
editor renames a picture with ([`settings/README.md`](../settings/README.md#background)). Its
title is "Rename app", its field holds the name the app shows now, the TV's keyboard up and the
cursor at the end; for an app the user renamed, its original name, the device's label, is below
the field ("Original name: YouTube"), so it's clear what Reset gives back. Below them, Cancel,
Reset and Rename. While the keyboard shows, the dialog is above it, and the home screen behind
stays where it is (`adjustNothing`, [Manifest](#manifest)). Rename, the keyboard's Done, or Enter,
keeps what's typed as `appName` says: no control
characters, trimmed, at most 50 UTF-16 units (`MAX_APP_NAME`: a tile shows about 20 characters,
Hide apps about 40), which is also all the field takes. An empty field, or the original name,
puts the app's own name back, and so does Reset, dimmed and passed by the focus while the app has
its own name. Nothing is refused: two apps may have one name. Cancel, or Back, changes nothing.
Like the settings' dialogs, it mirrors in a right-to-left language, while the home screen under it
doesn't.

The name is stored at once through `AppCustomizations` (`ArrangedApps.renamed`: what was set for
every app, the apps not installed now too, with this one's name; an app left with nothing set
isn't stored), which the home screen follows as any change of the names: the renamed app's tile
alone is made and drawn again, in its place by name while there's no order of the user's, the
focus on it. Like the menu, the dialog closes when the home screen stops (Home, another app, the
screen off) and when the shown apps change while it shows, as its app may be gone.

## Moving an app

Move in a tile's menu holds its app. The top bar's clock and gear give way to the title "Move app"
and a hint of what the keys do. The hidden apps don't show meanwhile, so every other tile stays where
it is.

| Key | Does |
|---|---|
| Arrows | move the held app (white frame, the focused tile's zoom) |
| OK | puts it down where it is, and ends the mode |
| Back | the same |

Left and Right move the held app one place along the order, wrapping rows; Up and Down one row, to
the place nearest across, as the [focus](#focus) goes, and back the way it came. At the edges it
stays. Home, or anything that stops the home screen (an app starting, the screen going off), puts it
down too. The new order is stored once, as the mode ends, if the app moved.

| Part | Job |
|---|---|
| `MoveSession` (`:domain`) | the held app, where each arrow takes it among the shown apps, and the apps as arranged; it keeps state, as `TileFocus` does ([`domain/README.md`](../../domain/README.md#writing-models-rules-and-ports)) |
| `TileMoves` (`:domain`), in `TileGrid` | where a moved tile goes in the grid |
| `MoveMode` | starts and ends the mode; turns keys into the session's moves and moves the tiles to match; stores the arrangement as it ends |
| `AppTilesView` | `moveTile` moves one without it losing focus |

The first move fixes the order: from then on the shown apps keep the user's order instead of the
one by name, and apps installed later come after them. Hiding an app doesn't fix it.

The mode only reacts to an OK pressed while it's on: the release of the OK that chose Move went to
the menu's window. It needs no Menu key, and the Menu key does nothing meanwhile. On Android 16
(API 36), Back reaches the app only through `OnBackInvokedCallback`, not as a key, so
`HomeActivity` passes Back to the mode from there as well as from `onBackPressed`.

To try it on an emulator, a long press of OK has to hold the key down, which `adb shell input
keyevent --longpress` doesn't before API 30 ([`EMULATORS.md`](../../docs/EMULATORS.md#keys)).

What keeps it light:

- **A move allocates nothing.** The tile is moved in place (detached and attached again, which
  keeps its focus), and the tiles are laid out again with the layout they had: `AppTilesView`
  keeps it while the width and height, the number of tiles and the `TileGeometry` stay the same,
  each compared with what the layout was made from, and a move changes none of them.
- **Nothing is read while moving.** The apps are read again when the mode ends if one changed
  meanwhile, and when the home screen comes back, not while the user's change is on screen.
