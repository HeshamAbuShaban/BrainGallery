package com.brain.gallery.engine

import com.brain.gallery.data.local.BrainDatabase
import com.brain.gallery.data.local.FaceVectorEntity
import com.brain.gallery.data.vision.FaceEmbedder
import com.brain.gallery.data.vision.Spherical
import javax.inject.Inject
import javax.inject.Singleton

data class MatchDecision(val personId: Int, val ambiguous: Boolean, val best: Float, val margin: Float)

private data class PersonScore(val id: Int, val sim: Float)

/**
 * The pure matcher core, pinned by unit tests: one query hands in every
 * person's vectors, this decides. No database inside.
 */
internal fun decide(
    library: Map<Int, List<FloatArray>>,
    vec: FloatArray,
    minSim: Float,
    minMargin: Float
): MatchDecision {
    val scores = library.entries
        .map { (id, vs) ->
            var best = -2f
            for (v in vs) {
                val c = Spherical.cosine(v, vec)
                if (c > best) best = c
            }
            PersonScore(id, best)
        }
        .filter { it.sim > -2f }
        .sortedByDescending { it.sim }
    val top = scores.firstOrNull() ?: return MatchDecision(-1, false, 0f, 0f)
    val second = scores.getOrNull(1)?.sim ?: 0f
    val margin = top.sim - second
    if (top.sim < minSim) return MatchDecision(-1, false, top.sim, margin)
    if (margin < minMargin) return MatchDecision(-1, true, top.sim, margin)
    return MatchDecision(top.id, false, top.sim, margin)
}

/**
 * Incremental identity: match a new face vector against every person's stored
 * vectors by MAX similarity (not a centroid, which blurs a person into mush).
 * O(new x persons) instead of O(n^2) reclustering.
 *
 * Denial is how the engine shows it learned: `deny` lists persons the user
 * has explicitly rejected for a video — those clusters are simply absent
 * from the decision, like they were never matches to begin with.
 */
@Singleton
class PersonMatcher @Inject constructor(private val db: BrainDatabase) {

    /** One query, all assigned vectors, grouped (no per-person DB round trip). */
    suspend fun vectorsByPerson(deny: Set<Int> = emptySet()): Map<Int, List<FloatArray>> =
        db.personDao().assignedVectors()
            .groupBy { it.personId }
            .filterKeys { it !in deny }
            .mapValues { (_, rows) -> rows.mapNotNull { FaceEmbedder.fromBytes(it.vec) } }
            .filterValues { it.isNotEmpty() }

    suspend fun match(
        vec: FloatArray,
        minSim: Float = 0.42f,
        minMargin: Float = 0.05f,
        deny: Set<Int> = emptySet()
    ): MatchDecision {
        val library = vectorsByPerson(deny)
        if (library.isEmpty()) return MatchDecision(-1, false, 0f, 0f)
        return decide(library, vec, minSim, minMargin)
    }

    suspend fun assignOrCreate(
        videoId: Long, vec: FloatArray, quality: Float, minSim: Float = 0.42f
    ): Int {
        // A re-analysis of the same clip is the same face, not new evidence.
        // Without this the vectors piled up on every reindex and the closest
        // peer of a face could be a copy of itself.
        val existing = db.personDao().vectorsForVideo(videoId)
        val duplicate = existing.firstOrNull { row ->
            FaceEmbedder.fromBytes(row.vec)?.let { IdentityRules.isNearDuplicate(listOf(it), vec) } == true
        }
        if (duplicate != null && duplicate.personId >= 0) return duplicate.personId
        // The user may have already said "this clip is not that person".
        val denied = db.personDao().deniedPersonsFor(videoId).toSet()
        val decision = match(vec, minSim, deny = denied)
        val personId = if (decision.ambiguous) {
            -1 // surface to user: "Person A, or someone new?"
        } else if (decision.personId >= 0) {
            decision.personId
        } else {
            val id = db.personDao().insertPerson(
                com.brain.gallery.data.local.PersonEntity(createdAt = System.currentTimeMillis())
            )
            if (id > 0) id.toInt() else -1
        }
        db.personDao().insertVectors(listOf(
            FaceVectorEntity(
                videoId = videoId, personId = personId,
                vec = FaceEmbedder.toBytes(vec), quality = quality,
                createdAt = System.currentTimeMillis()
            )
        ))
        return personId
    }
}

