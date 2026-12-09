package com.brain.gallery.data.library

import androidx.room.withTransaction
import com.brain.gallery.data.local.BrainDatabase
import com.brain.gallery.data.local.NotInterestedEntity
import com.brain.gallery.data.local.PersonEntity
import com.brain.gallery.domain.library.CommandResult
import com.brain.gallery.domain.library.FavoritePlanner
import com.brain.gallery.domain.library.ItemOutcome
import com.brain.gallery.domain.library.LibraryCommand
import com.brain.gallery.domain.library.MediaRef
import com.brain.gallery.domain.library.MediaType
import com.brain.gallery.domain.library.NoOpReason
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * The one executor for library verbs that are database-only.
 *
 * Every verb follows the same contract: explicit desired state, re-validation
 * of each row inside one short Room transaction, per-item outcomes, and no
 * claim that a database transaction can cover MediaStore or a system dialog.
 * Delete stays a separate saga on purpose; it is not one of these verbs.
 *
 * Callers are expected to be reactive already: Room emits after a successful
 * write, so a screen that observes its query updates itself. A command result
 * is feedback for the human, not a refresh signal.
 */
class LibraryCommandExecutor @Inject constructor(
    private val db: BrainDatabase
) {
    suspend fun execute(command: LibraryCommand): CommandResult = try {
        when (command) {
            is LibraryCommand.SetFavorite -> setFavorite(command)
            is LibraryCommand.AssignToGroup -> assignToGroup(command)
            is LibraryCommand.AssignToAlbum -> assignToAlbum(command)
            is LibraryCommand.AssignToPerson -> assignToPerson(command)
            is LibraryCommand.Hide -> hide(command)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // The transaction rolled back; report every distinct ref as failed.
        CommandResult(command, command.refs.distinct().map {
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

    private suspend fun assignToGroup(command: LibraryCommand.AssignToGroup): CommandResult =
        db.withTransaction {
            val target = command.group.trim()
            val outcomes = mutableListOf<ItemOutcome>()
            val write = mutableListOf<Long>()
            for (ref in command.refs.distinct()) {
                if (ref.type != MediaType.VIDEO) {
                    outcomes += ItemOutcome.Unsupported(ref, "groups are video shelves today")
                    continue
                }
                val v = db.videoDao().getById(ref.id)
                when {
                    v == null -> outcomes += ItemOutcome.NotFound(ref)
                    v.manualGroup == target ->
                        outcomes += ItemOutcome.NoOp(ref, NoOpReason.ALREADY_IN_STATE)
                    else -> {
                        outcomes += ItemOutcome.Reassigned(ref, v.manualGroup, target)
                        write += v.id
                    }
                }
            }
            if (write.isNotEmpty()) db.videoDao().setManualGroup(write, target)
            CommandResult(command, outcomes)
        }

    private suspend fun assignToAlbum(command: LibraryCommand.AssignToAlbum): CommandResult =
        db.withTransaction {
            val outcomes = mutableListOf<ItemOutcome>()
            val write = mutableListOf<Long>()
            for (ref in command.refs.distinct()) {
                if (ref.type != MediaType.VIDEO) {
                    outcomes += ItemOutcome.Unsupported(ref, "albums are video shelves today")
                    continue
                }
                val v = db.videoDao().getById(ref.id)
                when {
                    v == null -> outcomes += ItemOutcome.NotFound(ref)
                    v.albumId == command.albumId ->
                        outcomes += ItemOutcome.NoOp(ref, NoOpReason.ALREADY_IN_STATE)
                    else -> {
                        outcomes += ItemOutcome.Reassigned(
                            ref, v.albumId.toString(), command.albumId.toString())
                        write += v.id
                    }
                }
            }
            if (write.isNotEmpty()) db.supportDao().assignToAlbum(write, command.albumId)
            CommandResult(command, outcomes)
        }

    private suspend fun assignToPerson(command: LibraryCommand.AssignToPerson): CommandResult =
        db.withTransaction {
            val outcomes = mutableListOf<ItemOutcome>()
            // A negative target means "a new person for this batch" - one, not
            // one per clip, so a multi-select stays one person.
            var created: Int? = null
            for (ref in command.refs.distinct()) {
                if (ref.type != MediaType.VIDEO) {
                    outcomes += ItemOutcome.Unsupported(ref, "people are read from videos today")
                    continue
                }
                val v = db.videoDao().getById(ref.id)
                if (v == null) {
                    outcomes += ItemOutcome.NotFound(ref)
                    continue
                }
                val target: Int = if (command.personId >= 0) command.personId
                else created ?: db.personDao()
                    .insertPerson(PersonEntity(createdAt = System.currentTimeMillis()))
                    .toInt().also { created = it }
                if (v.personId == target) {
                    outcomes += ItemOutcome.NoOp(ref, NoOpReason.ALREADY_IN_STATE)
                    continue
                }
                val vectors = db.personDao().vectorsForVideo(ref.id)
                for (vec in vectors) db.personDao().assignVector(vec.id, target)
                db.videoDao().setPerson(ref.id, target)
                // Hand-placing a clip is a statement about identity: verified.
                db.personDao().verify(target)
                outcomes += ItemOutcome.Reassigned(ref, v.personId.toString(), target.toString())
            }
            CommandResult(command, outcomes)
        }

    private suspend fun hide(command: LibraryCommand.Hide): CommandResult =
        db.withTransaction {
            val already = db.supportDao().notInterestedIds().toSet()
            val outcomes = mutableListOf<ItemOutcome>()
            val write = mutableListOf<Long>()
            for (ref in command.refs.distinct()) {
                when {
                    ref.type != MediaType.VIDEO ->
                        outcomes += ItemOutcome.Unsupported(ref, "the reel can hide videos only")
                    ref.id in already ->
                        outcomes += ItemOutcome.NoOp(ref, NoOpReason.ALREADY_IN_STATE)
                    else -> {
                        outcomes += ItemOutcome.Hidden(ref)
                        write += ref.id
                    }
                }
            }
            write.forEach {
                db.supportDao().addNotInterested(
                    NotInterestedEntity(it, System.currentTimeMillis()))
            }
            CommandResult(command, outcomes)
        }
}
