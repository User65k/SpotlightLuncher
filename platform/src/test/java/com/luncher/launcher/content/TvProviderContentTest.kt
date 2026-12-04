package com.luncher.launcher.content

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.media.tv.TvContract
import android.net.Uri
import android.os.CancellationSignal
import android.os.Looper
import com.luncher.domain.content.ContentAccess
import com.luncher.domain.content.ContentCatalog
import com.luncher.domain.content.WatchNextType
import com.luncher.launcher.outside.OutsideCalls
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
class TvProviderContentTest {

    private val context = RuntimeEnvironment.getApplication()
    private lateinit var provider: Listings
    private val calls = OutsideCalls()
    private val adapter by lazy { TvProviderContent(context, calls) }

    @Before
    fun install() {
        provider = Robolectric.setupContentProvider(Listings::class.java, AUTHORITY)
        shadowOf(context.packageManager).addOrUpdateProvider(ProviderInfo().apply {
            authority = AUTHORITY
            packageName = "com.example.listings"
            name = Listings::class.java.name
            applicationInfo = context.applicationInfo
        })
        shadowOf(context).grantPermissions(PERMISSION)
    }

    private fun program(id: Any = 1, vararg changes: Pair<String, Any?>): Map<String, Any?> = mapOf(
        "_id" to id, "package_name" to "com.movies", "title" to "Film", "intent_uri" to "movies://play/$id",
        "searchable" to 1, "browsable" to 1, "watch_next_type" to 0, "channel_id" to 10,
    ) + changes

    @Test
    fun `reads searchable preview channels but only searchable browsable programs from their publishers`() {
        provider.data["watch_next_program"] = listOf(
            program(1, "last_engagement_time_utc_millis" to 1234L, "last_playback_position_millis" to 400L, "duration_millis" to 1000L),
            program(2, "searchable" to 0), program(3, "browsable" to 0), program(4, "watch_next_type" to 99),
        )
        provider.data["channel"] = listOf(
            mapOf("_id" to 10, "package_name" to "com.movies", "type" to "TYPE_PREVIEW", "searchable" to 1, "browsable" to 1, "display_name" to "Films"),
            mapOf("_id" to 11, "package_name" to "com.movies", "type" to "TYPE_OTHER", "searchable" to 1, "browsable" to 1),
            mapOf("_id" to 12, "package_name" to "com.movies", "type" to "TYPE_PREVIEW", "searchable" to 0, "browsable" to 1),
            mapOf("_id" to 13, "package_name" to "com.movies", "type" to "TYPE_PREVIEW", "searchable" to 1, "browsable" to 0),
        )
        provider.data["preview_program"] = listOf(
            program(5, "weight" to 20), program(6, "package_name" to "com.other"), program(7, "channel_id" to 11),
            program(8, "searchable" to 0), program(9, "browsable" to 0),
        )
        val catalog = contentJob { adapter.read { false } }
        val watch = catalog.watchNext.single()
        assertEquals(1L, watch.id)
        assertEquals(WatchNextType.CONTINUE, watch.watchNextType)
        assertEquals(1234L, watch.lastEngagementTime)
        assertEquals(400L, watch.playbackPositionMillis)
        assertEquals(1000L, watch.durationMillis)
        assertEquals(listOf(10L, 13L), catalog.channels.map { it.id })
        val channel = catalog.channels.first()
        assertTrue(catalog.channels.last().programs.isEmpty())
        assertEquals("Films", channel.title)
        assertEquals(listOf(5L), channel.programs.map { it.id })
        assertEquals(20, channel.programs.single().weight)
        assertEquals(listOf("watch_next_program", "channel", "preview_program"), provider.queries.toList())
        assertTrue(provider.onlyOutsideThreads)
        assertEquals(ContentAccess.AVAILABLE, adapter.access())
    }

