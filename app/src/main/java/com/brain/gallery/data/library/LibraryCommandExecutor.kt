package com.brain.gallery.data.library

import androidx.room.withTransaction
import com.brain.gallery.data.local.BrainDatabase
import com.brain.gallery.domain.library.CommandResult
import com.brain.gallery.domain.library.FavoritePlanner
import com.brain.gallery.domain.library.ItemOutcome
import com.brain.gallery.domain.library.LibraryCommand
import com.brain.gallery.domain.library.MediaRef
import com.brain.gallery.domain.library.MediaType
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * The one executor for library verbs.
 *
 * Sitting 1 deliberately carries a single non-destructive verb. The contract
 * it establishes is the point: explicit desired state, re-validation inside
 * one short Room transaction, per-item outcomes, and no claim that a database
 * transaction can cover MediaStore or a system dialog (delete will need its
 * own saga, not this method).
 */
class LibraryCommandExecutor @Inject constructor(
    private val db: BrainDatabase
) {
    suspend fun execute(command: LibraryCommand): CommandResult = try {
        when (command) {
            is LibraryCommand.SetFavorite -> setFavorite(command)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // The transaction rolled back; report every distinct ref as failed.
        val refs = when (command) {
            is LibraryCommand.SetFavorite -> command.refs
        }.distinct()
        CommandResult(command, refs.map {
            ItemOutcome.Failed(it, e.message ?: "database error")
        })
    }

    private suspend fun setFavorite(command: LibraryCommand.SetFavorite): CommandResult =
        db.withTransaction {
            val distinct = command.refs.distinct()
            // Re-read inside the transaction: a rescan or another screen may
            // have changed or removed rows since the selection was made.
            val current = LinkedHashMap<MediaRef, Boolean?>()
            distinct.forEach { ref ->
                current[ref] = when (ref.type) {
                    MediaType.VIDEO -> db.videoDao().favorite(ref.id)
                    MediaType.PHOTO -> db.photoDao().favorite(ref.id)
                }
            }
            val plan = FavoritePlanner.plan(command.refs, command.favorite, current)
            plan.updates.forEach { ref ->
                when (ref.type) {
                    MediaType.VIDEO -> db.videoDao().setFavorite(ref.id, command.favorite)
                    MediaType.PHOTO -> db.photoDao().setFavorite(ref.id, command.favorite)
                }
            }
            CommandResult(command, plan.outcomes)
        }
}
