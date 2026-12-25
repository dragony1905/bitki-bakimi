package com.dragony.bitkibakimi.remind

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** The daily reminder alarm, plus restart / app update / clock changes: show what is due, set the next alarm. */
class BitkiAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        Thread {
            try {
                BitkiNotifier.createChannels(context)
                BitkiReminders.sync(context, notifyMissed = true)
            } finally {
                pending.finish()
            }
        }.start()
    }
}