    @Test
    fun `channels disabled in the stock launcher remain discoverable with their eligible programs`() {
        provider.data["channel"] = listOf(
            mapOf("_id" to 10, "package_name" to "com.movies", "type" to "TYPE_PREVIEW", "searchable" to 1, "browsable" to 0, "display_name" to "Picks"),
            mapOf("_id" to 20, "package_name" to "com.other", "type" to "TYPE_PREVIEW", "searchable" to 1, "browsable" to 0, "display_name" to "Empty"),
            mapOf("_id" to 30, "package_name" to "com.movies", "type" to "TYPE_PREVIEW", "searchable" to 0, "browsable" to 0),
        )
        provider.data["preview_program"] = listOf(
            program(1), program(2, "browsable" to 0), program(3, "searchable" to 0),
            program(4, "package_name" to "com.other"), program(5, "channel_id" to 30),
        )
        val catalog = contentJob { adapter.read { false } }
        assertEquals(listOf(10L, 20L), catalog.channels.map { it.id })
        assertEquals(listOf("Picks", "Empty"), catalog.channels.map { it.title })
        assertEquals(listOf(1L), catalog.channels.first().programs.map { it.id })
        assertTrue(catalog.channels.last().programs.isEmpty())
    }

    @Test
    fun `channel discovery does not require the system launcher visibility column`() {
        provider.columns = arrayOf("_id", "package_name", "display_name", "type", "searchable")
        provider.data["channel"] = listOf(
            mapOf("_id" to 10, "package_name" to "com.movies", "type" to "TYPE_PREVIEW", "searchable" to 1),
            mapOf("_id" to 20, "package_name" to "com.movies", "type" to "TYPE_PREVIEW", "searchable" to null),
            mapOf("_id" to 30, "package_name" to "com.movies", "type" to "TYPE_PREVIEW", "searchable" to "bad"),
            mapOf("_id" to "bad", "package_name" to "com.movies", "type" to "TYPE_PREVIEW", "searchable" to 1),
            mapOf("_id" to 40, "package_name" to "bad/package", "type" to "TYPE_PREVIEW", "searchable" to 1),
        )
        assertEquals(listOf(10L), contentJob { adapter.read { false } }.channels.map { it.id })
    }

    @Test
    fun `reads standard optional metadata for watch next and preview programs preferring the short description`() {
        val metadata = arrayOf<Pair<String, Any?>>(
            "logo_uri" to "content://logos/movies", "short_description" to "A new adventure",
            "long_description" to "The longer description", "episode_title" to "The beginning",
            "season_display_number" to "Specials", "episode_display_number" to "Pilot",
            "release_date" to "2026-11-18", "duration_millis" to 90_000L,
            "content_id" to " Movie:ABC/001 ",
        )
        provider.data["watch_next_program"] = listOf(program(1, *metadata))
        provider.data["channel"] = listOf(mapOf(
            "_id" to 10, "package_name" to "com.movies", "type" to "TYPE_PREVIEW", "searchable" to 1, "browsable" to 1,
        ))
        provider.data["preview_program"] = listOf(program(2, *metadata))
        val catalog = contentJob { adapter.read { false } }
        val programs = catalog.watchNext + catalog.channels.single().programs
        assertEquals(listOf(1L, 2L), programs.map { it.id })
        assertEquals(listOf("movies://play/1", "movies://play/2"), programs.map { it.intentUri })
        for (program in programs) {
            assertEquals(" Movie:ABC/001 ", program.contentId)
            assertEquals("content://logos/movies", program.logoUri)
            assertEquals("A new adventure", program.description)
            assertEquals("The beginning", program.episodeTitle)
            assertEquals("Specials", program.seasonNumber)
            assertEquals("Pilot", program.episodeNumber)
            assertEquals("2026-11-18", program.releaseDate)
            assertEquals(90_000L, program.durationMillis)
        }
        assertEquals(ContentAccess.AVAILABLE, adapter.access())
    }

    @Test
    fun `content ids are optional bounded opaque strings in both program tables`() {
        val programs = listOf(
            program(1), program(2, "content_id" to null), program(3, "content_id" to ""),
            program(4, "content_id" to " \n\t"), program(5, "content_id" to "c".repeat(8_193)),
            program(6, "content_id" to "c".repeat(8_192)), program(7, "content_id" to "000123"),
        )
        provider.data["watch_next_program"] = programs
        provider.data["channel"] = listOf(mapOf(
            "_id" to 10, "package_name" to "com.movies", "type" to "TYPE_PREVIEW", "searchable" to 1, "browsable" to 1,
        ))
        provider.data["preview_program"] = programs
        val catalog = contentJob { adapter.read { false } }
        for (entries in listOf(catalog.watchNext, catalog.channels.single().programs)) {
            assertEquals((1L..7L).toList(), entries.map { it.id })
            assertEquals(listOf(null, null, null, null, null, "c".repeat(8_192), "000123"), entries.map { it.contentId })
        }
        assertEquals(ContentAccess.AVAILABLE, adapter.access())
    }

