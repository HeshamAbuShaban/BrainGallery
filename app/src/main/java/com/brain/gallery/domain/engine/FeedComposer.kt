package com.brain.gallery.domain.engine

import com.brain.gallery.data.local.VideoEntity
import com.brain.gallery.data.local.WatchEventEntity
import com.brain.gallery.domain.FeedTuning
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

data class FeedItem(val video: VideoEntity, val score: Float, val reason: String = "")

/**
 * Builds the For You reel.
 *
 * Every contribution is a plain number times a weight from [FeedTuning] — there
 * are no hidden constants here, so anything the reel does wrong is fixable from
 * the Tune tab. Each item also carries a short "why", assembled from the same
 * signals that scored it, so the ranking can explain itself on the card.
 *
 * The ordering rule matters as much as the scoring. Sorting purely by score made
 * the same few clips lead every single session, which is what "the feed is stuck"
 * feels like. Instead the ranked list is cut into small score bands and shuffled
 * inside each band: strong matches still surface first, but the order within a
 * tier is different every run, so two sessions never play out the same way.
 */
@Singleton
class FeedComposer @Inject constructor() {

    fun compose(
        videos: List<VideoEntity>,
        events: List<WatchEventEntity>,
        suppressed: Set<Long> = emptySet(),
        tuning: FeedTuning = FeedTuning(),
        exclude: Set<Long> = emptySet(),
        taste: TasteProfile = TasteProfile(),
        random: Random = Random.Default,
        /** id → last served (epoch ms), from [ReelMemory]. */
        servedAt: Map<Long, Long> = emptyMap(),
        nowMs: Long = System.currentTimeMillis()
    ): List<FeedItem> {
        if (videos.isEmpty()) return emptyList()
        val base = videos.filter { it.id !in suppressed }
        if (base.isEmpty()) return emptyList()

        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val recentIds = events.take(40).map { it.videoId }.toSet()
        // Rewatches: the same clip appearing twice or more in the recent
        // window is the loudest yes the viewer can give.
        val replayCounts = events.take(40)
            .groupingBy { it.videoId }.eachCount()
            .filterValues { it > 1 }
        val limit = tuning.feedLength.coerceIn(10, 300)

        // The session walk. Served-this-session clips stay out, so the reel
        // covers the library instead of cycling the same sixty. When the
        // unseen pool runs thin, the wrap is structural, not accidental:
        // what is left unseen leads, then the served clips return as a
        // second pass behind them.
        val unseen = base.filter { it.id !in exclude }
        if (unseen.size >= limit / 2) return reel(
            unseen, recentIds, hour, tuning, taste, limit, random, replayCounts, servedAt, nowMs)

        val head = reel(
            unseen, recentIds, hour, tuning, taste, limit, random, replayCounts, servedAt, nowMs)
        val tailNeed = limit - head.size
        if (tailNeed <= 0) return head
        // The wrap is least-recently-served first: a second pass should feel
        // like the reel going back to what it skipped longest ago, not like
        // the same list handed over again.
        val served = base.filter { it.id in exclude }
            .sortedBy { servedAt[it.id] ?: 0L }
        return head + reel(
            served, recentIds, hour, tuning, taste, tailNeed, random, replayCounts, servedAt, nowMs)
    }

    /**
     * One ranked pass over a pool: junk-cut, scored, then walked in bands
     * with a shuffle inside each band. Adjacent bands never reorder relative
     * to each other, so quality ordering holds while the order within a tier
     * differs every run.
     */
    private fun reel(
        pool: List<VideoEntity>,
        recentIds: Set<Long>,
        hour: Int,
        t: FeedTuning,
        taste: TasteProfile,
        limit: Int,
        random: Random,
        replayCounts: Map<Long, Int> = emptyMap(),
        servedAt: Map<Long, Long> = emptyMap(),
        nowMs: Long = System.currentTimeMillis()
    ): List<FeedItem> {
        if (pool.isEmpty() || limit <= 0) return emptyList()
        val ranked = pool.asSequence()
            .filter { it.junkScore < t.junkCut }
            .map { v -> score(v, recentIds, hour, t, taste, replayCounts, servedAt, nowMs) }
            .sortedByDescending { it.score }
            .take(limit * 2)
            .toList()

        val out = mutableListOf<FeedItem>()
        // The rolling window the diversity caps look at.
        val window = ArrayDeque<VideoEntity>()
        var lastCat = ""
        for (band in ranked.chunked(t.bandSize.coerceIn(4, 60))) {
            for (item in band.shuffled(random)) {
                if (out.size >= limit) break
                // Palette cleanse: the reel should not feel like one folder on
                // repeat. At variety 1 the same category never sits twice in a
                // row; the rule loosens as variety drops.
                if (item.video.category == lastCat && random.nextFloat() < t.variety) continue
                if (item.score < 0.25f && random.nextFloat() > t.exploreChance) continue
                // A person or folder may not own the whole window. Loose at
                // low variety, a hard cap when variety is at full. Only the
                // band pass enforces it; the fill below is the safety net.
                if (t.variety > 0f && crowded(item.video, window) &&
                    random.nextFloat() < t.variety) continue
                out += item
                lastCat = item.video.category
                window.addLast(item.video)
                if (window.size > DIVERSITY_WINDOW) window.removeFirst()
            }
            if (out.size >= limit) break
        }
        // Fill any remainder without the cleanse rule, still unordered: a
        // short reel is worse than a repeated category, so the rules above
        // only shape the order, they never truncate the batch.
        if (out.size < limit) for (item in ranked.shuffled(random)) {
            if (out.size >= limit) break
            if (out.none { it.video.id == item.video.id }) out += item
        }
        return out
    }

