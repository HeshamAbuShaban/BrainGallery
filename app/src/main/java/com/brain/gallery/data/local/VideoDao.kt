package com.brain.gallery.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface VideoDao {
    @Query("SELECT * FROM videos ORDER BY dateAddedSec DESC")
    fun observeAll(): Flow<List<VideoEntity>>

    @Query("SELECT * FROM videos ORDER BY dateAddedSec DESC")
    suspend fun getAllSync(): List<VideoEntity>

    @Query("SELECT * FROM videos WHERE id = :id")
    suspend fun getById(id: Long): VideoEntity?

    @Query("SELECT * FROM videos WHERE id IN (:ids)")
    suspend fun getByIds(ids: List<Long>): List<VideoEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNew(items: List<VideoEntity>)

    /**
     * Attention, tier 3: an honest watch or a favorite lifts the clip's place
     * in the L1b (semantic deepening) queue — the deep pass follows where the
     * viewer actually goes. Numbers come from [AttentionPolicy]; the cap keeps
     * one session from monopolizing the budget. Needs no pending guard: a
     * bumped-but-done clip simply carries a number nobody reads.
     */
    @Query("UPDATE videos SET attention = min(:cap, ifnull(attention, 0) + :bump) WHERE id = :id")
    suspend fun bumpAttention(id: Long, bump: Float, cap: Float)

    @Query("""UPDATE videos SET uri = :uri, displayName = :name, durationMs = :duration,
        sizeBytes = :size, folderName = :folder, width = :w, height = :h, lastSeenScan = :scan
        WHERE id = :id""")
    suspend fun touchMetadata(
        id: Long, uri: String, name: String, duration: Long, size: Long,
        folder: String, w: Int, h: Int, scan: Long
    )

    /** Stamp every id we actually saw this run, in one statement per chunk. */
    @Query("UPDATE videos SET lastSeenScan = :scan WHERE id IN (:ids)")
    suspend fun stampSeen(ids: List<Long>, scan: Long)

    /** Mark-and-sweep: anything not stamped this run is gone from the device. */
    @Query("DELETE FROM videos WHERE lastSeenScan < :scanId")
    suspend fun sweepMissing(scanId: Long)

    @Query("SELECT * FROM videos WHERE brainLevel < 1 ORDER BY dateAddedSec DESC LIMIT :limit")
    suspend fun pendingPerceptual(limit: Int): List<VideoEntity>

    @Query("SELECT * FROM videos WHERE pendingSemantic = 1 ORDER BY priority DESC, dateAddedSec DESC LIMIT :limit")
    suspend fun pendingSemantic(limit: Int): List<VideoEntity>

    @Query("SELECT COUNT(*) FROM videos WHERE brainLevel < 1")
    fun observePerceptualPending(): Flow<Int>

    @Query("SELECT COUNT(*) FROM videos WHERE brainLevel < 1")
    suspend fun perceptualPendingCount(): Int

    @Query("SELECT COUNT(*) FROM videos WHERE pendingSemantic = 1")
    suspend fun semanticPendingCount(): Int

    @Query("SELECT COUNT(*) FROM videos WHERE pendingSemantic = 1")
    fun observeSemanticPending(): Flow<Int>

    @Query("""UPDATE videos SET lastWatchedMs = :now, watchCount = watchCount + 1,
        completionSum = completionSum + :completion, skipCount = skipCount + :skipped
        WHERE id = :id""")
    suspend fun recordWatch(id: Long, now: Long, completion: Float, skipped: Int)

    @Query("UPDATE videos SET isFavorite = :fav WHERE id = :id")
    suspend fun setFavorite(id: Long, fav: Boolean)

    /** Null when the row is gone; the executor treats that as NotFound. */
    @Query("SELECT isFavorite FROM videos WHERE id = :id")
    suspend fun favorite(id: Long): Boolean?

    @Query("DELETE FROM videos WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    /** Wipe everything the brain derived, keep favourites + history (Tier 1). */
    @Query("""UPDATE videos SET category = 'unknown', tags = '', about = '', confidence = 0,
        brainLevel = 0, pendingSemantic = 0, priority = 0, faceCount = 0, smileCount = 0,
        phash = 0, sharpness = 0, personId = -1""")
    suspend fun resetDerived()

    @Query("""UPDATE videos SET category = 'unknown', tags = '', about = '', confidence = 0,
        brainLevel = 0, pendingSemantic = 0, priority = 0, faceCount = 0, smileCount = 0,
        phash = 0, sharpness = 0, personId = -1, watchCount = 0, completionSum = 0,
        skipCount = 0, lastWatchedMs = 0, isFavorite = 0""")
    suspend fun resetEverything()

    @Query("SELECT * FROM videos WHERE personId = :person ORDER BY dateAddedSec DESC")
    suspend fun personGroup(person: Int): List<VideoEntity>

    @Query("SELECT * FROM videos WHERE faceCount > 0 ORDER BY smileCount DESC, faceCount DESC")
    suspend fun people(): List<VideoEntity>

    /** Clips the voice layer actually heard, by prosody tag ("speaking", …). */
    @Query("SELECT * FROM videos WHERE prosodyTags LIKE '%' || :tag || '%' ORDER BY dateAddedSec DESC LIMIT 200")
    suspend fun byVoiceTag(tag: String): List<VideoEntity>

    @Query("UPDATE videos SET personId = :person WHERE id = :id")
    suspend fun setPerson(id: Long, person: Int)

    /**
     * Put clips in a group by hand. An empty [group] hands the decision back to
     * the engine. Deliberately separate from applyPerceptual/applySemantic, which
     * rewrite category on every reindex: a manual placement has to outlive that.
     */
    @Query("UPDATE videos SET manualGroup = :group WHERE id IN (:ids)")
    suspend fun setManualGroup(ids: List<Long>, group: String)

    // ---- optional voice layer ----

    @Query("UPDATE videos SET prosodyTags = :tags, speechRatio = :ratio WHERE id = :id")
    suspend fun applyProsody(id: Long, tags: String, ratio: Float)

    /**
     * Candidates for the audio pass. Gated on the picture so the pass is never
     * run over the whole library: a clip only qualifies if the brain already
     * believes someone is in it and it is not obviously clutter.
     */
    @Query("""
        SELECT * FROM videos
        WHERE prosodyTags = ''
          AND faceCount > 0
          AND junkScore < 0.6
          AND brainLevel >= 1
        ORDER BY (speechRatio = 0) DESC, faceCount DESC, sizeBytes DESC
        LIMIT :limit
    """)
    suspend fun prosodyPending(limit: Int): List<VideoEntity>

    @Query("SELECT COUNT(*) FROM videos WHERE prosodyTags = '' AND faceCount > 0 AND junkScore < 0.6 AND brainLevel >= 1")
    suspend fun prosodyPendingCount(): Int

    @Query("SELECT COUNT(*) FROM videos WHERE prosodyTags != ''")
    suspend fun prosodyDoneCount(): Int

    /**
     * Put a set of clips back in the queue. This is the recalculation path: the
     * brain got a subject wrong, and the answer is to re-derive it rather than
     * to start the whole library again.
     */
    @Query("UPDATE videos SET prosodyTags = '' WHERE id IN (:ids)")
    suspend fun requeueProsody(ids: List<Long>)

    /** Re-queue everything whose voice reading the user did not find useful. */
    @Query("""
        UPDATE videos SET prosodyTags = ''
        WHERE prosodyTags LIKE '%unclear%'
           OR prosodyTags LIKE '%flat delivery%'
           OR (speechRatio > 0.35 AND speechRatio < 0.55)
    """)
    suspend fun requeueUnclear(): Int

    @Query("UPDATE videos SET personId = :to WHERE personId = :from")
    suspend fun mergePersons(from: Int, to: Int)

    @Query("""UPDATE videos SET
        category = :category, tags = :tags, about = :about, confidence = :confidence,
        brainLevel = :level, junkScore = :junk, faceCount = :faces, smileCount = :smiles,
        phash = :phash, sharpness = :sharpness, priority = :priority, pendingSemantic = :pending
        WHERE id = :id""")
    suspend fun applyPerceptual(
        id: Long, category: String, tags: String, about: String, confidence: Float,
        level: Int, junk: Float, faces: Int, smiles: Int, phash: Long,
        sharpness: Float, priority: Float, pending: Boolean
    )

    @Query("""UPDATE videos SET category = :category, tags = :tags, about = :about,
        confidence = :confidence, brainLevel = :level, pendingSemantic = 0
        WHERE id = :id""")
    suspend fun applySemantic(
        id: Long, category: String, tags: String, about: String,
        confidence: Float, level: Int
    )

    @Query("""SELECT * FROM videos WHERE displayName LIKE '%' || :q || '%' OR tags LIKE '%' || :q || '%'
        OR category LIKE '%' || :q || '%' OR folderName LIKE '%' || :q || '%'
        OR transcript LIKE '%' || :q || '%'
        ORDER BY watchCount DESC, dateAddedSec DESC LIMIT 60""")
    suspend fun search(q: String): List<VideoEntity>

    // ---- the words pass (voice layer, one stage past the audio tags) ----

    /**
     * Clips for the transcript. Gated three ways so the recogniser is never
     * a dogpile: the audio pass must have actually heard speech in it, the
     * clip must be short enough to be read wholesale, and — one attempt per
     * clip, ever — it must not have been tried before. Attention orders the
     * queue, as it orders the rest of the scan: what the viewer actually
     * cares about gets its words written down first.
     */
    @Query("""
        SELECT * FROM videos
        WHERE transcriptTried IS NULL
          AND speechRatio >= :minSpeech
          AND durationMs <= :maxMs
        ORDER BY ifnull(attention, 0) DESC, priority DESC, dateAddedSec DESC
        LIMIT :limit
    """)
    suspend fun transcriptPending(limit: Int, minSpeech: Float, maxMs: Long): List<VideoEntity>

    /** One honest write: the shaped words, or empty — and tried either way. */
    @Query("UPDATE videos SET transcript = :transcript, transcriptTried = 1 WHERE id = :id")
    suspend fun setTranscript(id: Long, transcript: String)

    /** Diagnostics: clips whose words actually made it somewhere useful. */
    @Query("SELECT COUNT(*) FROM videos WHERE transcript IS NOT NULL AND transcript != ''")
    suspend fun transcriptDoneCount(): Int
}
