package com.dragony.bitkibakimi

import android.app.Application
import com.dragony.bitkibakimi.data.BitkiPrefs
import com.dragony.bitkibakimi.data.BitkiStore
import com.dragony.bitkibakimi.remind.BitkiNotifier
import com.dragony.bitkibakimi.remind.BitkiReminders

/** Startup: light/dark mode, the reminder channel, then catch up on the daily reminder and set the next alarm. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        BitkiPrefs.applyNightMode(this)
        BitkiNotifier.createChannels(this)
        // A care logged in the app clears the notification once nothing is due any more.
        BitkiStore.onChanged = { ctx -> BitkiNotifier.cancelIfNothingDue(ctx) }
        Thread { BitkiReminders.sync(this, notifyMissed = false) }.start()
    }
}
