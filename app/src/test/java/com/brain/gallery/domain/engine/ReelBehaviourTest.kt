package com.brain.gallery.domain.engine

import com.brain.gallery.data.local.VideoEntity
import com.brain.gallery.domain.FeedTuning
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * The reel's anti-repetition machinery, pinned.
 *
 * Break vectors: fatigue that never fires or never fades, a diversity cap that
 * does not cap, the fill pass resurrecting clips a rule dropped, and a wrap
 * that forgets the served set.
 */
class ReelBehaviourTest {
    private val composer = FeedComposer()
    private val now = 1_000_000_000_000L

    private fun video(
        id: Long,
        personId: Int = -1,
        folder: String = "f$id",
        category: String = "family",
        watched: Boolean = false,
        skipCount: Int = 0,
        completion: Float = 0.9f
    ) = VideoEntity(
        id = id, uri = "uri://$id", displayName = "v$id", durationMs = 30_000,
        sizeBytes = 1, dateAddedSec = now / 1000 - 86_400,
        folderName = folder, category = category, personId = personId,
        watchCount = if (watched) 3 else 0,
        completionSum = if (watched) completion * 3 else 0f,
        skipCount = skipCount
    )

    // ---- fatigue ----

    @Test
    fun `a clip served minutes ago scores below the same clip unserved`() {
        val v = video(1)
        val fresh = composer.score(v, emptySet(), 12, FeedTuning())
        val fatigued = composer.score(
            v, emptySet(), 12, FeedTuning(), servedAt = mapOf(1L to now - 60_000), nowMs = now)
        assertTrue("fatigued=${fatigued.score} fresh=${fresh.score}",
            fatigued.score < fresh.score)
        assertTrue(fatigued.reason.contains("shown a lot lately"))
    }

    @Test
    fun `fatigue fades with time and weight zero disables it`() {
        val v = video(1)
        val plain = composer.score(v, emptySet(), 12, FeedTuning()).score
        val monthAgo = composer.score(
            v, emptySet(), 12, FeedTuning(),
            servedAt = mapOf(1L to now - 29L * 86_400_000L), nowMs = now)
        assertEquals(plain, monthAgo.score, 0.01f)
        val off = composer.score(
            v, emptySet(), 12, FeedTuning(fatigueWeight = 0f),
            servedAt = mapOf(1L to now), nowMs = now)
        assertEquals(plain, off.score, 0.0001f)
    }

    // ---- diversity ----

    @Test
    fun `one person cannot own the reel window`() {
        // 6 clips of person 1, then a dozen clips each of a distinct person,
        // each with its own category: only the person cap can bite, and the
        // supply is varied enough that the fill pass (which bypasses the cap)
        // never runs.
        val pool = (1L..6L).map { video(it, personId = 1, category = "c$it") } +
            (7L..18L).map { video(it, personId = it.toInt(), category = "c$it") }
        val out = composer.compose(
            pool, emptyList(), tuning = FeedTuning(feedLength = 10, variety = 1f),
            random = Random(3))
        assertEquals(10, out.size)
        assertTrue("person 1 appeared ${out.count { it.video.personId == 1 }} times",
            out.count { it.video.personId == 1 } <= FeedComposer.PERSON_CAP)
    }

    // ---- wrap-around ----

    @Test
    fun `a wrap serves the whole library and never a suppressed clip`() {
        val pool = (1L..6L).map { video(it) }
        val out = composer.compose(
            pool, emptyList(),
            suppressed = setOf(4L),
            tuning = FeedTuning(feedLength = 10, variety = 0f, fatigueWeight = 0f),
            exclude = (1L..5L).toSet(),
            servedAt = mapOf(1L to now - 5_000L, 2L to now - 4_000L, 3L to now - 3_000L,
                5L to now - 2_000L, 6L to now - 1_000L),
            nowMs = now,
            random = Random(1))
        assertTrue(out.none { it.video.id == 4L })
        assertEquals(setOf(1L, 2L, 3L, 5L, 6L), out.map { it.video.id }.toSet())
    }
}
