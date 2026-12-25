package com.dragony.bitkibakimi.remind

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dragony.bitkibakimi.R
import com.dragony.bitkibakimi.data.BitkiCareType
import com.dragony.bitkibakimi.data.BitkiPrefs
import com.dragony.bitkibakimi.data.BitkiSchedule
import com.dragony.bitkibakimi.data.BitkiStore
import com.dragony.bitkibakimi.data.BitkiTask
import com.dragony.bitkibakimi.ui.MainActivity

/** The daily "3 plants need you today" notification, with a "Mark all done" action. */
object BitkiNotifier {

    const val CHANNEL = "bitki_reminders"
    private const val ID = 4201

    fun createChannels(base: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val ctx = BitkiPrefs.localized(base)
        val nm = base.getSystemService(NotificationManager::class.java) ?: return
        val ch = NotificationChannel(
            CHANNEL, ctx.getString(R.string.bitki_channel), NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = ctx.getString(R.string.bitki_channel_desc) }
        nm.createNotificationChannel(ch)
    }

    /** True when Android 13+ still needs the notification permission to be asked. */
    fun needsPermission(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED

    fun canPost(ctx: Context): Boolean {
        if (needsPermission(ctx)) return false
        return NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    }

    private fun line(ctx: Context, t: BitkiTask): String {
        val what = ctx.getString(if (t.type == BitkiCareType.FEED) R.string.bitki_notif_feed else R.string.bitki_notif_water)
        val late = if (t.daysLeft < 0) " · " + ctx.resources.getQuantityString(R.plurals.bitki_days_late, -t.daysLeft, -t.daysLeft) else ""
        return t.type.emoji + " " + t.plant.name + " · " + what + late
    }

    fun showDaily(base: Context, tasks: List<BitkiTask>) {
        if (tasks.isEmpty() || !canPost(base)) return
        val ctx = BitkiPrefs.localized(base)
        val plants = tasks.map { it.plant.id }.distinct().size
        val title = ctx.resources.getQuantityString(R.plurals.bitki_notif_title, plants, plants)
        val names = tasks.map { it.plant.name }.distinct()
        val text = names.take(4).joinToString(", ") + if (names.size > 4) " +" + (names.size - 4) else ""
        val inbox = NotificationCompat.InboxStyle().setBigContentTitle(title)
        tasks.take(7).forEach { inbox.addLine(line(ctx, it)) }
        if (tasks.size > 7) inbox.setSummaryText("+" + (tasks.size - 7))

        val open = PendingIntent.getActivity(
            base, 0,
            Intent(base, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val done = PendingIntent.getBroadcast(
            base, 2,
            Intent(base, BitkiActionReceiver::class.java).setAction(BitkiActionReceiver.ACTION_ALL_DONE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(base, CHANNEL)
            .setSmallIcon(R.drawable.bitki_ic_stat)
            .setColor(BitkiPrefs.accentColor(base))
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(inbox)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, ctx.getString(R.string.bitki_notif_all_done), done)
            .build()
        try {
            NotificationManagerCompat.from(base).notify(ID, n)
        } catch (se: SecurityException) {
            // permission was taken away in the meantime
        }
    }

    fun cancel(ctx: Context) {
        NotificationManagerCompat.from(ctx).cancel(ID)
    }

    /** After a care was logged in the app: drop the notification when nothing is due any more. */
    fun cancelIfNothingDue(ctx: Context) {
        if (BitkiSchedule.dueNow(ctx, BitkiStore.all(ctx).filter { it.remind }).isEmpty()) cancel(ctx)
    }

    /** A sample of today's notification from Settings. Returns false when notifications are off. */
    fun showTest(base: Context): Boolean {
        if (!canPost(base)) return false
        val plants = BitkiStore.all(base)
        var tasks = BitkiSchedule.dueNow(base, plants)
        if (tasks.isEmpty()) tasks = BitkiSchedule.tasks(base, plants, 365).take(3)
        if (tasks.isEmpty()) {
            val ctx = BitkiPrefs.localized(base)
            val n = NotificationCompat.Builder(base, CHANNEL)
                .setSmallIcon(R.drawable.bitki_ic_stat)
                .setColor(BitkiPrefs.accentColor(base))
                .setContentTitle(ctx.getString(R.string.app_name))
                .setContentText(ctx.getString(R.string.bitki_notif_test))
                .setAutoCancel(true)
                .build()
            try { NotificationManagerCompat.from(base).notify(ID, n) } catch (se: SecurityException) { return false }
            return true
        }
        showDaily(base, tasks)
        return true
    }
}