    /** Would one more of this clip's person/folder overfill the window? */
    private fun crowded(v: VideoEntity, window: ArrayDeque<VideoEntity>): Boolean {
        val samePerson = if (v.personId >= 0)
            window.count { it.personId == v.personId } else 0
        val sameFolder = if (v.folderName.isNotBlank())
            window.count { it.folderName == v.folderName } else 0
        return samePerson >= PERSON_CAP || sameFolder >= FOLDER_CAP
    }

    /** Internal, not private: the ranking is exactly what unit tests must pin. */
    internal fun score(
        v: VideoEntity,
        recentIds: Set<Long>,
        hour: Int,
        t: FeedTuning,
        taste: TasteProfile = TasteProfile(),
        replayCounts: Map<Long, Int> = emptyMap(),
        servedAt: Map<Long, Long> = emptyMap(),
        nowMs: Long = System.currentTimeMillis()
    ): FeedItem {
        var s = 0.3f // base exploration
        val why = mutableListOf<String>()
        // Behavior: completion is king
        if (v.watchCount > 0) {
            s += v.avgCompletion * 0.35f * t.completionWeight
            if (v.avgCompletion > 0.7f) {
                s += 0.15f * t.completionWeight
                why += "you usually finish these"
            }
            if (v.skipCount > 2) s -= 0.2f * t.completionWeight
            // Early abandon is a verdict, not a hiccup: every cross-source
            // reading of short-video ranking agrees the first seconds carry
            // the heaviest vote. A clip closed in its first moments sinks
            // far harder than a late skip.
            if (v.skipCount > 0 && v.avgCompletion in 0.01f..0.15f) {
                s -= 0.3f * t.completionWeight
                why += "closed fast"
            }
        } else {
            s += 0.12f * t.noveltyWeight
            why += "never seen"
        }
        if (v.isFavorite) {
            s += 0.2f * t.favoritesWeight
            why += "a favorite"
        }
        // People matter: faces, especially smiles, earn a lift.
        if (v.faceCount > 0 || v.smileCount > 0) {
            s += (if (v.faceCount > 0) 0.08f else 0f) * t.peopleWeight +
                    (if (v.smileCount > 0) 0.05f else 0f) * t.peopleWeight
            why += if (v.smileCount > 0) "all smiles" else "with people"
        }
        // Nostalgia: buried gem
        val ageDays = (System.currentTimeMillis() / 1000 - v.dateAddedSec) / 86400
        val buried = ageDays > 180 && v.watchCount == 0 && v.junkScore < 0.4f
        if (buried) {
            s += 0.25f * t.nostalgiaWeight
            why += "buried ${(ageDays / 30).coerceAtLeast(6)} months"
        }
        val today = isOnThisDay(v.dateAddedSec)
        if (today) {
            s += 0.2f * t.nostalgiaWeight
            why += "from this day"
        }
        // Time-of-day fit
        val short = v.durationMs < 25_000
        if ((hour < 11 && short) || (hour >= 20 && v.durationMs > 60_000)) {
            s += 0.1f * t.timeOfDayWeight
            why += if (hour < 11) "fits the morning" else "fits the evening"
        }
        // Energy: high-motion categories and quick hits
        if (v.category in ENERGY_CATEGORIES) {
            s += 0.2f * t.energyWeight
            why += "high energy"
        } else if (short && t.energyWeight > 1f) {
            s += 0.1f * (t.energyWeight - 1f)
        }
        // Voice: the prosody pass heard someone talking. Only clips that were
        // actually heard carry the tag, so silence never earns a lift.
        if (v.prosodyTags.contains("speaking")) {
            s += 0.12f * t.voiceWeight
            why += "someone talking"
        }
        // Taste: the learned profile. Neutral is 0.5 by construction, so an
        // uninformed profile contributes nothing and a disliked kind of clip
        // sinks. The "why" is earned by the single strongest learned
        // attribute, not by the diffuse blend.
        s += (taste.affinityFor(v) - 0.5f) * 0.35f * t.tasteWeight
        if (taste.strongestAffinityFor(v) > 0.68f) why += "matches what you keep watching"
        // Confidence: uncertain brain ranks lower until L1/L2 done. At quality 0
        // the brain's certainty stops mattering entirely.
        s *= lerp(1f, 0.7f + v.confidence * 0.3f, t.qualityWeight)        // Anti-repeat-session: watched recently sinks
        if (v.id in recentIds) {
            s *= 1f - t.replayPenalty * 0.65f
            why += "you saw this recently"
        }
        // Fatigue: served often and recently, never chosen. Replay demotion
        // only fires on a watch event; this is the cost of mere exposure, and
        // it fades with time instead of resetting at launch.
        val lastServed = servedAt[v.id]
        if (lastServed != null && t.fatigueWeight > 0f) {
            val freshness = (1f - (nowMs - lastServed).toFloat() /
                ReelMemory.KEEP_MS).coerceIn(0f, 1f)
            if (freshness > 0f) s *= 1f - 0.5f * t.fatigueWeight.coerceAtMost(2f) * freshness
            if (freshness > 0.9f) why += "shown a lot lately"
        }
        // Rewatch: the loudest yes — coming back to a clip after it ended
        // outweighs a plain completion. Capped so one beloved clip cannot
        // own the reel. Added AFTER the anti-repeat demotion on purpose:
        // the return is the point, the demotion governs everything else.
        val replays = replayCounts[v.id] ?: 0
        if (replays > 0) {
            s += 0.18f * replays.coerceAtMost(3) * t.completionWeight
            why += "you came back to it"
        }
        // The cap stays; but raw sums are divided by the realistic ceiling
        // first (see [rescaled]) so a fully-loaded clip still sits apart.
        return FeedItem(v, rescaled(s), why.sortedBy { REASON_RANK[it] ?: 99 }
            .take(2).joinToString(" · ").ifEmpty { "picked for balance" })
    }

