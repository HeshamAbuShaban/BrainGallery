package com.brain.gallery.data.portability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The mirror's naming rules.
 *
 * Break vectors: a group title that is not a legal folder name, a filename
 * that collides inside one folder, and a second mirror of an unchanged group
 * copying everything again.
 */
class MirrorNamesTest {

    @Test
    fun `folder names are legal everywhere and never blank`() {
        assertEquals("Family_2024", MirrorNames.folder("Family/2024"))
        assertEquals("a_b_c_d", MirrorNames.folder("a:b*c?d"))
        assertEquals("Group", MirrorNames.folder("   "))
        assertEquals("Trip", MirrorNames.folder("Trip."))
    }

    @Test
    fun `a free name is taken as-is`() {
        assertEquals("a.mp4", MirrorNames.unique("a.mp4", emptyMap(), 10))
    }

    @Test
    fun `the same file already there is not copied twice`() {
        assertNull(MirrorNames.unique("a.mp4", mapOf("a.mp4" to 10L), 10))
    }

    @Test
    fun `a colliding name with different content gets a number`() {
        assertEquals("a (2).mp4",
            MirrorNames.unique("a.mp4", mapOf("a.mp4" to 10L), 20))
        assertEquals("a (3).mp4",
            MirrorNames.unique("a.mp4", mapOf("a.mp4" to 10L, "a (2).mp4" to 20L), 30))
    }

    @Test
    fun `extensionless and multi-dot names keep their shape`() {
        assertEquals("clip (2)", MirrorNames.unique("clip", mapOf("clip" to 1L), 2))
        assertEquals("v.final (2).mp4",
            MirrorNames.unique("v.final.mp4", mapOf("v.final.mp4" to 1L), 2))
    }
}
