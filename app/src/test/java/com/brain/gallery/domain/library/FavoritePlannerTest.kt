package com.brain.gallery.domain.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The first slice of the library-verb methodology: one pure planner, pinned.
 *
 * Break vectors: a photo and a video sharing id, a ref listed twice, a ref the
 * rescan already removed, a favorite that is already in the desired state.
 */
class FavoritePlannerTest {
    private val video7 = MediaRef(MediaType.VIDEO, 7)
    private val photo7 = MediaRef(MediaType.PHOTO, 7)

    @Test
    fun `same numeric id in both media are two different items`() {
        val plan = FavoritePlanner.plan(
            listOf(video7, photo7), desired = true,
            current = mapOf(video7 to false, photo7 to false)
        )
        assertEquals(listOf(video7, photo7), plan.updates)
        assertEquals(2, plan.outcomes.size)
        assertTrue(plan.outcomes.all { it is ItemOutcome.Applied })
    }

    @Test
    fun `a repeated ref is applied once and reported as a duplicate`() {
        val plan = FavoritePlanner.plan(
            listOf(video7, video7), desired = true, current = mapOf(video7 to false)
        )
        assertEquals(listOf(video7), plan.updates)
        assertEquals(1, plan.outcomes.count { it is ItemOutcome.Applied })
        val dup = plan.outcomes.filterIsInstance<ItemOutcome.NoOp>().single()
        assertEquals(NoOpReason.DUPLICATE, dup.reason)
    }

    @Test
    fun `a ref that no longer exists is not found, never applied`() {
        val plan = FavoritePlanner.plan(
            listOf(video7, photo7), desired = true, current = mapOf(video7 to false, photo7 to null)
        )
        assertEquals(listOf(video7), plan.updates)
        assertEquals(ItemOutcome.NotFound(photo7), plan.outcomes.last())
    }

    @Test
    fun `already in the desired state is a no-op, not a write`() {
        val plan = FavoritePlanner.plan(
            listOf(video7), desired = true, current = mapOf(video7 to true)
        )
        assertTrue(plan.updates.isEmpty())
        val noOp = plan.outcomes.single() as ItemOutcome.NoOp
        assertEquals(NoOpReason.ALREADY_IN_STATE, noOp.reason)
    }

    @Test
    fun `an applied item carries its previous value for undo`() {
        val plan = FavoritePlanner.plan(
            listOf(video7), desired = true, current = mapOf(video7 to false)
        )
        assertEquals(false, (plan.outcomes.single() as ItemOutcome.Applied).previous)
    }

    @Test
    fun `a partial command reports partial, never success`() {
        val result = CommandResult(
            LibraryCommand.SetFavorite(listOf(video7, photo7), true),
            listOf(ItemOutcome.Applied(video7, false), ItemOutcome.NotFound(photo7))
        )
        assertEquals(CommandStatus.PARTIAL, result.status)
        assertEquals(1, result.applied)
        assertEquals(1, result.missing)
    }

    @Test
    fun `an empty command is a no-op`() {
        val result = CommandResult(LibraryCommand.SetFavorite(emptyList(), true), emptyList())
        assertEquals(CommandStatus.NO_OP, result.status)
    }

    @Test
    fun `a moved item counts as applied, an unsupported one never does`() {
        val result = CommandResult(
            LibraryCommand.AssignToGroup(listOf(video7, photo7), "Family"),
            listOf(
                ItemOutcome.Reassigned(video7, "", "Family"),
                ItemOutcome.Unsupported(photo7, "groups are video shelves today")
            )
        )
        assertEquals(1, result.applied)
        assertEquals(1, result.unsupported)
        assertEquals(CommandStatus.PARTIAL, result.status)
    }

    @Test
    fun `a hidden item counts as applied`() {
        val result = CommandResult(
            LibraryCommand.Hide(listOf(video7)), listOf(ItemOutcome.Hidden(video7)))
        assertEquals(CommandStatus.APPLIED, result.status)
    }
}