    @Test
    fun `only the standard published episode type marks programs as episodes in both tables`() {
        val programs = listOf(
            program(1, "type" to TvContract.PreviewPrograms.TYPE_TV_EPISODE),
            program(2, "type" to TvContract.PreviewPrograms.TYPE_MOVIE),
            program(3, "type" to TvContract.PreviewPrograms.TYPE_TV_SERIES),
            program(4), program(5, "type" to null), program(6, "type" to "oops"),
            program(7, "type" to "3.0"), program(8, "type" to 4_294_967_299L),
            program(9, "type" to -1), program(10, "type" to 99),
        )
        provider.data["watch_next_program"] = programs
        provider.data["channel"] = listOf(mapOf(
            "_id" to 10, "package_name" to "com.movies", "type" to "TYPE_PREVIEW", "searchable" to 1, "browsable" to 1,
        ))
        provider.data["preview_program"] = programs
        val catalog = contentJob { adapter.read { false } }
        for (entries in listOf(catalog.watchNext, catalog.channels.single().programs)) {
            assertEquals((1L..10L).toList(), entries.map { it.id })
            assertEquals(listOf(true) + List(9) { false }, entries.map { it.isEpisode })
            for (entry in entries) {
                assertNull(entry.episodeTitle)
                assertNull(entry.seasonNumber)
                assertNull(entry.episodeNumber)
            }
        }
        assertEquals(ContentAccess.AVAILABLE, adapter.access())
    }

    @Test
    fun `published episode type does not bypass required fields in either table`() {
        val episode = "type" to TvContract.PreviewPrograms.TYPE_TV_EPISODE
        val programs = listOf(
            program(1, episode), program("bad", episode), program(2, episode, "title" to null),
            program(3, episode, "intent_uri" to ""), program(4, episode, "package_name" to "bad/package"),
            program(5, episode, "searchable" to null), program(6, episode, "browsable" to "bad"),
        )
        provider.data["watch_next_program"] = programs
        provider.data["channel"] = listOf(mapOf(
            "_id" to 10, "package_name" to "com.movies", "type" to "TYPE_PREVIEW", "searchable" to 1, "browsable" to 1,
        ))
        provider.data["preview_program"] = programs
        val catalog = contentJob { adapter.read { false } }
        for (entries in listOf(catalog.watchNext, catalog.channels.single().programs)) {
            val entry = entries.single()
            assertEquals(1L, entry.id)
            assertTrue(entry.isEpisode)
        }
        assertEquals(ContentAccess.AVAILABLE, adapter.access())
    }

    @Test
    fun `standard poster aspect ratios are read independently of program type in both tables`() {
        val ratios = listOf(
            TvContract.PreviewPrograms.ASPECT_RATIO_16_9 to 16f / 9f,
            TvContract.PreviewPrograms.ASPECT_RATIO_3_2 to 3f / 2f,
            TvContract.PreviewPrograms.ASPECT_RATIO_4_3 to 4f / 3f,
            TvContract.PreviewPrograms.ASPECT_RATIO_1_1 to 1f,
            TvContract.PreviewPrograms.ASPECT_RATIO_2_3 to 2f / 3f,
        )
        val programs = ratios.mapIndexed { index, (value, _) -> program(index + 1,
            "poster_art_aspect_ratio" to value, "type" to TvContract.PreviewPrograms.TYPE_MOVIE,
        ) } + program(6, "poster_art_aspect_ratio" to "4", "type" to TvContract.PreviewPrograms.TYPE_TV_EPISODE)
        provider.data["watch_next_program"] = programs
        provider.data["channel"] = listOf(mapOf(
            "_id" to 10, "package_name" to "com.movies", "type" to "TYPE_PREVIEW", "searchable" to 1, "browsable" to 1,
        ))
        provider.data["preview_program"] = programs
        val catalog = contentJob { adapter.read { false } }
        for (entries in listOf(catalog.watchNext, catalog.channels.single().programs)) {
            assertEquals((1L..6L).toList(), entries.map { it.id })
            assertEquals(ratios.map { it.second } + 2f / 3f, entries.map { it.posterAspectRatio })
            assertTrue(entries.all { it.posterAspectRatio!! > 0f })
            assertEquals(listOf(false, false, false, false, false, true), entries.map { it.isEpisode })
        }
        assertEquals(ContentAccess.AVAILABLE, adapter.access())
    }

