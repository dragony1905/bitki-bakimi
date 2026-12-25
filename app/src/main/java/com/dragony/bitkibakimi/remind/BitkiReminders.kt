package com.dragony.bitkibakimi.remind

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.dragony.bitkibakimi.data.BitkiPrefs
import com.dragony.bitkibakimi.data.BitkiSchedule
import com.dragony.bitkibakimi.data.BitkiStore
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * One daily reminder at the chosen time (default 09:00) that lists the plants to water / feed
 * today. A single inexact alarm (setAndAllowWhileIdle) is kept for the next reminder moment, so
 * no exact-alarm permission is needed; it may arrive a few minutes late.
 */
object BitkiReminders {

    const val ACTION_FIRE = "com.dragony.bitkibakimi.action.REMIND"

    private fun at(date: LocalDate, minute: Int): Long =
        LocalDateTime.of(date, LocalTime.of(minute / 60, minute % 60))
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** The next reminder moment after now (today's time if still ahead and not shown yet, else tomorrow's). */
    fun nextMoment(ctx: Context, now: Long = System.currentTimeMillis()): Long? {
        if (!BitkiPrefs.remindOn(ctx)) return null
        val minute = BitkiPrefs.remindMinute(ctx)
        val today = BitkiSchedule.today()
        val todayAt = at(today, minute)
        val shownToday = BitkiPrefs.lastNotifiedDay(ctx) == today.toEpochDay()
        return if (todayAt > now && !shownToday) todayAt else at(today.plusDays(1), minute)
    }

    /**
     * Shows today's reminder when its time has passed and it was not shown yet (only when
     * [notifyMissed]; otherwise just marks it as handled, e.g. when the app itself is open), then
     * sets the next alarm. Called on app start, from the alarm, after a restart and on clock changes.
     */
    fun sync(ctx: Context, notifyMissed: Boolean = true) {
        val app = ctx.applicationContext
        val today = BitkiSchedule.today()
        val now = System.currentTimeMillis()
        if (BitkiPrefs.remindOn(app) && BitkiPrefs.lastNotifiedDay(app) != today.toEpochDay() &&
            now >= at(today, BitkiPrefs.remindMinute(app))
        ) {
            if (notifyMissed) {
                val tasks = BitkiSchedule.dueNow(app, BitkiStore.all(app).filter { it.remind })
                if (tasks.isNotEmpty()) BitkiNotifier.showDaily(app, tasks)
            }
            BitkiPrefs.setLastNotifiedDay(app, today.toEpochDay())
        }
        schedule(app)
    }

    /** Sets (or clears) the single alarm for the next reminder moment. */
    fun schedule(ctx: Context) {
        val app = ctx.applicationContext
        val am = app.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            app, 1, Intent(app, BitkiAlarmReceiver::class.java).setAction(ACTION_FIRE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val next = nextMoment(app)
        if (next == null) {
            am.cancel(pi)
            return
        }
        try {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
        } catch (e: Exception) {
            am.set(AlarmManager.RTC_WAKEUP, next, pi)
        }
    }

    /** Call after the reminder time or on/off setting changed: lets today's reminder come again at the new time. */
    fun settingsChanged(ctx: Context) {
        val app = ctx.applicationContext
        val today = BitkiSchedule.today()
        if (System.currentTimeMillis() < at(today, BitkiPrefs.remindMinute(app)) &&
            BitkiPrefs.lastNotifiedDay(app) == today.toEpochDay()
        ) BitkiPrefs.setLastNotifiedDay(app, today.minusDays(1).toEpochDay())
        schedule(app)
    }
}
