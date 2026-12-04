package com.luncher.domain.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ContentSourceImagesTest {
    @Test
    fun `shared fake loads the publishing app image and records its requested size`() {
        val image = Any()
        val images = FakeContentSourceImages(mutableMapOf("tv.movies" to image))
        assertSame(image, images.load("tv.movies", 80) { false })
        assertEquals(listOf(FakeContentSourceImages.Request("tv.movies", 80)), images.requests)
    }

    @Test
    fun `shared fake returns no image for unknown or cancelled loads`() {
        val images = FakeContentSourceImages(mutableMapOf("tv.movies" to Any()))
        assertNull(images.load("tv.missing", 64) { false })
        assertNull(images.load("tv.movies", 96) { true })
        assertEquals(listOf(
            FakeContentSourceImages.Request("tv.missing", 64),
            FakeContentSourceImages.Request("tv.movies", 96),
        ), images.requests)
    }

    @Test
    fun `program metadata is optional without changing existing defaults`() {
        val program = ContentProgram(1, "tv.movies", "Film", "movies://play/1")
        assertNull(program.logoUri)
        assertNull(program.description)
        assertNull(program.episodeTitle)
        assertNull(program.seasonNumber)
        assertNull(program.episodeNumber)
        assertNull(program.releaseDate)
        assertEquals(0L, program.durationMillis)
    }
}