    @Test
    fun `unknown missing null and malformed poster ratios stay absent without inferring from type in both tables`() {
        val invalid = listOf<Any?>(null, "", "bad", "4.0", "2:3", "NaN", "Infinity", -1, 5, 99, 4_294_967_300L)
        val programs = listOf(program(1, "type" to TvContract.PreviewPrograms.ASPECT_RATIO_2_3)) +
            invalid.mapIndexed { index, value -> program(index + 2, "poster_art_aspect_ratio" to value,
                "type" to TvContract.PreviewPrograms.ASPECT_RATIO_2_3) }
        provider.data["watch_next_program"] = programs
        provider.data["channel"] = listOf(mapOf(
            "_id" to 10, "package_name" to "com.movies", "type" to "TYPE_PREVIEW", "searchable" to 1, "browsable" to 1,
        ))
        provider.data["preview_program"] = programs
        val catalog = contentJob { adapter.read { false } }
        for (entries in listOf(catalog.watchNext, catalog.channels.single().programs)) {
            assertEquals((1L..programs.size.toLong()).toList(), entries.map { it.id })
            assertTrue(entries.all { it.posterAspectRatio == null })
        }
        provider.columns = arrayOf("_id", "package_name", "title", "intent_uri", "searchable", "browsable",
            "watch_next_type", "channel_id", "type")
        val withoutColumn = contentJob { adapter.read { false } }
        assertEquals(programs.size, withoutColumn.watchNext.size)
        assertEquals(programs.size, withoutColumn.channels.single().programs.size)
        assertTrue((withoutColumn.watchNext + withoutColumn.channels.single().programs).all { it.posterAspectRatio == null })
        assertEquals(ContentAccess.AVAILABLE, adapter.access())
    }

    @Test
    fun `description falls back to long when short is missing null blank or too long`() {
        provider.data["watch_next_program"] = listOf(
            program(1, "long_description" to "First"),
            program(2, "short_description" to null, "long_description" to "Second"),
            program(3, "short_description" to " \n", "long_description" to "Third"),
            program(4, "short_description" to "s".repeat(8_193), "long_description" to "Fourth"),
            program(5, "short_description" to "s".repeat(8_192), "long_description" to "Unused"),
        )
        assertEquals(listOf("First", "Second", "Third", "Fourth", "s".repeat(8_192)),
            contentJob { adapter.read { false } }.watchNext.map { it.description })
    }

    @Test
    fun `blank or oversized optional metadata is absent without discarding its program`() {
        provider.data["watch_next_program"] = listOf(program(1,
            "logo_uri" to "u".repeat(8_193), "short_description" to " ", "long_description" to "d".repeat(8_193),
            "episode_title" to "\t", "season_display_number" to "s".repeat(8_193),
            "episode_display_number" to "", "release_date" to "r".repeat(8_193),
        ))
        val program = contentJob { adapter.read { false } }.watchNext.single()
        assertNull(program.logoUri)
        assertNull(program.description)
        assertNull(program.episodeTitle)
        assertNull(program.seasonNumber)
        assertNull(program.episodeNumber)
        assertNull(program.releaseDate)
        assertEquals(ContentAccess.AVAILABLE, adapter.access())
    }

    @Test
    fun `missing optional metadata columns keep programs readable with null metadata`() {
        provider.columns = arrayOf("_id", "package_name", "title", "intent_uri", "searchable", "browsable", "watch_next_type")
        provider.data["watch_next_program"] = listOf(program())
        val program = contentJob { adapter.read { false } }.watchNext.single()
        assertNull(program.logoUri)
        assertNull(program.description)
        assertNull(program.episodeTitle)
        assertNull(program.seasonNumber)
        assertNull(program.episodeNumber)
        assertNull(program.releaseDate)
        assertNull(program.contentId)
        assertFalse(program.isEpisode)
        assertNull(program.posterAspectRatio)
        assertEquals(ContentAccess.AVAILABLE, adapter.access())
    }

