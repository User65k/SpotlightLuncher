package com.luncher.domain.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class DismissedProgramTest {
    private val program = ContentProgram(1, "tv.movies", "Film", "movies://play/one")

    @Test
    fun `a nonblank content id is the whole identity and is kept verbatim`() {
        val identified = program.copy(contentId = " Movie:one ")
        assertEquals(DismissedProgram("tv.movies", false, contentId = " Movie:one "), identified.dismissal())
        assertEquals(identified.dismissal(), identified.copy(id = 200, intentUri = "movies://new-action").dismissal())
        assertNotEquals(identified.dismissal(), identified.copy(contentId = "movie:other").dismissal())
    }

    @Test
    fun `a missing or blank content id falls back to the exact action not the row id or title`() {
        val key = DismissedProgram("tv.movies", false, intentUri = program.intentUri)
        for (identity in listOf(null, "", " \n\t")) {
            assertEquals(key, program.copy(contentId = identity).dismissal())
        }
        assertEquals(key, program.copy(id = 200, title = "New title").dismissal())
        assertNotEquals(key, program.copy(intentUri = "movies://different").dismissal())
    }

    @Test
    fun `the publishing package and table isolate removals but Watch Next types do not`() {
        for (identity in listOf(null, "movie:one")) {
            val channel = program.copy(contentId = identity)
            val watch = channel.copy(watchNextType = WatchNextType.CONTINUE)
            assertNotEquals(channel.dismissal(), watch.dismissal())
            assertNotEquals(channel.dismissal(), channel.copy(packageName = "tv.other").dismissal())
            assertNotEquals(watch.dismissal(), watch.copy(packageName = "tv.other").dismissal())
            for (type in WatchNextType.entries) {
                assertEquals(watch.dismissal(), watch.copy(watchNextType = type).dismissal())
            }
        }
    }
}