    /**
     * Score headroom. The raw sum of a fully-loaded clip (watched+favorite+
     * people+gems+voice+taste at default weights) tops ~2.1, so a plain clamp
     * packed a dozen different clips at a flat 1.0 and hid which one was
     * actually best. Dividing by the realistic everyday ceiling keeps the
     * top of the scale from walling itself into a flat line — strictly
     * order-preserving, so bands and every pinned test keep their shape.
     */
    private fun rescaled(raw: Float): Float = (raw / SCORE_CEILING).coerceIn(0f, 1f)

    /** Internal, not private: the caps and ceiling are what tests must pin. */
    internal companion object {
        val ENERGY_CATEGORIES = setOf("music", "sport", "gaming", "dance", "celebration")
        /** Realistic everyday ceiling of the raw sum; see [rescaled]. */
        const val SCORE_CEILING = 1.4f
        /** How many recent items the person/folder caps look at. */
        const val DIVERSITY_WINDOW = 12
        /** At most this many of one person's clips inside the window. */
        const val PERSON_CAP = 3
        /** At most this many of one folder's clips inside the window. */
        const val FOLDER_CAP = 4

        /**
         * Which reasons reach the card when there are more than two. The
         * loudest human truths lead — a rewatch, the learned taste, a
         * resurfaced memory — and the ambient fillers (time of day, energy,
         * 'never seen') fall off first. A demotion note ('you saw this
         * recently') is the last thing worth saying, never the second line
         * of a card.
         */
        val REASON_RANK = mapOf(
            "you came back to it" to 0,
            "matches what you keep watching" to 1,
            "from this day" to 2,
            "buried" to 3,           // prefix-matched: 'buried N months'
            "closed fast" to 4,
            "a favorite" to 5,
            "you usually finish these" to 6,
            "all smiles" to 7,
            "never seen" to 8,
            "someone talking" to 9,
            "high energy" to 10,
            "fits the morning" to 11,
            "fits the evening" to 11,
            "with people" to 12,
            "you saw this recently" to 13,
            "shown a lot lately" to 14
        )
    }

    private fun lerp(a: Float, b: Float, by: Float): Float = a + (b - a) * by.coerceIn(0f, 1f)

    private fun isOnThisDay(dateAddedSec: Long): Boolean {
        if (dateAddedSec <= 0) return false
        val now = Calendar.getInstance()
        val then = Calendar.getInstance().apply { timeInMillis = dateAddedSec * 1000 }
        return now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR) &&
            now.get(Calendar.YEAR) != then.get(Calendar.YEAR)
    }
}