/**
 * Which person clusters to merge, from the pair similarities between them.
 *
 * Pure and pinned. Three rules, in order:
 *  - only pairs at or above [mergeSim] are candidates;
 *  - greedily take the strongest pair first, and a person takes part in at
 *    most ONE merge per run, so A~B plus B~C can never drag A into C through
 *    B (a chain merge is how two different people become one);
 *  - a pair of differently-named people is never a candidate: a name is the
 *    user's decision, and the engine has no authority to erase it.
 *
 * Ties break on ids so the same input always plans the same merges.
 */
internal fun planMerges(
    edges: List<Triple<Int, Int, Float>>,
    mergeSim: Float,
    maxMerges: Int,
    names: Map<Int, String> = emptyMap()
): List<Pair<Int, Int>> {
    val out = mutableListOf<Pair<Int, Int>>()
    val used = HashSet<Int>()
    edges.asSequence()
        .filter { it.third >= mergeSim }
        .sortedWith(
            compareByDescending<Triple<Int, Int, Float>> { it.third }
                .thenBy { minOf(it.first, it.second) }
                .thenBy { maxOf(it.first, it.second) }
        )
        .forEach { (a, b, _) ->
            if (out.size >= maxMerges) return@forEach
            if (a in used || b in used) return@forEach
            val na = names[a].orEmpty().trim().lowercase()
            val nb = names[b].orEmpty().trim().lowercase()
            if (na.isNotEmpty() && nb.isNotEmpty() && na != nb) return@forEach
            used += a
            used += b
            out += a to b
        }
    return out
}

/**
 * Fragmentation repair.
 *
 * Greedy insertion matching is order-dependent: whoever arrives first seeds a
 * person, and a face photographed under different lighting never quite clears
 * the bar, so one person ends up as five. This pass merges the closest pairs,
 * which makes identity independent of insertion order.
 *
 * One read, one similarity pass, then a plan: the old version recomputed every
 * pair after every single merge, which was quadratic work repeated forty times
 * and quietly stopped converging as the library grew.
 */
@Singleton
class PersonConsolidator @Inject constructor(
    private val db: BrainDatabase,
    private val matcher: PersonMatcher
) {

    suspend fun consolidate(mergeSim: Float = 0.45f, maxMerges: Int = 40): Int {
        val persons = db.personDao().allPersons()
        if (persons.size < 2) return 0
        // One hop for every person's vectors, instead of one query per person.
        // Only the strongest few per person speak for it: a single blurry
        // outlier should not be able to claim a merge, and the cost is bounded.
        val vecs = db.personDao().assignedVectors()
            .groupBy { it.personId }
            .mapValues { (_, rows) ->
                rows.sortedByDescending { it.quality }
                    .take(COMPARE_VECTORS)
                    .mapNotNull { FaceEmbedder.fromBytes(it.vec) }
            }
            .filterValues { it.isNotEmpty() }
        val ids = persons.map { it.id }.filter { vecs[it]?.isNotEmpty() == true }
        val edges = mutableListOf<Triple<Int, Int, Float>>()
        for (i in ids.indices) {
            for (j in i + 1 until ids.size) {
                val a = vecs[ids[i]].orEmpty()
                val b = vecs[ids[j]].orEmpty()
                var s = -2f
                for (va in a) for (vb in b) {
                    val c = Spherical.cosine(va, vb)
                    if (c > s) s = c
                }
                edges += Triple(ids[i], ids[j], s)
            }
        }
        val names = persons.associate { it.id to it.name }
        val plan = planMerges(edges, mergeSim, maxMerges, names)
        var merges = 0
        for ((x, y) in plan) {
            val nx = vecs[x]?.size ?: 0
            val ny = vecs[y]?.size ?: 0
            // Keep the side with a name, then the one with more evidence.
            val keep = when {
                names[x].orEmpty().isNotBlank() && names[y].orEmpty().isBlank() -> x
                names[y].orEmpty().isNotBlank() && names[x].orEmpty().isBlank() -> y
                nx >= ny -> x
                else -> y
            }
            val drop = if (keep == x) y else x
            db.personDao().mergePersons(drop, keep)
            db.videoDao().mergePersons(drop, keep)
            merges++
        }
        return merges
    }

    /** Second chance for vectors the ambiguity gate parked: adopt the clear winners. */
    suspend fun adoptUnassigned(
        minSim: Float = 0.45f,
        minMargin: Float = 0.06f
    ): Int {
        val pending = db.personDao().unassignedVectors()
        if (pending.isEmpty()) return 0
        // Lessons enforced in bulk: video → persons the user rejected.
        val denied = db.personDao().allLessons()
            .groupBy { it.videoId }
            .mapValues { (_, l) -> l.map { it.personId }.toSet() }
        var adopted = 0
        for (row in pending) {
            val vec = FaceEmbedder.fromBytes(row.vec) ?: continue
            val d = matcher.match(vec, minSim, minMargin, deny = denied[row.videoId].orEmpty())
            if (d.personId >= 0 && !d.ambiguous) {
                db.personDao().assignVector(row.id, d.personId)
                adopted++
            }
        }
        return adopted
    }

    private companion object {
        /**
         * Strongest vectors that speak for a person in a merge decision.
         * Bounded on purpose: the pair pass is P², so each extra vector is
         * paid for by every pair.
         */
        const val COMPARE_VECTORS = 6
    }
}

