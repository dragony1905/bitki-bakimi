package com.dragony.bitkibakimi.ui

import android.content.Context
import com.dragony.bitkibakimi.R
import com.dragony.bitkibakimi.data.BitkiCareType
import com.dragony.bitkibakimi.data.BitkiPlant
import com.dragony.bitkibakimi.data.BitkiPreset
import com.dragony.bitkibakimi.data.BitkiPrefs
import com.dragony.bitkibakimi.data.BitkiSchedule
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Shared words for plants in the app's language. */
object BitkiText {

    fun locale(ctx: Context): Locale = ctx.resources.configuration.locales[0] ?: Locale.getDefault()

    /** "Pothos" / "Salon sarmaşığı (Pothos)" for a preset. */
    fun presetName(ctx: Context, p: BitkiPreset): String = ctx.getString(p.name)

    /** The species line: what the user typed, else the preset's name, else "". */
    fun species(ctx: Context, plant: BitkiPlant): String =
        plant.species.ifBlank { plant.preset?.let { presetName(ctx, it) } ?: "" }

    /** "Living room · Pothos" (blank parts left out). */
    fun meta(ctx: Context, plant: BitkiPlant): String =
        listOf(plant.room, species(ctx, plant)).filter { it.isNotBlank() }.distinct().joinToString(" · ")

    /** "Every 7 days" / "7 günde bir", or "No schedule" for 0. */
    fun every(ctx: Context, days: Int): String =
        if (days <= 0) ctx.getString(R.string.bitki_no_schedule)
        else ctx.resources.getQuantityString(R.plurals.bitki_every_days, days, days)

    /** "7 days" / "7 gün". */
    fun days(ctx: Context, days: Int): String = ctx.resources.getQuantityString(R.plurals.bitki_days_unit, days, days)

    /** "Today", "Tomorrow", "in 3 days", "2 days late". */
    fun dueIn(ctx: Context, daysLeft: Int): String = when {
        daysLeft < 0 -> ctx.resources.getQuantityString(R.plurals.bitki_days_late, -daysLeft, -daysLeft)
        daysLeft == 0 -> ctx.getString(R.string.bitki_due_today)
        daysLeft == 1 -> ctx.getString(R.string.bitki_due_tomorrow)
        else -> ctx.resources.getQuantityString(R.plurals.bitki_in_days, daysLeft, daysLeft)
    }

    /** Due text for one care of a plant, or "No schedule". */
    fun due(ctx: Context, plant: BitkiPlant, type: BitkiCareType): String {
        val left = BitkiSchedule.daysLeft(ctx, plant, type) ?: return ctx.getString(R.string.bitki_no_schedule)
        return dueIn(ctx, left)
    }

    /** "today", "yesterday", "5 days ago", or "Never" for 0 millis. */
    fun ago(ctx: Context, millis: Long, today: LocalDate = BitkiSchedule.today()): String {
        if (millis <= 0L) return ctx.getString(R.string.bitki_never)
        val d = ChronoUnit.DAYS.between(BitkiSchedule.dayOf(millis), today).toInt()
        return when {
            d <= 0 -> ctx.getString(R.string.bitki_today_word)
            d == 1 -> ctx.getString(R.string.bitki_yesterday_word)
            else -> ctx.resources.getQuantityString(R.plurals.bitki_days_ago, d, d)
        }
    }

    /** "24 Dec" / "24 Ara", with the year when it is not this year. */
    fun shortDate(ctx: Context, date: LocalDate, today: LocalDate = BitkiSchedule.today()): String {
        val pattern = if (date.year == today.year) "d MMM" else "d MMM yyyy"
        return date.format(DateTimeFormatter.ofPattern(pattern, locale(ctx)))
    }

    /** "Wednesday, 24 December" for history headers. */
    fun longDate(ctx: Context, date: LocalDate): String =
        date.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", locale(ctx))).replaceFirstChar { it.titlecase(locale(ctx)) }

    /** "14:05". */
    fun time(millis: Long): String {
        val t = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
        return String.format(Locale.US, "%02d:%02d", t.hour, t.minute)
    }

    /** "07:30" for minutes after midnight. */
    fun clock(minutes: Int): String = String.format(Locale.US, "%02d:%02d", minutes / 60, minutes % 60)

    /** "Pothos: Watered" for the one-tap toast. */
    fun logged(ctx: Context, plant: BitkiPlant, type: BitkiCareType): String =
        ctx.getString(R.string.bitki_care_logged, plant.name, ctx.getString(type.doneLabel))

    /**
     * When seasonal watering is on and changes this plant's interval today: "Winter: watering every
     * 11 days instead of 7". Otherwise null.
     */
    fun seasonNote(ctx: Context, plant: BitkiPlant): String? {
        if (!BitkiPrefs.seasonal(ctx) || plant.waterEvery <= 0) return null
        val eff = BitkiSchedule.effectiveEvery(ctx, plant, BitkiCareType.WATER)
        if (eff == plant.waterEvery) return null
        val res = if (BitkiSchedule.seasonFactor(BitkiSchedule.today()) > 1.0) R.string.bitki_season_winter else R.string.bitki_season_summer
        return ctx.getString(res, eff, plant.waterEvery)
    }

    fun plants(ctx: Context, n: Int): String = ctx.resources.getQuantityString(R.plurals.bitki_plant_count, n, n)
}
