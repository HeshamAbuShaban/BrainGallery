package com.brain.gallery.domain.organize

import com.brain.gallery.data.local.PersonEntity
import com.brain.gallery.data.local.VideoEntity
import com.brain.gallery.engine.DuplicateFinder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the hub promises about people and moments.
 *
 * Break vectors: a wall of identically-titled people, a name that shifts when
 * the library changes, one moment split by folders, and a steady stream of
 * clips chained into a single endless "event".
 */
class GroupBuilderTest {
    private val builder = GroupBuilder(DuplicateFinder())
    private val base = 1_700_000_000L

    private fun video(
        id: Long,
        personId: Int = -1,
        folder: String = "Camera",
        at: Long = base,
        category: String = "unknown"
    ) = VideoEntity(
        id = id, uri = "uri://$id", displayName = "v$id", durationMs = 30_000,
        sizeBytes = 1, dateAddedSec = at, folderName = folder,
        personId = personId, category = category
    )

    private fun people(groups: List<SmartGroup>) = groups.filter { it.kind == GroupKind.PEOPLE }
    private fun events(groups: List<SmartGroup>) = groups.filter { it.kind == GroupKind.EVENT }

    @Test
    fun `unnamed people get distinct names that do not shift with library size`() {
        val persons = listOf(PersonEntity(id = 5), PersonEntity(id = 9))
        val videos = listOf(
            video(1, personId = 5), video(2, personId = 5),
            video(3, personId = 9), video(4, personId = 9))
        val titles = people(builder.build(videos, persons)).map { it.title }.toSet()
        assertEquals(setOf("Person 1", "Person 2"), titles)
    }

    @Test
    fun `a real name beats the fallback, a suggestion beats the number`() {
        val persons = listOf(
            PersonEntity(id = 5, name = "Sara"),
            PersonEntity(id = 9, suggestedName = "Omar"))
        val videos = listOf(
            video(1, personId = 5), video(2, personId = 5),
            video(3, personId = 9), video(4, personId = 9))
        val titles = people(builder.build(videos, persons)).map { it.title }.toSet()
        assertEquals(setOf("Sara", "Omar"), titles)
    }

    @Test
    fun `one moment across folders is one event`() {
        val videos = listOf(
            video(1, folder = "Camera", at = base),
            video(2, folder = "WhatsApp", at = base + 3600),
            video(3, folder = "Camera", at = base + 7200))
        val ev = events(builder.build(videos))
        assertEquals(1, ev.size)
        assertEquals(3, ev[0].videos.size)
        assertTrue("subtitle was '${ev[0].subtitle}'", ev[0].subtitle.contains("2 folders"))
    }

    @Test
    fun `a steady stream is split by span, not chained into one endless event`() {
        // Every 10 hours: no gap is quiet enough to break the burst, so only
        // the 3-day span cap can.
        val videos = (0..9).map { video(it + 1L, at = base + it * 10 * 3600L) }
        assertTrue(events(builder.build(videos)).size >= 2)
    }

    @Test
    fun `a day apart is two events`() {
        val videos = listOf(
            video(1, at = base), video(2, at = base + 600),
            video(3, at = base + 2 * 86400), video(4, at = base + 2 * 86400 + 600))
        val ev = events(builder.build(videos))
        assertEquals(2, ev.size)
        assertEquals(2, ev[0].videos.size)
    }
}
