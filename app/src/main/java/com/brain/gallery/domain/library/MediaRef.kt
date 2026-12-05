package com.brain.gallery.domain.library

/**
 * What a library verb can point at.
 *
 * Video and photo ids come from two different MediaStore collections and can
 * collide numerically, so a bare Long is never a safe identity across media.
 * [storage] is the persisted form and must never be renumbered.
 */
enum class MediaType(val storage: Int) {
    VIDEO(0),
    PHOTO(1);

    companion object {
        fun fromStorage(value: Int): MediaType? = entries.firstOrNull { it.storage == value }
    }
}

/** One stable, typed reference to a library item. */
data class MediaRef(val type: MediaType, val id: Long)
