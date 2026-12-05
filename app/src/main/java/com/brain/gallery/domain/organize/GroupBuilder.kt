package com.brain.gallery.domain.organize

import com.brain.gallery.data.local.PersonEntity
import com.brain.gallery.data.local.VideoEntity
import com.brain.gallery.engine.DuplicateFinder
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

data class SmartGroup(
    val id: String,
    val title: String,
    val subtitle: String,
    val kind: GroupKind,
    val videos: List<VideoEntity>,
    val accent: Long, // ARGB for card gradient
    val keeperIds: Set<Long> = emptySet(),
    val redundantIds: Set<Long> = emptySet(),
    val savingsBytes: Long = 0L,
    val personId: Int = -1,
    val splitSuggested: Boolean = false,
    /** Several clusters independently named the same thing => probably one person. */
    val nameCollision: String? = null
)

enum class GroupKind { ALL, MEMORIES, PEOPLE, DUPLICATES, JUNK, FAVORITES, CATEGORY, EVENT, GEMS, ON_THIS_DAY, UNREVIEWED, ALBUM }

/**
 * A user album, as the builder sees it: the pure facts, no Room. The engine
 * never creates or orders albums — it only renders them where the user put
 * their clips.
 */
data class Album(val id: Long, val name: String, val createdAt: Long)

@Singleton
class GroupBuilder @Inject constructor(private val dups: DuplicateFinder) {