    @Test
    fun `missing null and malformed columns never turn into valid ids or visibility`() {
        provider.data["watch_next_program"] = listOf(
            program("bad"), program(2, "title" to null), program(3, "intent_uri" to ""),
            program(4, "searchable" to "bad"), program(5, "browsable" to null), program(6, "package_name" to "bad/package"),
            program(7, "last_engagement_time_utc_millis" to "oops", "last_playback_position_millis" to -1, "duration_millis" to "oops"),
        )
        val watch = contentJob { adapter.read { false } }.watchNext.single()
        assertEquals(7L, watch.id)
        assertEquals(0L, watch.lastEngagementTime)
        assertEquals(0L, watch.playbackPositionMillis)
        assertEquals(0L, watch.durationMillis)
        provider.columns = arrayOf("_id", "title")
        assertEquals(ContentCatalog(), contentJob { adapter.read { false } })
    }

    @Test
    fun `bounds traversed rows and returned cards even when provider ignores limits`() {
        provider.data["watch_next_program"] = List(3_000) { program(it) }
        assertEquals(200, contentJob { adapter.read { false } }.watchNext.size)
        assertEquals(2_000, provider.watchMoves)
    }

    @Test
    fun `bounds channels programs per channel and total preview cards`() {
        provider.data["channel"] = List(80) { id ->
            mapOf("_id" to id, "package_name" to "com.movies", "type" to "TYPE_PREVIEW", "searchable" to 1, "browsable" to 1)
        }
        provider.data["preview_program"] = List(80 * 50) { id -> program(id, "channel_id" to id / 50) }
        val catalog = contentJob { adapter.read { false } }
        assertEquals(60, catalog.channels.size)
        assertEquals(600, catalog.channels.sumOf { it.programs.size })
        assertTrue(catalog.channels.all { it.programs.size <= 40 })
    }

    @Test
    fun `no main thread query and no query when cancelled or permission denied`() {
        assertEquals(ContentCatalog(), adapter.read { false })
        assertEquals(ContentCatalog(), contentJob { adapter.read { true } })
        shadowOf(context).denyPermissions(PERMISSION)
        assertEquals(ContentAccess.PERMISSION_REQUIRED, adapter.access())
        assertEquals(ContentCatalog(), contentJob { adapter.read { false } })
        assertTrue(provider.queries.isEmpty())
    }

    @Test
    @Config(sdk = [25])
    fun `below Android Oreo there are no provider queries or observers`() {
        assertEquals(ContentAccess.UNSUPPORTED, adapter.access())
        assertEquals(ContentCatalog(), contentJob { adapter.read { false } })
        adapter.addListener {}
        adapter.refresh()
        assertTrue(provider.queries.isEmpty())
        assertTrue(shadowOf(context.contentResolver).getContentObservers(WATCH_URI).isEmpty())
    }

    @Test
    fun `null cursors and provider failures are unavailable but a later read can recover`() {
        provider.refuse = true
        assertEquals(ContentCatalog(), contentJob { adapter.read { false } })
        assertEquals(ContentAccess.UNAVAILABLE, adapter.access())
        provider.refuse = false
        provider.nullCursor = true
        assertEquals(ContentCatalog(), contentJob { adapter.read { false } })
        assertEquals(ContentAccess.UNAVAILABLE, adapter.access())
        provider.nullCursor = false
        contentJob { adapter.read { false } }
        assertEquals(ContentAccess.AVAILABLE, adapter.access())
    }

    @Test
    fun `provider exceptions notify existing listeners of unavailable access on main`() {
        provider.refuse = true
        assertFailureNotifiesOnce(adapter)
    }

    @Test
    fun `null cursor failures notify existing listeners of unavailable access on main`() {
        provider.nullCursor = true
        assertFailureNotifiesOnce(adapter)
    }

    @Test
    fun `outside call exhaustion notifies existing listeners without querying the provider`() {
        assertFailureNotifiesOnce(TvProviderContent(context, OutsideCalls(most = 0)))
        assertTrue(provider.queries.isEmpty())
    }

