package com.brain.gallery.domain.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The reel's memory between launches.
 *
 * Break vectors: a re-serve too soon, an old serve that should not exclude,
 * a blob that outgrows itself, and garbage in app_kv.
 */
class ReelMemoryTest {
    private val now = 1_000_000_000_000L

    @Test
    fun `a clip served minutes ago is excluded from a new session`() {
        val m = ReelMemory(mapOf(1L to now - 60_000))
        assertTrue(1L in m.freshExcludes(now))
    }

    @Test
    fun `a clip served yesterday is remembered but not excluded`() {
        val m = ReelMemory(mapOf(1L to now - 24 * 60 * 60 * 1000L))
        assertTrue(m.freshExcludes(now).isEmpty())
        assertEquals(now - 24 * 60 * 60 * 1000L, m.servedAt[1L])
    }

    @Test
    fun `recording stamps the ids and keeps older entries within the horizon`() {
        val m = ReelMemory(mapOf(1L to now - 1000L, 2L to now - 40L * 86_400_000L))
            .recorded(listOf(3L), now)
        assertEquals(now, m.servedAt[3L])
        assertEquals(now - 1000L, m.servedAt[1L])
        // 40 days is past the 30-day horizon: forgotten, the blob cannot grow forever.
        assertEquals(null, m.servedAt[2L])
    }

    @Test
    fun `json round-trips and garbage reads as empty`() {
        val m = ReelMemory(mapOf(7L to now, 9L to now - 5))
        assertEquals(m, ReelMemory.parse(m.json()))
        assertEquals(ReelMemory(), ReelMemory.parse(null))
        assertEquals(ReelMemory(), ReelMemory.parse("not json"))
        assertEquals(ReelMemory(), ReelMemory.parse("{}"))
    }
}