    fun build(
        all: List<VideoEntity>,
        persons: List<PersonEntity> = emptyList(),
        duplicatesOn: Boolean = true,
        junkThreshold: Float = 0.5f,
        /** Names the user chose, keyed by group id. Always wins over the engine's label. */
        customNames: Map<String, String> = emptyMap(),
        /** The user's own shelves. Shown even when empty, so a fresh album is visible. */
        albums: List<Album> = emptyList()
    ): List<SmartGroup> {
        if (all.isEmpty()) return emptyList()

        val out = mutableListOf<SmartGroup>()
        // The door to everything. The shelves below are the brain's opinions;
        // this one is the ground truth — every video on the device, so the
        // answer to "is this really all of them?" is always yes, one tap away.
        out += SmartGroup(
            "all", "Everything",
            "all ${all.size} videos on this device · nothing hidden",
            GroupKind.ALL, all.sortedByDescending { it.dateAddedSec }, 0xFF94A3B8
        )
        val memories = all.filter { it.junkScore < junkThreshold }
        val junk = all.filter { it.junkScore >= junkThreshold }
        val favs = all.filter { it.isFavorite }
        val byId = persons.associateBy { it.id }

        // Memories is a shelf of picks, not the whole library: favorites first,
        // then recent months, then clips with smiles in them. Everything else
        // still lives in its own group below. A shelf that holds everything
        // holds nothing — that is what "1312 videos worth keeping" was.
        val memPool = memories
        val curated = (memPool.filter { it.isFavorite } +
            memPool.filter { !it.isFavorite && ageDays(it) <= 120 } +
            memPool.filter { it.smileCount > 0 })
            .distinctBy { it.id }
            .sortedByDescending { it.dateAddedSec }
        out += SmartGroup("memories", "Memories", "${curated.size} favorites, recent and smiles",
            GroupKind.MEMORIES, curated, 0xFF8B5CF6)

        // Identity: real names when known, split warnings when bimodality detected.
        // How many distinct clusters independently claim each name? More than one
        // for the same name is a fragmentation signal we can offer to repair.
        val nameHits = persons.filter { it.name.isBlank() && it.suggestedName.isNotBlank() }
            .groupingBy { it.suggestedName.lowercase() }.eachCount()
        // Stable, distinct fallback names: every unnamed person used to read
        // "Unknown person", so the hub showed a wall of identical cards. Rank
        // by id, which never changes, so "Person 3" is the same person forever.
        val personRank = persons.sortedBy { it.id }
            .mapIndexed { i, p -> p.id to i + 1 }.toMap()

        val grouped = all.filter { it.personId >= 0 }.groupBy { it.personId }
        for ((pid, list) in grouped.entries.sortedByDescending { it.value.size }) {
            if (list.size < 2) continue
            val p = byId[pid]
            val label = p?.name?.takeIf { it.isNotBlank() }
                ?: p?.suggestedName?.takeIf { it.isNotBlank() }
                ?: "Person ${personRank[pid] ?: pid}"
            val smiles = list.sumOf { it.smileCount }
            val note = when {
                p?.splitSuggested == true -> "might be two people"
                p?.suggestedName?.isNotBlank() == true && p.name.isBlank() -> "named \"${p.suggestedName}\" by context"
                else -> "${list.size} videos${if (smiles > 0) " • $smiles smiles" else ""}"
            }
            val key = (p?.suggestedName ?: p?.name ?: "").lowercase()
            val collision = if (p?.name.isNullOrBlank() && (nameHits[key] ?: 0) > 1)
                p?.suggestedName else null
            out += SmartGroup("person_$pid", label, note, GroupKind.PEOPLE,
                list.sortedByDescending { it.dateAddedSec }, 0xFFEC4899,
                personId = pid, splitSuggested = p?.splitSuggested == true,
                nameCollision = collision)
        }
        if (grouped.isEmpty()) {
            val people = memories.filter { it.faceCount > 0 }
            if (people.isNotEmpty()) {
                val smiles = people.sumOf { it.smileCount }
                out += SmartGroup("people", "People",
                    "${people.size} videos • $smiles smiles", GroupKind.PEOPLE,
                    people.sortedWith(compareByDescending<VideoEntity> { it.smileCount }
                        .thenByDescending { it.faceCount }), 0xFFEC4899)
            }
        }

        // Duplicates: keeper first per set, actionable savings.
        val dupSets = if (duplicatesOn) dups.find(all) else emptyList()
        if (dupSets.isNotEmpty()) {
            val redundantCount = dupSets.sumOf { it.redundant.size }
            val savings = dupSets.sumOf { it.savingsBytes }
            out += SmartGroup("dups", "Duplicates",
                "${dupSets.size} sets • free ${fmtSize(savings)}", GroupKind.DUPLICATES,
                dupSets.flatMap { it.all },
                0xFFF59E0B,
                keeperIds = dupSets.map { it.keeper.id }.toSet(),
                redundantIds = dupSets.flatMap { it.redundant }.map { it.id }.toSet(),
                savingsBytes = savings)
        }
        val gems = memories.filter { it.watchCount == 0 && ageDays(it) > 180 }
        if (gems.isNotEmpty()) out += SmartGroup("gems", "Buried gems",
            "${gems.size} unseen for 6+ months", GroupKind.GEMS,
            gems.sortedBy { it.dateAddedSec }, 0xFF06B6D4)
        val otd = memories.filter { isOnThisDay(it.dateAddedSec) }
        if (otd.isNotEmpty()) out += SmartGroup("otd", "On this day",
            "From years past, today", GroupKind.ON_THIS_DAY, otd, 0xFFF59E0B)
        if (favs.isNotEmpty()) out += SmartGroup("favs", "Favorites",
            "${favs.size} hand-picked", GroupKind.FAVORITES, favs, 0xFFEC4899)

        // Events: cluster same-folder videos added within 3 days of each other.
        out += clusterEvents(memories).take(4)

        // Subject categories, but only where the evidence actually holds up.
        //
        // A category is a guess from labels on single frames, so a raw count
        // means little: "baby" once fired on an adult speaker and "pet" on a
        // picture of text, and a group titled that is worse than no group at all.
        // A category is only offered when the clips agree, the brain is confident
        // in them, and the bucket is big enough to be a real theme. Everything
        // else stays in the library, unlabelled and unhurried, until it does.
        all.groupBy { it.effectiveGroup }
            .filter { (cat, list) -> cat != "unknown" && list.size >= MIN_CATEGORY_VIDEOS }
            .mapNotNull { (cat, list) ->
                // Anything the user placed by hand is their decision already, so
                // it is offered as-is; only engine-inferred buckets face the gate.
                if (list.any { it.manualGroup.isNotBlank() }) {
                    return@mapNotNull Triple(cat, list, 1f)
                }
                val confident = list.count { it.confidence >= CATEGORY_MIN_CONFIDENCE }
                // A hand-placed clip counts as agreement with its own group; there
                // is no label to agree with and the user already decided.
                val tagAgree = list.count {
                    cat in it.tagList || it.manualGroup.isNotBlank()
                }.toFloat() / list.size
                // Share of the library this bucket claims, and how it is spread.
                val spread = list.map { it.folderName.lowercase() }.distinct().size
                if (confident.toFloat() / list.size < CATEGORY_MIN_CONFIDENT_SHARE) null
                else Triple(cat, list, tagAgree)
            }
            .sortedByDescending { (_, list, agree) -> list.size * (0.5f + agree) }
            .take(4)
            .forEach { (cat, list, agree) ->
                val solid = agree >= 0.6f
                out += SmartGroup(
                    "cat_$cat", cat.replaceFirstChar { it.uppercase() },
                    "${list.size} videos" + if (solid) "" else " • still learning",
                    GroupKind.CATEGORY,
                    list.sortedByDescending { it.dateAddedSec }, accentFor(cat)
                )
            }

        val unreviewed = all.filter { it.brainLevel < 1 }
        if (unreviewed.isNotEmpty()) out += SmartGroup("unreviewed", "Needs a look",
            "${unreviewed.size} not understood yet", GroupKind.UNREVIEWED, unreviewed, 0xFF6E7681)
        if (junk.isNotEmpty()) out += SmartGroup("junk", "Clutter drawer",
            "${junk.size} memes, screenshots, downloads", GroupKind.JUNK,
            junk.sortedByDescending { it.dateAddedSec }, 0xFF30363D)

        // The user's own shelves, exactly as they built them. Empty albums still
        // show: a shelf you just made should be findable, not invisible until
        // something lands in it.
        for (a in albums) {
            val vids = all.filter { it.albumId == a.id }.sortedByDescending { it.dateAddedSec }
            out += SmartGroup(
                "album_${a.id}", a.name,
                if (vids.isEmpty()) "empty — tick clips and add them"
                else "${vids.size} clips",
                GroupKind.ALBUM, vids, 0xFF6366F1
            )
        }

        // A name the user chose beats any engine label, for every kind of group.
        if (customNames.isEmpty()) return out
        return out.map { g ->
            customNames[g.id]?.takeIf { it.isNotBlank() }?.let { g.copy(title = it) } ?: g
        }
    }

