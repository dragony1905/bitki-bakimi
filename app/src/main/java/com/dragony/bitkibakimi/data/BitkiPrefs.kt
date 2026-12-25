package com.dragony.bitkibakimi.data

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import java.util.Locale
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/**
 * Look, language, reminder and watering settings. Stored in "bitki_prefs" (on the phone only).
 */
object BitkiPrefs {

    const val MODE_SYSTEM = "system"
    const val MODE_LIGHT = "light"
    const val MODE_DARK = "dark"
    const val MODE_BLACK = "black"
    const val MODE_WHITE = "white"
    val modes = listOf(MODE_SYSTEM, MODE_LIGHT, MODE_DARK, MODE_BLACK, MODE_WHITE)

    const val ACCENT_LEAF = "leaf"
    const val ACCENT_OCEAN = "ocean"
    const val ACCENT_TEAL = "teal"
    const val ACCENT_LAVENDER = "lavender"
    const val ACCENT_ROSE = "rose"
    const val ACCENT_SUNSET = "sunset"
    val accents = listOf(ACCENT_LEAF, ACCENT_OCEAN, ACCENT_TEAL, ACCENT_LAVENDER, ACCENT_ROSE, ACCENT_SUNSET)
    const val DEFAULT_ACCENT = ACCENT_LEAF

    /** "" = follow the phone, "tr", "en" */
    val languages = listOf("", "tr", "en")

    private const val PREFS = "bitki_prefs"
    private const val K_MODE = "theme_mode"
    private const val K_ACCENT = "accent"
    private const val K_LANG = "language"
    private const val K_REMIND = "remind_on"
    private const val K_REMIND_MIN = "remind_minute"
    private const val K_SEASONAL = "seasonal"
    private const val K_LAST_NOTIFIED = "last_notified_day"
    private const val K_SORT = "sort"
    private const val K_SOON_DAYS = "soon_days"

    /** All-plants list order. */
    const val SORT_NEXT = "next"
    const val SORT_NAME = "name"
    const val SORT_ROOM = "room"
    val sorts = listOf(SORT_NEXT, SORT_NAME, SORT_ROOM)

    /** Default daily reminder time: 09:00. */
    const val DEFAULT_REMIND_MINUTE = 9 * 60

    fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun p(ctx: Context) = prefs(ctx)

    fun themeMode(ctx: Context): String =
        p(ctx).getString(K_MODE, MODE_SYSTEM)?.takeIf { it in modes } ?: MODE_SYSTEM

    fun setThemeMode(ctx: Context, v: String) {
        p(ctx).edit().putString(K_MODE, v).apply()
        applyNightMode(ctx)
    }

    fun accent(ctx: Context): String =
        p(ctx).getString(K_ACCENT, DEFAULT_ACCENT)?.takeIf { it in accents } ?: DEFAULT_ACCENT

    fun setAccent(ctx: Context, v: String) = p(ctx).edit().putString(K_ACCENT, v).apply()

    fun language(ctx: Context): String =
        p(ctx).getString(K_LANG, "")?.takeIf { it in languages } ?: ""

    /** Saves and switches the app's language (the open screens are recreated by AppCompat). */
    fun setLanguage(ctx: Context, v: String) {
        p(ctx).edit().putString(K_LANG, v).apply()
        AppCompatDelegate.setApplicationLocales(
            if (v.isBlank()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(v)
        )
    }

    /** Daily "plants to water today" notification (default on). */
    fun remindOn(ctx: Context): Boolean = p(ctx).getBoolean(K_REMIND, true)
    fun setRemindOn(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean(K_REMIND, v).apply()

    /** Minutes after midnight for the daily reminder (default 09:00). */
    fun remindMinute(ctx: Context): Int = p(ctx).getInt(K_REMIND_MIN, DEFAULT_REMIND_MINUTE).coerceIn(0, 24 * 60 - 1)
    fun setRemindMinute(ctx: Context, v: Int) = p(ctx).edit().putInt(K_REMIND_MIN, v.coerceIn(0, 24 * 60 - 1)).apply()

    /**
     * Seasonal watering (default off): in winter (Dec-Feb) watering intervals are 1.5x longer,
     * in summer (Jun-Aug) 0.75x shorter. Spring and autumn use the plant's own interval.
     */
    fun seasonal(ctx: Context): Boolean = p(ctx).getBoolean(K_SEASONAL, false)
    fun setSeasonal(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean(K_SEASONAL, v).apply()

    /** Epoch day of the last daily reminder shown (so a restart does not show it twice). -1 = never. */
    fun lastNotifiedDay(ctx: Context): Long = p(ctx).getLong(K_LAST_NOTIFIED, -1L)
    fun setLastNotifiedDay(ctx: Context, v: Long) = p(ctx).edit().putLong(K_LAST_NOTIFIED, v).apply()

    /** How many days ahead the "Coming up" part of the Today screen looks (default 3). */
    fun soonDays(ctx: Context): Int = p(ctx).getInt(K_SOON_DAYS, 3).coerceIn(1, 14)
    fun setSoonDays(ctx: Context, v: Int) = p(ctx).edit().putInt(K_SOON_DAYS, v.coerceIn(1, 14)).apply()

    /** All-plants list order. */
    fun sort(ctx: Context): String = p(ctx).getString(K_SORT, SORT_NEXT)?.takeIf { it in sorts } ?: SORT_NEXT
    fun setSort(ctx: Context, v: String) = p(ctx).edit().putString(K_SORT, v).apply()

    /** Changes whenever the look changes, so open screens know to recreate themselves. */
    fun stamp(ctx: Context): String = themeMode(ctx) + "/" + accent(ctx)

    /** Light / dark follows the mode: black counts as dark, white as light. */
    fun applyNightMode(ctx: Context) {
        AppCompatDelegate.setDefaultNightMode(
            when (themeMode(ctx)) {
                MODE_LIGHT, MODE_WHITE -> AppCompatDelegate.MODE_NIGHT_NO
                MODE_DARK, MODE_BLACK -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }

    /** Accent color as a plain int, for places without a theme (notifications). */
    fun accentColor(ctx: Context): Int = when (accent(ctx)) {
        ACCENT_LEAF -> 0xFF16A34A.toInt()
        ACCENT_TEAL -> 0xFF0D9488.toInt()
        ACCENT_OCEAN -> 0xFF2563EB.toInt()
        ACCENT_ROSE -> 0xFFE11D48.toInt()
        ACCENT_SUNSET -> 0xFFEA580C.toInt()
        ACCENT_LAVENDER -> 0xFF7C3AED.toInt()
        else -> 0xFF16A34A.toInt()
    }

    /** [ctx] with the app's chosen language, for text built outside a screen (notifications). */
    fun localized(ctx: Context): Context {
        val lang = language(ctx)
        if (lang.isBlank()) return ctx
        val config = Configuration(ctx.resources.configuration)
        config.setLocale(Locale.forLanguageTag(lang))
        return ctx.createConfigurationContext(config)
    }
}
