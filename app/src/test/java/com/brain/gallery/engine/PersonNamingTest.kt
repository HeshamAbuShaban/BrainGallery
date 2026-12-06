package com.brain.gallery.engine

import com.brain.gallery.data.local.VideoEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The only automatic naming in the app.
 *
 * Break vectors: one clip naming a person, a container word becoming a name,
 * an animal or an insult reaching a person, Arabic variants counted as two
 * different names, and a name that loses its original spelling.
 */
class PersonNamingTest {

    private fun video(id: Long, folder: String, name: String = "clip$id.mp4") = VideoEntity(
        id = id, uri = "uri://$id", displayName = name, durationMs = 30_000,
        sizeBytes = 1, dateAddedSec = 1_700_000_000L, folderName = folder
    )

    @Test
    fun `a folder shared by the group names the person`() {
        val clips = (1L..4L).map { video(it, folder = "Family") } + video(9, folder = "Camera")
        assertEquals("Family", PersonNaming.best(clips))
    }

    @Test
    fun `one clip can never name a person`() {
        val clips = listOf(video(1, "Camera"), video(2, "Camera"), video(3, "Ahmed"))
        assertEquals(null, PersonNaming.best(clips))
    }

    @Test
    fun `fewer than two clips decide nothing`() {
        assertNull(PersonNaming.best(listOf(video(1, "Ahmed"))))
        assertNull(PersonNaming.best(emptyList()))
    }

    @Test
    fun `container and platform words are not names`() {
        val clips = (1L..3L).map { video(it, folder = "WhatsApp Video") }
        assertNull(PersonNaming.best(clips))
    }

    @Test
    fun `an animal or an insult never becomes a person name`() {
        assertNull(PersonNaming.best((1L..3L).map { video(it, folder = "Dog") }))
        assertNull(PersonNaming.best((1L..3L).map { video(it, folder = "Idiot") }))
    }

    @Test
    fun `arabic variants count together and keep their spelling`() {
        val clips = listOf(
            video(1, folder = "أحمد"),
            video(2, folder = "احمد"),
            video(3, folder = "أحمد")
        )
        // Folded they are one token; the first spelling seen is returned.
        assertEquals("أحمد", PersonNaming.best(clips))
    }

    @Test
    fun `a date is not a name`() {
        val clips = (1L..3L).map { video(it, folder = "20241105") }
        assertNull(PersonNaming.best(clips))
    }

    @Test
    fun `a shared file word can name when folders say nothing`() {
        val clips = listOf(
            video(1, "Camera", "birthday_1.mp4"),
            video(2, "Camera", "birthday_2.mp4"),
            video(3, "Camera", "random.mp4")
        )
        assertEquals("Birthday", PersonNaming.best(clips))
    }

    @Test
    fun `a folder word outranks a file word at equal reach`() {
        val clips = listOf(
            video(1, "Sara", "holiday_1.mp4"),
            video(2, "Sara", "holiday_2.mp4")
        )
        assertEquals("Sara", PersonNaming.best(clips))
    }
}