    /**
     * Events are one moment in your life, not one folder. Clustering globally
     * by time is what lets a trip shot on Camera and forwarded through
     * WhatsApp become a single event instead of two strangers.
     *
     * A burst ends on a real gap OR when it has simply run long: a phone that
     * adds a clip every day would otherwise chain months into one "event".
     */
    private fun clusterEvents(memories: List<VideoEntity>): List<SmartGroup> {
        if (memories.isEmpty()) return emptyList()
        val bursts = mutableListOf<MutableList<VideoEntity>>()
        for (v in memories.sortedBy { it.dateAddedSec }) {
            val cur = bursts.lastOrNull()
            val startsNew = cur == null ||
                v.dateAddedSec - cur.last().dateAddedSec > EVENT_GAP_SEC ||
                v.dateAddedSec - cur.first().dateAddedSec > EVENT_MAX_SPAN_SEC
            if (startsNew) bursts += mutableListOf(v) else cur += v
        }
        return bursts.filter { it.size >= 2 }
            .map { it.toEvent() }
            .sortedByDescending { it.videos.size }
            .take(6)
    }

    private fun List<VideoEntity>.toEvent(): SmartGroup {
        val folders = groupingBy { it.folderName.lowercase() }.eachCount()
        val topFolder = folders.maxByOrNull { it.value }?.key.orEmpty()
        val cat = groupingBy { it.category }.eachCount()
            .filterKeys { it != "unknown" }
            .maxByOrNull { it.value }?.key
        val label = cat?.replaceFirstChar { it.uppercase() }
            ?: topFolder.replaceFirstChar { it.uppercase() }.ifEmpty { "A day" }
        val where = if (folders.size > 1) "${folders.size} folders"
            else topFolder.ifBlank { "mixed" }
        return SmartGroup(
            "event_${first().id}", label, "$size clips • $where", GroupKind.EVENT,
            sortedByDescending { it.dateAddedSec }, 0xFF10B981)
    }

    private fun ageDays(v: VideoEntity) =
        (System.currentTimeMillis() / 1000 - v.dateAddedSec) / 86400

    private companion object {
        /** A bucket smaller than this is a coincidence, not a theme. */
        const val MIN_CATEGORY_VIDEOS = 8
        /** The brain has to be reasonably sure about the clip. */
        const val CATEGORY_MIN_CONFIDENCE = 0.5f
        /** ...and reasonably sure about most of the bucket, not just one or two. */
        const val CATEGORY_MIN_CONFIDENT_SHARE = 0.6f
        /** Quiet for this long and a moment is over. */
        const val EVENT_GAP_SEC = 12 * 3600L
        /** However steady the stream, one event never spans more than this. */
        const val EVENT_MAX_SPAN_SEC = 3 * 86400L
    }

    private fun isOnThisDay(dateAddedSec: Long): Boolean {
        if (dateAddedSec <= 0) return false
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = dateAddedSec * 1000 }
        return now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR) &&
            now.get(Calendar.YEAR) != then.get(Calendar.YEAR)
    }
    private fun accentFor(cat: String): Long = when (cat) {
        "birthday", "wedding" -> 0xFFEC4899
        "trip", "beach", "travel" -> 0xFF06B6D4
        "food" -> 0xFFF59E0B
        "sport", "gaming" -> 0xFF10B981
        "music" -> 0xFF8B5CF6
        else -> 0xFF8B5CF6
    }
}

fun fmtSize(bytes: Long): String {
    if (bytes < 1024 * 1024) return "${bytes / 1024} KB"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb < 1024) "%.0f MB".format(mb) else "%.1f GB".format(mb / 1024)
}