    @Test
    fun `a successful retry notifies recovery but unchanged successful reads do not notify`() {
        val observed = mutableListOf<ContentAccess>()
        adapter.addListener {
            assertEquals(Looper.getMainLooper(), Looper.myLooper())
            observed += adapter.access()
        }
        provider.refuse = true
        contentJob { adapter.read { false } }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(ContentAccess.UNAVAILABLE), observed)
        provider.refuse = false
        contentJob { adapter.read { false } }
        assertEquals(ContentAccess.AVAILABLE, adapter.access())
        assertEquals(listOf(ContentAccess.UNAVAILABLE), observed)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(ContentAccess.UNAVAILABLE, ContentAccess.AVAILABLE), observed)
        contentJob { adapter.read { false } }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(ContentAccess.UNAVAILABLE, ContentAccess.AVAILABLE), observed)
    }

    @Test
    fun `refresh supersedes a queued failure notification and tells listeners only once`() {
        val observed = mutableListOf<ContentAccess>()
        adapter.addListener { observed += adapter.access() }
        provider.refuse = true
        contentJob { adapter.read { false } }
        assertEquals(ContentAccess.UNAVAILABLE, adapter.access())
        assertTrue(observed.isEmpty())
        adapter.refresh()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(ContentAccess.AVAILABLE), observed)
    }

    @Test
    fun `removing the last listener before failure delivery prevents its callback`() {
        var told = 0
        val listener = { told++; Unit }
        adapter.addListener(listener)
        provider.refuse = true
        contentJob { adapter.read { false } }
        adapter.removeListener(listener)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(0, told)
        assertObserverCount(0)
    }

    @Test
    fun `explicit refresh clears a transient failure before retry UI checks access without querying main`() {
        provider.refuse = true
        contentJob { adapter.read { false } }
        assertEquals(ContentAccess.UNAVAILABLE, adapter.access())
        var told = 0
        adapter.addListener { told++; assertEquals(ContentAccess.AVAILABLE, adapter.access()) }
        provider.refuse = false
        provider.data["watch_next_program"] = listOf(program())
        val queriesBefore = provider.queries.size
        adapter.refresh()
        adapter.refresh()
        assertEquals(ContentAccess.AVAILABLE, adapter.access())
        assertEquals(queriesBefore, provider.queries.size)
        assertEquals(0, told)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, told)
        assertEquals(1L, contentJob { adapter.read { false } }.watchNext.single().id)
    }

    @Test
    fun `refresh attaches existing listeners after permission grant without restarting the screens`() {
        shadowOf(context).denyPermissions(PERMISSION)
        var firstCalls = 0
        var secondCalls = 0
        val first = { firstCalls++; assertEquals(Looper.getMainLooper(), Looper.myLooper()) }
        val second = { secondCalls++; Unit }
        adapter.addListener(first)
        adapter.addListener(second)
        assertObserverCount(0)
        shadowOf(context).grantPermissions(PERMISSION)
        adapter.refresh()
        adapter.refresh()
        adapter.refresh()
        assertEquals(ContentAccess.AVAILABLE, adapter.access())
        assertObserverCount(1)
        assertTrue(provider.queries.isEmpty())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, firstCalls)
        assertEquals(1, secondCalls)
        context.contentResolver.notifyChange(WATCH_URI, null)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(2, firstCalls)
        assertEquals(2, secondCalls)
        shadowOf(context).denyPermissions(PERMISSION)
        adapter.refresh()
        assertEquals(ContentAccess.PERMISSION_REQUIRED, adapter.access())
        assertObserverCount(0)
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(context).grantPermissions(PERMISSION)
        adapter.refresh()
        assertObserverCount(1)
        adapter.removeListener(first)
        assertObserverCount(1)
        adapter.removeListener(second)
        assertObserverCount(0)
        shadowOf(Looper.getMainLooper()).idle()
        // The last refresh's queued notification was removed with the last listener.
        assertEquals(3, firstCalls)
        assertEquals(3, secondCalls)
    }

    @Test
    fun `refresh and provider notifications are coalesced and no refresh query runs on main`() {
        var told = 0
        adapter.addListener { told++ }
        context.contentResolver.notifyChange(WATCH_URI, null)
        context.contentResolver.notifyChange(Uri.parse("content://$AUTHORITY/preview_program"), null)
        adapter.refresh()
        adapter.refresh()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, told)
        assertTrue(provider.queries.isEmpty())
    }

    @Test
    fun `a read started before refresh cannot restore its stale failure`() {
        val observed = mutableListOf<ContentAccess>()
        adapter.addListener { observed += adapter.access() }
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        provider.querying = {
            entered.countDown()
            check(release.await(2, TimeUnit.SECONDS))
            throw SecurityException("Transient failure from the old read")
        }
        val executor = Executors.newSingleThreadExecutor()
        try {
            val read = executor.submit<ContentCatalog> { adapter.read { false } }
            assertTrue(entered.await(2, TimeUnit.SECONDS))
            adapter.refresh()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(listOf(ContentAccess.AVAILABLE), observed)
            release.countDown()
            assertEquals(ContentCatalog(), read.get(2, TimeUnit.SECONDS))
            assertEquals(ContentAccess.AVAILABLE, adapter.access())
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(listOf(ContentAccess.AVAILABLE), observed)
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun `refresh requires the main thread`() {
        assertTrue(contentJob { runCatching { adapter.refresh() }.exceptionOrNull() } is IllegalStateException)
        assertTrue(provider.queries.isEmpty())
    }

    private fun assertFailureNotifiesOnce(subject: TvProviderContent) {
        val observed = mutableListOf<ContentAccess>()
        val listener: () -> Unit = {
            assertEquals(Looper.getMainLooper(), Looper.myLooper())
            observed += subject.access()
        }
        assertEquals(ContentAccess.AVAILABLE, subject.access())
        subject.addListener(listener)
        try {
            repeat(2) {
                assertEquals(ContentCatalog(), contentJob { subject.read { false } })
                assertEquals(ContentAccess.UNAVAILABLE, subject.access())
                assertTrue(observed.isEmpty())
            }
            // A second identical failure must not invalidate the first one's queued delivery.
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(listOf(ContentAccess.UNAVAILABLE), observed)
            contentJob { subject.read { false } }
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(listOf(ContentAccess.UNAVAILABLE), observed)
        } finally {
            subject.removeListener(listener)
        }
    }

    private fun assertObserverCount(count: Int) {
        for (path in listOf("watch_next_program", "channel", "preview_program")) {
            assertEquals(path, count, shadowOf(context.contentResolver).getContentObservers(Uri.parse("content://$AUTHORITY/$path")).size)
        }
    }

    @Test
    fun `cancellation while moving a remote cursor frees the job and closes its late cursor`() {
        val stopped = AtomicBoolean()
        val release = CountDownLatch(1)
        val closed = CountDownLatch(1)
        provider.data["watch_next_program"] = listOf(program())
        provider.moving = { stopped.set(true); release.await(2, TimeUnit.SECONDS) }
        provider.closed = { closed.countDown() }
        try {
            assertEquals(ContentCatalog(), contentJob { adapter.read(stopped::get) })
            assertTrue(provider.signal!!.isCanceled)
        } finally {
            release.countDown()
        }
        assertTrue(closed.await(2, TimeUnit.SECONDS))
    }

    @Test
    fun `timeout includes cursor movement not only the initial query`() {
        val release = CountDownLatch(1)
        val closed = CountDownLatch(1)
        provider.data["watch_next_program"] = listOf(program())
        provider.moving = { release.await(2, TimeUnit.SECONDS) }
        provider.closed = { closed.countDown() }
        try {
            val limited = TvProviderContent(context, calls, 100)
            assertEquals(ContentCatalog(), contentJob { limited.read { false } })
            assertEquals(ContentAccess.UNAVAILABLE, limited.access())
            assertTrue(provider.signal!!.isCanceled)
        } finally {
            release.countDown()
        }
        assertTrue(closed.await(2, TimeUnit.SECONDS))
    }

    @Test
    fun `observes on main only between first and last listener`() {
        val resolver = context.contentResolver
        var firstCalls = 0
        var secondCalls = 0
        val first = { firstCalls++; assertEquals(Looper.getMainLooper(), Looper.myLooper()) }
        val second = { secondCalls++; Unit }
        adapter.addListener(first)
        adapter.addListener(first)
        adapter.addListener(second)
        for (path in listOf("watch_next_program", "channel", "preview_program")) {
            assertEquals(1, shadowOf(resolver).getContentObservers(Uri.parse("content://$AUTHORITY/$path")).size)
        }
        resolver.notifyChange(WATCH_URI, null)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, firstCalls)
        assertEquals(1, secondCalls)
        adapter.removeListener(first)
        assertFalse(shadowOf(resolver).getContentObservers(WATCH_URI).isEmpty())
        adapter.removeListener(second)
        assertTrue(shadowOf(resolver).getContentObservers(WATCH_URI).isEmpty())
    }

    class Listings : ContentProvider() {
        val data = mutableMapOf<String, List<Map<String, Any?>>>()
        val queries = CopyOnWriteArrayList<String>()
        var columns: Array<String>? = null
        var refuse = false
        var nullCursor = false
        var moving: (() -> Unit)? = null
        var querying: (() -> Unit)? = null
        var closed: (() -> Unit)? = null
        @Volatile var signal: CancellationSignal? = null
        @Volatile var onlyOutsideThreads = true
        @Volatile var watchMoves = 0

        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? =
            query(uri, projection, selection, selectionArgs, sortOrder, null)

        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?, cancellationSignal: CancellationSignal?): Cursor? {
            check(selection == null && selectionArgs == null && sortOrder == null) { "AOSP rejects selection for this reader" }
            check(uri.query == null)
            onlyOutsideThreads = onlyOutsideThreads && Thread.currentThread().name.startsWith("luncher-outside-")
            signal = cancellationSignal
            val path = uri.lastPathSegment!!
            queries += path
            val supported = when (path) {
                "channel" -> CHANNEL_COLUMNS
                "watch_next_program" -> BASE_COLUMNS + setOf(TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE, TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS)
                "preview_program" -> BASE_COLUMNS + setOf(TvContract.PreviewPrograms.COLUMN_CHANNEL_ID, TvContract.PreviewPrograms.COLUMN_WEIGHT)
                else -> error("Not a public content table")
            }
            check(projection != null && projection.all { it in supported }) { "Unsupported provider column" }
            querying?.invoke()
            if (refuse) throw SecurityException("Provider unavailable")
            if (nullCursor) return null
            val names = columns ?: projection.map { it }.toTypedArray()
            return object : MatrixCursor(names) {
                override fun onMove(oldPosition: Int, newPosition: Int): Boolean {
                    if (path == "watch_next_program") { watchMoves++; moving?.invoke() }
                    return true
                }
                override fun close() { super.close(); closed?.invoke() }
            }.apply {
                for (row in data[path].orEmpty()) addRow(names.map { row[it] }.toTypedArray())
            }
        }
        override fun getType(uri: Uri) = "vnd.android.cursor.dir/test"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = error("read-only")
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = error("read-only")
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = error("read-only")
    }

    private companion object {
        const val AUTHORITY = "android.media.tv"
        const val PERMISSION = "android.permission.READ_TV_LISTINGS"
        val WATCH_URI: Uri = Uri.parse("content://$AUTHORITY/watch_next_program")
        val BASE_COLUMNS = setOf(
            TvContract.PreviewPrograms._ID, TvContract.PreviewPrograms.COLUMN_PACKAGE_NAME,
            TvContract.PreviewPrograms.COLUMN_TITLE, TvContract.PreviewPrograms.COLUMN_INTENT_URI,
            TvContract.PreviewPrograms.COLUMN_POSTER_ART_URI, TvContract.PreviewPrograms.COLUMN_THUMBNAIL_URI,
            TvContract.PreviewPrograms.COLUMN_SEARCHABLE, TvContract.PreviewPrograms.COLUMN_BROWSABLE,
            TvContract.PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, TvContract.PreviewPrograms.COLUMN_DURATION_MILLIS,
            TvContract.PreviewPrograms.COLUMN_LOGO_URI, TvContract.PreviewPrograms.COLUMN_SHORT_DESCRIPTION,
            TvContract.PreviewPrograms.COLUMN_LONG_DESCRIPTION, TvContract.PreviewPrograms.COLUMN_EPISODE_TITLE,
            TvContract.PreviewPrograms.COLUMN_SEASON_DISPLAY_NUMBER, TvContract.PreviewPrograms.COLUMN_EPISODE_DISPLAY_NUMBER,
            TvContract.PreviewPrograms.COLUMN_RELEASE_DATE, TvContract.PreviewPrograms.COLUMN_CONTENT_ID,
            TvContract.PreviewPrograms.COLUMN_TYPE, TvContract.PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO,
        )
        val CHANNEL_COLUMNS = setOf(
            TvContract.Channels._ID, TvContract.Channels.COLUMN_PACKAGE_NAME, TvContract.Channels.COLUMN_DISPLAY_NAME,
            TvContract.Channels.COLUMN_TYPE, TvContract.Channels.COLUMN_SEARCHABLE, TvContract.Channels.COLUMN_BROWSABLE,
        )
    }
}
