package com.brain.gallery.domain.library

/**
 * One user intent, stated as a desired state rather than a delta.
 *
 * SetFavorite(true) run twice is the same result as running it once, which is
 * what makes retries and crash recovery safe. Never add a Toggle here.
 */
sealed interface LibraryCommand {
    data class SetFavorite(
        val refs: List<MediaRef>,
        val favorite: Boolean
    ) : LibraryCommand
}

/** The aggregate verdict for one command. */
enum class CommandStatus { APPLIED, PARTIAL, NO_OP, FAILED }

enum class NoOpReason { ALREADY_IN_STATE, DUPLICATE }

/** What happened to one item, never collapsed into a boolean. */
sealed interface ItemOutcome {
    val ref: MediaRef

    data class Applied(override val ref: MediaRef, val previous: Boolean) : ItemOutcome
    data class NoOp(override val ref: MediaRef, val reason: NoOpReason) : ItemOutcome
    data class NotFound(override val ref: MediaRef) : ItemOutcome
    data class Failed(override val ref: MediaRef, val error: String) : ItemOutcome
}

/**
 * Per-item outcomes plus the counts the UI is allowed to speak.
 * A partial run is never reported as success.
 */
data class CommandResult(
    val command: LibraryCommand,
    val outcomes: List<ItemOutcome>
) {
    val applied: Int get() = outcomes.count { it is ItemOutcome.Applied }
    val unchanged: Int get() = outcomes.count { it is ItemOutcome.NoOp }
    val missing: Int get() = outcomes.count { it is ItemOutcome.NotFound }
    val failed: Int get() = outcomes.count { it is ItemOutcome.Failed }
    val requested: Int get() = outcomes.size

    val status: CommandStatus
        get() = when {
            requested == 0 -> CommandStatus.NO_OP
            failed == requested -> CommandStatus.FAILED
            applied == 0 -> CommandStatus.NO_OP
            applied == requested -> CommandStatus.APPLIED
            else -> CommandStatus.PARTIAL
        }
}

/**
 * Pure planning for SetFavorite: dedupe, classify, and decide what to write.
 *
 * [current] maps a ref to its stored favorite value, or null when the row no
 * longer exists. Keeping this pure is what lets the JVM tests cover the id
 * collisions, duplicates and stale rows without a device.
 */
object FavoritePlanner {
    data class Plan(val updates: List<MediaRef>, val outcomes: List<ItemOutcome>)

    fun plan(
        refs: List<MediaRef>,
        desired: Boolean,
        current: Map<MediaRef, Boolean?>
    ): Plan {
        val seen = mutableSetOf<MediaRef>()
        val updates = mutableListOf<MediaRef>()
        val outcomes = mutableListOf<ItemOutcome>()
        refs.forEach { ref ->
            val existing = current[ref]
            when {
                !seen.add(ref) ->
                    outcomes += ItemOutcome.NoOp(ref, NoOpReason.DUPLICATE)
                existing == null ->
                    outcomes += ItemOutcome.NotFound(ref)
                existing == desired ->
                    outcomes += ItemOutcome.NoOp(ref, NoOpReason.ALREADY_IN_STATE)
                else -> {
                    updates += ref
                    outcomes += ItemOutcome.Applied(ref, previous = existing)
                }
            }
        }
        return Plan(updates, outcomes)
    }
}
