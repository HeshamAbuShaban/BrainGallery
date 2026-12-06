package com.brain.gallery.engine

import com.brain.gallery.data.local.VideoEntity

/**
 * A person's name, from the words that surround their clips.
 *
 * This is the only automatic naming the app does, so it is deliberately
 * humble: a name must be shared by a real share of the group (one clip's
 * folder can never name a person), folder words outrank file words, and a
 * token that is generic, a date, an animal, an object or an insult is simply
 * not a person's name. Nothing found means nothing claimed — the caller falls
 * back to "Person N", which is honest.
 *
 * Arabic (and any script) is folded only for *counting*: diacritics and
 * tatweel go, alef/ya/ta-marbuta variants unify, Arabic-Indic digits become
 * ASCII. The chosen token is returned exactly as the library spells it.
 */
internal object PersonNaming {

    /** Words that describe a container, a file or a platform, never a human. */
    private val generic = setOf(
        "video", "videos", "vid", "vids", "img", "image", "images", "photo", "photos",
        "camera", "whatsapp", "telegram", "instagram", "tiktok", "snapchat", "facebook",
        "download", "downloads", "screenrec", "screenrecordings", "screen", "screenshot",
        "screenshots", "movie", "movies", "clip", "clips", "media", "dcim", "final",
        "new", "temp", "cache", "android", "status", "saved", "received", "sent",
        "videoediting", "editing", "editor", "export", "exports", "output", "render"
    )

    /**
     * Never a name for a person: animals, objects, and a small list of words
     * that would be an insult. Conservative on purpose; a blocked token only
     * costs the fallback.
     */
    private val notAPerson = setOf(
        // animals
        "dog", "dogs", "cat", "cats", "pig", "pigs", "donkey", "monkey", "snake", "rat",
        "seal", "whale", "shark", "cow", "sheep", "goat", "chicken", "duck", "horse",
        "lion", "tiger", "bear", "wolf", "fox", "rabbit", "bird", "fish", "insect",
        // objects / abstractions
        "car", "cars", "phone", "wallpaper", "memes", "meme", "music", "song", "audio",
        "pdf", "document", "documents", "text", "notes", "game", "games", "food",
        // insults (English + Arabic roots, matched after folding)
        "fuck", "shit", "bitch", "asshole", "dick", "porn", "sex", "nigger", "faggot",
        "retard", "idiot", "stupid", "ugly",
        "شرموط", "عرص", "قحب", "خرا", "طيز", "زب", "كسمك", "حقير", "غبي", "قذر"
    )

    /** Fold a token for matching only; display keeps the original spelling. */
    fun fold(s: String): String = buildString {
        for (ch in s) {
            when (ch) {
                in '\u064B'..'\u065F', '\u0670', '\u0640' -> Unit // diacritics, tatweel
                'أ', 'إ', 'آ', 'ٱ' -> append('ا')
                'ى' -> append('ي')
                'ة' -> append('ه')
                in '\u0660'..'\u0669' -> append('0' + (ch - '\u0660'))
                in '\u06F0'..'\u06F9' -> append('0' + (ch - '\u06F0'))
                else -> append(ch.lowercaseChar())
            }
        }
    }

    private fun usable(raw: String): Boolean {
        if (raw.length < 3) return false
        if (raw.all { it.isDigit() }) return false
        if (raw.count { it.isDigit() } >= 4) return false // dates, counters, WA ids
        val f = fold(raw)
        if (f in generic || f in notAPerson) return false
        return true
    }

    private fun tokens(text: String): List<String> =
        text.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() && usable(it) }

    /**
     * The best shared name, or null. Folder tokens weigh 2, file tokens 1,
     * and a candidate must appear in at least half the group (and never in
     * just one clip) to be a name at all.
     */
    fun best(clips: List<VideoEntity>): String? {
        if (clips.size < 2) return null
        val score = HashMap<String, Int>()
        val display = HashMap<String, String>()
        for (v in clips) {
            tokens(v.folderName).toSet().forEach { t ->
                val k = fold(t)
                score[k] = (score[k] ?: 0) + 2
                display.putIfAbsent(k, t)
            }
            tokens(v.displayName.substringBeforeLast('.')).toSet().forEach { t ->
                val k = fold(t)
                score[k] = (score[k] ?: 0) + 1
                display.putIfAbsent(k, t)
            }
        }
        val share = (clips.size + 1) / 2 // appears in at least half, rounded up
        val needed = maxOf(2, share)
        // How many clips each folded token appeared in, to enforce the bar.
        val hits = HashMap<String, Int>()
        for (v in clips) {
            val ks = (tokens(v.folderName) + tokens(v.displayName.substringBeforeLast('.')))
                .map { fold(it) }.toSet()
            ks.forEach { hits[it] = (hits[it] ?: 0) + 1 }
        }
        val winner = score.entries
            .filter { (hits[it.key] ?: 0) >= needed }
            .maxWithOrNull(compareBy<Map.Entry<String, Int>> { it.value }
                .thenBy { it.key }) ?: return null
        return display[winner.key]?.replaceFirstChar { it.uppercase() }
    }
}
