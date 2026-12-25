package com.dragony.bitkibakimi.data

import android.content.Context
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** A scheduled care that is due on [due] ([daysLeft] < 0 = late, 0 = today). */
data class BitkiTask(val plant: BitkiPlant, val type: BitkiCareType, val due: LocalDate, val daysLeft: Int) {
    val late: Boolean get() = daysLeft < 0
}

/** Due dates. Everything works in whole days in the phone's time zone. */
object BitkiSchedule {

    fun today(): LocalDate = LocalDate.now()

    fun dayOf(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

    fun startOfDay(date: LocalDate): Long = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Season multiplier for watering: winter (Dec-Feb) 1.5, summer (Jun-Aug) 0.75, else 1. */
    fun seasonFactor(date: LocalDate): Double = when (date.monthValue) {
        12, 1, 2 -> 1.5
        6, 7, 8 -> 0.75
        else -> 1.0
    }

    /**
     * The interval in days actually used for [type] today: the plant's own value, adjusted for the
     * season when the "Seasonal watering" setting is on (water only). 0 = no schedule.
     */
    fun effectiveEvery(ctx: Context, plant: BitkiPlant, type: BitkiCareType, date: LocalDate = today()): Int {
        val base = plant.every(type)
        if (base <= 0) return 0
        if (type != BitkiCareType.WATER || !BitkiPrefs.seasonal(ctx)) return base
        return (base * seasonFactor(date)).roundToInt().coerceAtLeast(1)
    }

    /** Next due day for [type], or null when that care has no schedule. Never done = due today. */
    fun nextDue(ctx: Context, plant: BitkiPlant, type: BitkiCareType, today: LocalDate = today()): LocalDate? {
        val every = effectiveEvery(ctx, plant, type, today)
        if (every <= 0) return null
        val last = plant.last(type)
        if (last <= 0L) return today
        return dayOf(last).plusDays(every.toLong())
    }

    /** Days until the next due day (negative = that many days late), or null when unscheduled. */
    fun daysLeft(ctx: Context, plant: BitkiPlant, type: BitkiCareType, today: LocalDate = today()): Int? {
        val due = nextDue(ctx, plant, type, today) ?: return null
        return ChronoUnit.DAYS.between(today, due).toInt()
    }

    /** 0..1 of the interval that has passed since the last time (1 = due or late). 1 when never done. */
    fun progress(ctx: Context, plant: BitkiPlant, type: BitkiCareType, today: LocalDate = today()): Float {
        val every = effectiveEvery(ctx, plant, type, today)
        if (every <= 0) return 0f
        val last = plant.last(type)
        if (last <= 0L) return 1f
        val passed = ChronoUnit.DAYS.between(dayOf(last), today).toFloat()
        return (passed / every).coerceIn(0f, 1f)
    }

    /** True when [type] was logged today. */
    fun doneToday(plant: BitkiPlant, type: BitkiCareType, today: LocalDate = today()): Boolean {
        val last = plant.last(type)
        return last > 0L && dayOf(last) == today
    }

    /** Every scheduled care of every plant due within [aheadDays] days (late ones included), soonest first. */
    fun tasks(ctx: Context, plants: List<BitkiPlant>, aheadDays: Int = 0, today: LocalDate = today()): List<BitkiTask> {
        val out = ArrayList<BitkiTask>()
        for (p in plants) for (t in listOf(BitkiCareType.WATER, BitkiCareType.FEED)) {
            val due = nextDue(ctx, p, t, today) ?: continue
            val left = ChronoUnit.DAYS.between(today, due).toInt()
            if (left <= aheadDays) out += BitkiTask(p, t, due, left)
        }
        return out.sortedWith(compareBy<BitkiTask>({ it.daysLeft }, { it.type.ordinal }, { it.plant.name.lowercase() }))
    }

    /** Due today or late. */
    fun dueNow(ctx: Context, plants: List<BitkiPlant>, today: LocalDate = today()): List<BitkiTask> =
        tasks(ctx, plants, 0, today)

    /** Due from tomorrow up to [aheadDays] days. */
    fun comingUp(ctx: Context, plants: List<BitkiPlant>, aheadDays: Int, today: LocalDate = today()): List<BitkiTask> =
        tasks(ctx, plants, aheadDays, today).filter { it.daysLeft > 0 }

    /** Cares logged today across all plants (for the "done today" count / ring). */
    fun doneTodayCount(plants: List<BitkiPlant>, today: LocalDate = today()): Int =
        plants.sumOf { p -> listOf(BitkiCareType.WATER, BitkiCareType.FEED).count { p.every(it) > 0 && doneToday(p, it, today) } }

    /** The soonest due day across water and feed for sorting (unscheduled plants last). */
    fun soonest(ctx: Context, plant: BitkiPlant, today: LocalDate = today()): Int =
        listOfNotNull(daysLeft(ctx, plant, BitkiCareType.WATER, today), daysLeft(ctx, plant, BitkiCareType.FEED, today))
            .minOrNull() ?: Int.MAX_VALUE
}
