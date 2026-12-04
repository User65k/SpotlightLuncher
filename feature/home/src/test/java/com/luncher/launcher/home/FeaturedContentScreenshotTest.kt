package com.luncher.launcher.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import android.os.Looper
import com.luncher.domain.apps.AppArrangement
import com.luncher.domain.apps.FakeAppArrangements
import com.luncher.domain.apps.FakeInstalledApps
import com.luncher.domain.apps.FakeInstalledApps.Companion.app
import com.luncher.domain.content.ContentCatalog
import com.luncher.domain.content.ContentPreferences
import com.luncher.domain.content.FakeContentArtwork
import com.luncher.domain.content.FakeContentSettings
import com.luncher.domain.content.FakeContentSourceImages
import com.luncher.domain.content.FakeTvContent
import com.luncher.launcher.testing.captureFocused
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import com.github.takahirom.roborazzi.captureRoboImage
import com.luncher.domain.content.ContentProgram
import com.luncher.domain.content.WatchNextType
import com.luncher.launcher.testing.TV_1080P
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Synthetic media only: the isolated feather and its ready placement in the real home screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-$TV_1080P")
class FeaturedContentScreenshotTest {
    @Test
    fun homeScreenWithFeaturedNewRelease() = homeScreen(featuredFocused = false)

    @Test
    fun homeScreenWithFeaturedFocused() = homeScreen(featuredFocused = true)

    private fun homeScreen(featuredFocused: Boolean) {
        val application = RuntimeEnvironment.getApplication() as HomeTestApplication
        val poster = FeaturedSamples.poster()
        val logo = FeaturedSamples.logo()
        val program = FeaturedSamples.program.copy(posterUri = "content://sample/poster")
        val graph = object : TestHomeGraph(application) {
            override val installedApps = FakeInstalledApps(listOf("games", "movies", "music", "news", "photos", "radio").map(::app))
            override val appArrangements = FakeAppArrangements(AppArrangement(
                order = null, hidden = emptyList(),
                favorites = listOf("games", "movies", "music").map { app(it).launchable },
                secondFavorites = listOf("news", "photos", "radio").map { app(it).launchable },
            ))
            override val contentSettings = FakeContentSettings(ContentPreferences(watchNextEnabled = true))
            override val tvContent = FakeTvContent(ContentCatalog(watchNext = listOf(program)))
            override val contentArtwork = FakeContentArtwork(mutableMapOf(checkNotNull(program.posterUri) to poster))
            override val contentSourceImages = FakeContentSourceImages(mutableMapOf(program.packageName to logo))
        }
        application.graph = graph
        val controller = Robolectric.buildActivity(HomeActivity::class.java).setup()
        try {
            repeat(5) {
                graph.jobs.runAll()
                shadowOf(Looper.getMainLooper()).idle()
            }
            val home = controller.get()
            val artwork = home.findViewById<FeaturedArtworkView>(R.id.home_featured_artwork)
            val body = home.findViewById<HomeBody>(R.id.home_body)
            check(artwork.top == 0 && artwork.height == body.top + body.height)
            check(artwork.visibility == View.VISIBLE)
            if (featuredFocused) {
                val tile = home.findViewById<AppTilesView>(R.id.home_favorites).getChildAt(0)
                tile.requestFocusFromTouch()
                checkNotNull(tile.focusSearch(View.FOCUS_UP)).requestFocus()
            }
            val file = if (featuredFocused) "home_screen_featured_focused.png" else "home_screen_featured.png"
            home.window.decorView.captureFocused("src/test/screenshots/home/$file")
        } finally {
            controller.pause().stop().destroy()
            poster.recycle()
            logo.recycle()
        }
    }

    @Test
    fun featuredPosterWithSourceAndMetadata() {
        val view = FeaturedContentView(RuntimeEnvironment.getApplication())
        val poster = FeaturedSamples.poster()
        val logo = FeaturedSamples.logo()
        try {
            view.show(FeaturedSamples.program, "Orbit TV", poster, logo)
            FeaturedSamples.layout(view)
            val screen = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(screen)
                // The colored wallpaper must still show through the feather, not turn black.
                canvas.drawPaint(Paint().apply {
                    shader = LinearGradient(0f, 0f, screen.width.toFloat(), screen.height.toFloat(),
                        0xFF202C46.toInt(), 0xFF465361.toInt(), Shader.TileMode.CLAMP)
                })
                view.draw(canvas)
                screen.captureRoboImage("src/test/screenshots/home/home_featured_content.png")
            } finally {
                screen.recycle()
            }
        } finally {
            view.clear()
            poster.recycle()
            logo.recycle()
        }
    }
}

/** Synthetic published media shared by this view's rendering and screenshot tests only. */
internal object FeaturedSamples {
    val program = ContentProgram(4, "tv.orbit", "Beyond the Blue", "orbit://play/4",
        watchNextType = WatchNextType.NEW, durationMillis = 2_700_000,
        description = "Follow an extraordinary journey across distant worlds, where every discovery brings a new beginning.",
        episodeTitle = "A new horizon", seasonNumber = "2", episodeNumber = "3", releaseDate = "2026")

    fun layout(view: FeaturedContentView, width: Int = 1920, viewport: Int = 1080) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(viewport, View.MeasureSpec.AT_MOST))
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
    }

    fun poster(): Bitmap = Bitmap.createBitmap(1008, 432, Bitmap.Config.ARGB_8888).also { bitmap ->
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 1008f, 432f,
                intArrayOf(0xFF163655.toInt(), 0xFF477E9B.toInt(), 0xFFE6A56F.toInt()),
                null, Shader.TileMode.CLAMP)
        }
        canvas.drawPaint(paint)
        paint.shader = null
        paint.color = 0xFFFFD8A0.toInt()
        canvas.drawCircle(760f, 130f, 70f, paint)
        paint.color = 0xFF28465E.toInt()
        canvas.drawOval(220f, 230f, 1250f, 650f, paint)
        paint.color = 0xFF192F48.toInt()
        canvas.drawOval(500f, 280f, 1400f, 750f, paint)
    }

    fun logo(): Bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { bitmap ->
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF56D7E8.toInt() }
        canvas.drawCircle(32f, 32f, 30f, paint)
        paint.color = Color.WHITE
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        canvas.drawOval(12f, 22f, 52f, 42f, paint)
    }
}