/**
 * The small, pinnable rules the identity pipeline leans on.
 */
internal object IdentityRules {
    /** Two embeddings this close are the same face seen twice, not two faces. */
    const val DUPLICATE_SIM = 0.95f

    fun isNearDuplicate(
        existing: List<FloatArray>,
        vec: FloatArray,
        bar: Float = DUPLICATE_SIM
    ): Boolean = existing.any { Spherical.cosine(it, vec) >= bar }
}

/**
 * Repair for the opposite failure: a cluster that swallowed everyone.
 *
 * Chain merging (and years of runs) can leave one "person" holding hundreds of
 * unrelated faces. Splitting that by hand is hopeless, so this reclusters a
 * flagged person's own vectors and only accepts a split the evidence insists
 * on: two halves, each big enough to be a person, whose centroids are farther
 * apart than two halves of one person ever are. Recursive, so one mega-cluster
 * can become many, and capped, so a pathological row cannot run forever.
 *
 * It never touches a person the user verified or silenced.
 */
@Singleton
class PersonRepairer @Inject constructor(private val db: BrainDatabase) {

    suspend fun repair(maxSplits: Int = 32): Int {
        var splits = 0
        for (p in db.personDao().allPersons()) {
            if (splits >= maxSplits) break
            if (p.verified || p.splitSilenced == true || p.splitSuggested != true) continue
            val rows = db.personDao().vectorsForPerson(p.id)
                .mapNotNull { r -> FaceEmbedder.fromBytes(r.vec)?.let { r to it } }
            if (rows.size < MIN_TOTAL) continue
            val plan = planClusterSplit(rows.map { it.second })
            if (plan.size <= 1) {
                // The warning did not survive its own evidence: clear it.
                db.personDao().clearSplitSuggested(p.id)
                continue
            }
            // The biggest cluster keeps the person, its name and its history;
            // every other cluster becomes a new person the user can name.
            for (cluster in plan.sortedByDescending { it.size }.drop(1)) {
                if (splits >= maxSplits) break
                val newId = db.personDao().insertPerson(
                    com.brain.gallery.data.local.PersonEntity(createdAt = System.currentTimeMillis())
                )
                if (newId <= 0) continue
                for (i in cluster) db.personDao().assignVector(rows[i].first.id, newId.toInt())
                splits++
            }
            db.personDao().clearSplitSuggested(p.id)
        }
        return splits
    }

    private companion object {
        /** Below this many vectors there is nothing worth reclustering. */
        const val MIN_TOTAL = 8
    }
}

/**
 * How a set of vectors should be cut into people, by index. Pure and pinned.
 *
 * Recursive two-means that stops the moment a cut is not convincing. Two
 * independent tests must BOTH say "same person" to keep a cluster whole:
 *  - centroid cosine above [separation] (the halves point the same way), and
 *  - mean cross-similarity above [meanLink] (the halves average alike, not
 *    just their centres). Measured on a real swallowed cluster, genuine
 *    splits sat at 0.10–0.14 average while one person's own halves sat at
 *    0.54+: the centroid alone was too easy to fool.
 */
internal fun planClusterSplit(
    vectors: List<FloatArray>,
    minCluster: Int = 6,
    separation: Float = 0.5f,
    meanLink: Float = 0.3f,
    maxDepth: Int = 6
): List<List<Int>> {
    // Cosine here is a dot product, so the inputs must be unit-length: the
    // planner normalizes rather than trusting every caller to remember.
    val unit = vectors.map { Spherical.normalize(it) }
    fun recurse(idx: List<Int>, depth: Int): List<List<Int>> {
        if (idx.size < minCluster * 2 || depth >= maxDepth) return listOf(idx)
        val (a, b) = splitIndices(unit, idx) ?: return listOf(idx)
        if (a.size < minCluster || b.size < minCluster) return listOf(idx)
        val ca = Spherical.centroid(a.map { unit[it] })
        val cb = Spherical.centroid(b.map { unit[it] })
        val meanCross = Spherical.dot(meanVector(a.map { unit[it] }), meanVector(b.map { unit[it] }))
        if (Spherical.cosine(ca, cb) > separation && meanCross > meanLink) return listOf(idx)
        return recurse(a, depth + 1) + recurse(b, depth + 1)
    }
    return recurse(vectors.indices.toList(), 0)
}

