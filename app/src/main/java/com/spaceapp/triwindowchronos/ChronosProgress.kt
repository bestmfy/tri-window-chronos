package com.spaceapp.triwindowchronos

import android.content.Context

/**
 * Persisted player progress: collected/assembled rooms, current level, and mute state.
 */
data class ProgressSnapshot(
    val collected: Set<RelayLevel> = emptySet(),
    val assembled: Set<RelayLevel> = emptySet(),
    val currentLevel: RelayLevel = RelayLevel.ORCHARD,
    val audioMuted: Boolean = false,
    val bestTimesMs: Map<RelayLevel, Long> = emptyMap(),
    val controlsSeen: Boolean = false,
    val guideVisible: Boolean = true,
    val openingSeen: Boolean = false,
)

/**
 * Storage abstraction for [ProgressSnapshot].
 */
internal interface ProgressStore {
    fun load(): ProgressSnapshot
    fun save(snapshot: ProgressSnapshot)
}

/**
 * Pure-Kotlin text codec for [ProgressSnapshot].
 *
 * Older snapshots omit the optional guide setting, which defaults to visible.
 * Decoding never throws and falls back to field defaults on malformed input.
 */
internal object ProgressCodec {
    private const val KEY_COLLECTED: String = "collected"
    private const val KEY_ASSEMBLED: String = "assembled"
    private const val KEY_LEVEL: String = "level"
    private const val KEY_MUTED: String = "muted"
    private const val KEY_BEST: String = "best"
    private const val KEY_CONTROLS: String = "controls"
    private const val KEY_GUIDE: String = "guide"
    private const val KEY_OPENING = "opening"
    private const val MAX_BEST_MS: Long = 86_400_000L

    fun encode(snapshot: ProgressSnapshot): String {
        val collectedText: String = snapshot.collected
            .map { it.ordinal }
            .sorted()
            .joinToString(",")
        val assembledText: String = snapshot.assembled
            .map { it.ordinal }
            .sorted()
            .joinToString(",")
        val bestText: String = snapshot.bestTimesMs.entries
            .sortedBy { it.key.ordinal }
            .joinToString(",") { "${it.key.ordinal}:${it.value}" }
        return listOf(
            "$KEY_COLLECTED=$collectedText",
            "$KEY_ASSEMBLED=$assembledText",
            "$KEY_LEVEL=${snapshot.currentLevel.ordinal}",
            "$KEY_MUTED=${snapshot.audioMuted}",
            "$KEY_BEST=$bestText",
            "$KEY_CONTROLS=${snapshot.controlsSeen}",
        ).joinToString("\n") +
            (if (snapshot.guideVisible) "" else "\n$KEY_GUIDE=false") +
            (if (snapshot.openingSeen) "\n$KEY_OPENING=true" else "")
    }

    fun decode(text: String?): ProgressSnapshot {
        if (text.isNullOrBlank()) {
            return ProgressSnapshot()
        }
        return try {
            val fields: MutableMap<String, String> = mutableMapOf()
            for (rawLine in text.split('\n')) {
                val line: String = rawLine.trim()
                if (line.isEmpty()) {
                    continue
                }
                val separator: Int = line.indexOf('=')
                if (separator <= 0) {
                    continue
                }
                val key: String = line.substring(0, separator).trim()
                val value: String = line.substring(separator + 1).trim()
                fields[key] = value
            }

            val collected = parseLevels(fields[KEY_COLLECTED]).filterTo(mutableSetOf()) { it.isMainRoom }
            val rawAssembled: Set<RelayLevel> = parseLevels(fields[KEY_ASSEMBLED])
            val assembled: Set<RelayLevel> = rawAssembled.filterTo(mutableSetOf()) { it in collected }
            val currentLevel: RelayLevel = parseLevel(fields[KEY_LEVEL])
            val audioMuted: Boolean = fields[KEY_MUTED]?.equals("true", ignoreCase = true) == true
            val bestTimesMs: Map<RelayLevel, Long> = parseBestTimes(fields[KEY_BEST])
            val controlsSeen: Boolean = fields[KEY_CONTROLS]?.equals("true", ignoreCase = true) == true

            ProgressSnapshot(
                collected = collected,
                assembled = assembled,
                currentLevel = currentLevel,
                audioMuted = audioMuted,
                bestTimesMs = bestTimesMs,
                controlsSeen = controlsSeen,
                guideVisible = !fields[KEY_GUIDE].equals("false", ignoreCase = true),
                openingSeen = fields[KEY_OPENING].equals("true",ignoreCase=true),
            )
        } catch (_: Exception) {
            ProgressSnapshot()
        }
    }

