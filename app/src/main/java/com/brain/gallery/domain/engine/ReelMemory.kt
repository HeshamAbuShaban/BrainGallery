package com.brain.gallery.domain.engine

import org.json.JSONObject

/**
 * What the reel remembers between launches.
 *
 * [servedAt] maps a video id to the last moment it was served, in epoch ms.
 * It is the difference between "this session hasn't shown it yet" and "this
 * hasn't been shown in weeks" — without it, every app start reopened with the
 * same top-scored clips and the reel felt stuck even when it wasn't.
 *
 * Stored as one JSON blob in app_kv, like the taste notebook: the settings are
 * the user's hand, this is the reel's own memory.
 */
data class ReelMemory(val servedAt: Map<Long, Long> = emptyMap()) {

    fun json(): String = JSONObject().apply {
        servedAt.forEach { (id, at) -> put(id.toString(), at) }
    }.toString()

    /**
     * A clip served inside [windowMs] is left out entirely; older ones stay
     * in memory but only cost score through fatigue. Entries past [keepMs]
     * are forgotten, so the blob cannot grow forever.
     */
    fun freshExcludes(nowMs: Long, windowMs: Long = FRESH_WINDOW_MS): Set<Long> =
        servedAt.filterValues { nowMs - it in 0 until windowMs }.keys

    fun recorded(ids: Collection<Long>, nowMs: Long): ReelMemory =
        ReelMemory(
            (servedAt.filterValues { nowMs - it <= KEEP_MS } + ids.associateWith { nowMs })
        )

    companion object {
        /** Nothing served in the last six hours opens a session again. */
        const val FRESH_WINDOW_MS = 6 * 60 * 60 * 1000L
        /** A month of impressions is plenty for a fatigue curve. */
        const val KEEP_MS = 30L * 24 * 60 * 60 * 1000

        fun parse(raw: String?): ReelMemory {
            if (raw.isNullOrBlank()) return ReelMemory()
            return runCatching {
                val o = JSONObject(raw)
                val map = HashMap<Long, Long>()
                o.keys().forEach { k ->
                    val id = k.toLongOrNull() ?: return@forEach
                    map[id] = o.optLong(k, 0L)
                }
                ReelMemory(map)
            }.getOrDefault(ReelMemory())
        }
    }
}