/** The plain average of a set of vectors (not re-normalized: its dot is a mean). */
private fun meanVector(xs: List<FloatArray>): FloatArray {
    val out = FloatArray(xs[0].size)
    for (v in xs) for (i in v.indices) out[i] += v[i]
    for (i in out.indices) out[i] /= xs.size
    return out
}

/** Two-means over indices, seeded by the farthest pair. Null when trivial. */
private fun splitIndices(vectors: List<FloatArray>, idx: List<Int>): Pair<List<Int>, List<Int>>? {
    val first = idx.first()
    // Farthest = smallest cosine, not largest.
    val far = idx.minByOrNull { Spherical.cosine(vectors[first], vectors[it]) } ?: return null
    if (far == first) return null
    var c1 = vectors[first]
    var c2 = vectors[far]
    var lastA: List<Int> = emptyList()
    var lastB: List<Int> = emptyList()
    repeat(8) {
        val a = mutableListOf<Int>()
        val b = mutableListOf<Int>()
        for (i in idx) {
            if (Spherical.cosine(vectors[i], c1) >= Spherical.cosine(vectors[i], c2)) a += i else b += i
        }
        if (a.isEmpty() || b.isEmpty()) return null
        lastA = a
        lastB = b
        c1 = Spherical.centroid(a.map { vectors[it] })
        c2 = Spherical.centroid(b.map { vectors[it] })
    }
    return lastA to lastB
}

/**
 * Detects when a single "person" is actually two people merged, by testing for
 * bimodality among that person's vectors. Self-correcting identity.
 */
@Singleton
class SplitDetector @Inject constructor(private val db: BrainDatabase) {

    suspend fun scanAll(minSeparation: Float = 0.25f): Int {
        val byPerson = db.personDao().assignedVectors()
            .groupBy { it.personId }
            .mapValues { (_, rows) -> rows.mapNotNull { FaceEmbedder.fromBytes(it.vec) } }
        var flagged = 0
        for (p in db.personDao().allPersons()) {
            // A person the user decided about stays decided. Silence is the
            // lesson; the engine has no authority to un-learn it.
            if (p.splitSilenced == true) continue
            val vs = byPerson[p.id].orEmpty()
            val bimodal = Spherical.looksLikeTwoPeople(vs, minSeparation = minSeparation)
            if (bimodal != p.splitSuggested) {
                if (bimodal) db.personDao().setSplitSuggested(p.id) else db.personDao().clearSplitSuggested(p.id)
                if (bimodal) flagged++
            }
        }
        return flagged
    }
}

/**
 * Infers a real name from folder/filename tokens co-occurring with a person.
 * Free signal, and it removes the "Person A" silliness.
 */
@Singleton
class NameSuggester @Inject constructor(private val db: BrainDatabase) {

    private val generic = setOf(
        "video", "videos", "vid", "img", "image", "images", "photo", "photos", "camera",
        "whatsapp", "telegram", "instagram", "tiktok", "snapchat", "download", "downloads",
        "screenrec", "screenrecordings", "screenshot", "screenshots", "movie", "movies",
        "clip", "clips", "media", "dcim", "final", "new", "media", "temp", "cache", "android"
    )

    suspend fun suggest(personId: Int): String? {
        val videos = db.videoDao().personGroup(personId)
        if (videos.size < 2) return null
        val counts = HashMap<String, Int>()
        for (v in videos) {
            // Unicode letters, not a-z: an Arabic filename is a name too, and
            // the old ASCII split silently threw it away.
            val tokens = (v.displayName.substringBeforeLast(".") + " " + v.folderName)
                .lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.length > 2 && it !in generic }
                .filter { !it.all { ch -> ch.isDigit() } }
            for (t in tokens.toSet()) counts[t] = (counts[t] ?: 0) + 1
        }
        val best = counts.entries
            .filter { it.value >= 2 }
            .maxByOrNull { it.value } ?: return null
        return best.key.replaceFirstChar { it.uppercase() }
    }

    suspend fun applyAllSuggestions() {
        for (p in db.personDao().allPersons()) {
            if (p.verified || p.name.isNotBlank()) continue
            val s = suggest(p.id) ?: continue
            db.personDao().suggestName(p.id, s)
        }
    }
}
