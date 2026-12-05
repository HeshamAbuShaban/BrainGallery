package com.brain.gallery.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Repair for a cluster that swallowed everyone.
 *
 * Break vectors: two real people left as one, one real person cut in half,
 * a tiny stray cluster treated as a person, and a mega-cluster that only
 * splits once.
 */
class IdentitySplitTest {

    private fun dir(vararg x: Float) = x

    /** [n] slightly different unit-ish vectors around a direction. */
    private fun cluster(d: FloatArray, n: Int = 8): List<FloatArray> =
        (0 until n).map { i ->
            FloatArray(d.size) { k -> d[k] + 0.01f * (i + 1) * (k + 1) }
        }

    private val e1 = dir(1f, 0f, 0f, 0f)
    private val e2 = dir(0f, 1f, 0f, 0f)
    private val e3 = dir(0f, 0f, 1f, 0f)

    @Test
    fun `two different people in one cluster are split apart`() {
        val plan = planClusterSplit(cluster(e1) + cluster(e2), minCluster = 6)
        assertEquals(2, plan.size)
        assertTrue(plan.all { it.size == 8 })
    }

    @Test
    fun `one person is never cut in half`() {
        assertEquals(1, planClusterSplit(cluster(e1, n = 16), minCluster = 6).size)
    }

    @Test
    fun `a stray few vectors are not a person`() {
        val plan = planClusterSplit(cluster(e1) + cluster(e2, n = 5), minCluster = 6)
        assertEquals(1, plan.size)
        assertEquals(13, plan[0].size)
    }

    @Test
    fun `a mega-cluster splits recursively, not once`() {
        val plan = planClusterSplit(cluster(e1) + cluster(e2) + cluster(e3), minCluster = 6)
        assertEquals(3, plan.size)
        assertEquals(24, plan.sumOf { it.size })
    }

    @Test
    fun `every index lands in exactly one cluster`() {
        val vectors = cluster(e1) + cluster(e2, n = 9)
        val plan = planClusterSplit(vectors, minCluster = 6)
        assertEquals((0 until vectors.size).toSet(), plan.flatten().toSet())
        assertEquals(vectors.size, plan.sumOf { it.size })
    }
}
