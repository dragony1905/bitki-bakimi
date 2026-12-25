package com.dragony.bitkibakimi.data

import androidx.annotation.StringRes
import com.dragony.bitkibakimi.R

/** Kinds of care that can be logged. Only WATER and FEED have a schedule. */
enum class BitkiCareType(val key: String, val emoji: String, @StringRes val label: Int, @StringRes val doneLabel: Int, val color: Int) {
    WATER("water", "💧", R.string.bitki_care_water, R.string.bitki_care_water_done, 0xFF0EA5E9.toInt()),
    FEED("feed", "🌱", R.string.bitki_care_feed, R.string.bitki_care_feed_done, 0xFF65A30D.toInt()),
    MIST("mist", "💦", R.string.bitki_care_mist, R.string.bitki_care_mist_done, 0xFF06B6D4.toInt()),
    REPOT("repot", "🪴", R.string.bitki_care_repot, R.string.bitki_care_repot_done, 0xFFB45309.toInt()),
    PRUNE("prune", "✂️", R.string.bitki_care_prune, R.string.bitki_care_prune_done, 0xFF8B5CF6.toInt()),
    ROTATE("rotate", "🔄", R.string.bitki_care_rotate, R.string.bitki_care_rotate_done, 0xFFF59E0B.toInt()),
    NOTE("note", "📝", R.string.bitki_care_note, R.string.bitki_care_note_done, 0xFF64748B.toInt());

    companion object {
        fun of(key: String?): BitkiCareType = values().firstOrNull { it.key == key } ?: NOTE

        /** The kinds offered under "Log other care" (everything but water and feed). */
        val extra: List<BitkiCareType> get() = listOf(MIST, REPOT, PRUNE, ROTATE, NOTE)
    }
}

/** How much light a plant wants (shown as a hint; does not change the schedule). */
enum class BitkiLight(val key: String, val emoji: String, @StringRes val label: Int) {
    LOW("low", "🌥️", R.string.bitki_light_low),
    MEDIUM("medium", "⛅", R.string.bitki_light_medium),
    BRIGHT("bright", "🌤️", R.string.bitki_light_bright),
    DIRECT("direct", "☀️", R.string.bitki_light_direct);

    companion object {
        fun of(key: String?): BitkiLight = values().firstOrNull { it.key == key } ?: MEDIUM
    }
}

/**
 * One logged care event. [prev] is the plant's lastWatered / lastFed value just before this
 * entry was added, so "Undo" can put it back exactly.
 */
data class BitkiCare(
    val id: String,
    val type: BitkiCareType,
    val at: Long,
    val note: String = "",
    val prev: Long = 0L,
)

/**
 * A plant. Intervals are in days, 0 = no schedule for that care. lastWatered / lastFed are
 * epoch millis, 0 = never (then the care is due right away). [presetKey] is a [BitkiPresets] key
 * or "". [photo] is a file name in [BitkiPhotos] or "". [history] is newest first.
 */
data class BitkiPlant(
    val id: String,
    val name: String,
    val species: String = "",
    val presetKey: String = "",
    val room: String = "",
    val photo: String = "",
    val emoji: String = "🪴",
    val waterEvery: Int = 7,
    val feedEvery: Int = 0,
    val lastWatered: Long = 0L,
    val lastFed: Long = 0L,
    val light: BitkiLight = BitkiLight.MEDIUM,
    val remind: Boolean = true,
    val note: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val history: List<BitkiCare> = emptyList(),
) {
    val preset: BitkiPreset? get() = BitkiPresets.of(presetKey)

    /** Interval for a scheduled care type (0 = off, also for unscheduled types). */
    fun every(type: BitkiCareType): Int = when (type) {
        BitkiCareType.WATER -> waterEvery
        BitkiCareType.FEED -> feedEvery
        else -> 0
    }

    /** When this care was last done (millis), 0 = never. */
    fun last(type: BitkiCareType): Long = when (type) {
        BitkiCareType.WATER -> lastWatered
        BitkiCareType.FEED -> lastFed
        else -> history.firstOrNull { it.type == type }?.at ?: 0L
    }
}

/** A ready-made plant: name, typical intervals, light and a care tip (string resources). */
data class BitkiPreset(
    val key: String,
    @StringRes val name: Int,
    val latin: String,
    val emoji: String,
    val waterDays: Int,
    val feedDays: Int,
    val light: BitkiLight,
    @StringRes val tip: Int,
)
