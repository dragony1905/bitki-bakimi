package com.dragony.bitkibakimi.remind

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dragony.bitkibakimi.data.BitkiPrefs
import com.dragony.bitkibakimi.data.BitkiSchedule
import com.dragony.bitkibakimi.data.BitkiStore

/** "Mark all done" on the daily notification: logs every care that is due now, then clears the notification. */
class BitkiActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ALL_DONE) return
        val pending = goAsync()
        Thread {
            try {
                val app = context.applicationContext
                val tasks = BitkiSchedule.dueNow(app, BitkiStore.all(app).filter { it.remind })
                tasks.forEach { BitkiStore.logCare(app, it.plant.id, it.type) }
                BitkiNotifier.cancel(app)
                BitkiPrefs.setLastNotifiedDay(app, BitkiSchedule.today().toEpochDay())
            } finally {
                pending.finish()
            }
        }.start()
    }

    companion object {
        const val ACTION_ALL_DONE = "com.dragony.bitkibakimi.action.ALL_DONE"
    }
}