    private fun parseLevels(raw: String?): Set<RelayLevel> {
        if (raw.isNullOrBlank()) {
            return emptySet()
        }
        val result: MutableSet<RelayLevel> = mutableSetOf()
        for (token in raw.split(',')) {
            val trimmed: String = token.trim()
            if (trimmed.isEmpty()) {
                continue
            }
            val ordinal: Int = trimmed.toIntOrNull() ?: continue
            val level: RelayLevel = RelayLevel.entries.getOrNull(ordinal) ?: continue
            result.add(level)
        }
        return result
    }

    private fun parseBestTimes(raw: String?): Map<RelayLevel, Long> {
        if (raw.isNullOrBlank()) {
            return emptyMap()
        }
        val result: MutableMap<RelayLevel, Long> = mutableMapOf()
        for (token in raw.split(',')) {
            val parts: List<String> = token.trim().split(':')
            if (parts.size != 2) {
                continue
            }
            val ordinal: Int = parts[0].trim().toIntOrNull() ?: continue
            val level: RelayLevel = RelayLevel.entries.getOrNull(ordinal) ?: continue
            val ms: Long = parts[1].trim().toLongOrNull() ?: continue
            if (ms < 0L || ms > MAX_BEST_MS) {
                continue
            }
            result[level] = ms
        }
        return result
    }

    private fun parseLevel(raw: String?): RelayLevel {
        if (raw.isNullOrBlank()) {
            return RelayLevel.ORCHARD
        }
        val ordinal: Int = raw.trim().toIntOrNull() ?: return RelayLevel.ORCHARD
        return RelayLevel.entries.getOrNull(ordinal) ?: RelayLevel.ORCHARD
    }
}

/**
 * Volatile in-memory store, useful for tests and previews.
 */
internal class InMemoryProgressStore(
    initial: ProgressSnapshot = ProgressSnapshot(),
) : ProgressStore {
    @Volatile
    private var snapshot: ProgressSnapshot = initial

    override fun load(): ProgressSnapshot = snapshot

    override fun save(snapshot: ProgressSnapshot) {
        this.snapshot = snapshot
    }
}

/**
 * Keep the previous build's snapshot intact for rollback. A save in this build
 * always takes precedence, including a deliberate full reset.
 */
internal class SharedPreferencesProgressStore(context: Context) : ProgressStore {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(): ProgressSnapshot {
        return try {
            readProgress(prefs.getString(KEY_SNAPSHOT, null), prefs.getString("snapshot_four_seasons", null) ?: prefs.getString("snapshot", null))
        } catch (_: Exception) {
            ProgressSnapshot()
        }
    }

    override fun save(snapshot: ProgressSnapshot) {
        try {
            val text: String = ProgressCodec.encode(snapshot)
            prefs.edit().putString(KEY_SNAPSHOT, text).apply()
        } catch (_: Exception) {
            // Persistence failures must never crash gameplay.
        }
    }

    private companion object {
        const val PREFS_NAME: String = "chronos_progress"
        const val KEY_SNAPSHOT: String = "snapshot_winter_homecoming"
    }
}

internal fun readProgress(current: String?, legacy: String?): ProgressSnapshot =
    if (current != null) ProgressCodec.decode(current)
    else ProgressSnapshot(audioMuted = ProgressCodec.decode(legacy).audioMuted)
