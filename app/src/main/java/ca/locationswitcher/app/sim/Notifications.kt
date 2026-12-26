package ca.locationswitcher.app.sim

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import ca.locationswitcher.app.MainActivity
import ca.locationswitcher.app.R
import ca.locationswitcher.app.SwitcherApp
import ca.locationswitcher.app.data.Target

object Notifications {
    const val ONGOING_ID = 1
    private const val ALERT_ID = 2
    private const val ONGOING = "simulation"
    private const val ALERTS = "alerts"

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(ONGOING, "Active simulation", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shown the whole time a simulation is running or paused"
        })
        manager.createNotificationChannel(NotificationChannel(ALERTS, "Simulation stopped", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Tells you when Android or a restart ended a simulation"
        })
    }

    fun ongoing(context: Context, target: Target?, paused: Boolean, locationOn: Boolean): Notification {
        val name = target?.name ?: "a location"
        return Notification.Builder(context, ONGOING)
            .setSmallIcon(R.drawable.ic_mark)
            .setContentTitle(if (paused) "Paused: $name" else "Simulating $name")
            .setContentText(
                when {
                    paused -> "Apps see your real location"
                    !locationOn -> "Location is off on this phone, so apps get nothing"
                    else -> target?.point?.format()
                }
            )
            .setContentIntent(openApp(context))
            // Android 14 lets people swipe ongoing notifications away. This puts it back while a simulation is active.
            .setDeleteIntent(service(context, SimulationService.SHOW))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(
                if (paused) action(context, R.drawable.ic_mark, "Resume", service(context, SimulationService.START))
                else action(context, R.drawable.ic_pause, "Pause", service(context, SimulationService.PAUSE))
            )
            .addAction(action(context, R.drawable.ic_stop, "Stop", service(context, SimulationService.STOP)))
            .build()
    }

    /** Asks before anything starts again. Resume needs the phone to be unlocked. */
    fun offerResume(app: SwitcherApp, reason: String) {
        val ready = app.engine.isSelectedMockApp()
        val target = app.settings.target.value ?: return
        val text = if (ready) "$reason Resume simulating ${target.name}?"
        else "$reason Open the app to finish setup before you resume ${target.name}."
        post(app, "Simulation is off", text) {
            if (ready) {
                val resume = PendingIntent.getForegroundService(
                    app, 10, Intent(app, SimulationService::class.java).setAction(SimulationService.START), PendingIntent.FLAG_IMMUTABLE,
                )
                addAction(
                    Notification.Action.Builder(Icon.createWithResource(app, R.drawable.ic_mark), "Resume", resume)
                        .setAuthenticationRequired(true).build()
                )
            }
            val dismiss = PendingIntent.getBroadcast(
                app, 11, Intent(app, SessionReceiver::class.java).setAction(SessionReceiver.DISMISS), PendingIntent.FLAG_IMMUTABLE,
            )
            addAction(action(app, R.drawable.ic_stop, "Keep off", dismiss))
        }
    }

    fun problem(context: Context, reason: String) = post(context, "Simulation stopped", reason) {}

    fun clearAlert(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(ALERT_ID)

    private fun post(context: Context, title: String, text: String, extra: Notification.Builder.() -> Unit) {
        val notification = Notification.Builder(context, ALERTS)
            .setSmallIcon(R.drawable.ic_mark)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .apply(extra)
            .build()
        context.getSystemService(NotificationManager::class.java).notify(ALERT_ID, notification)
    }

    private fun openApp(context: Context) =
        PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

    private fun service(context: Context, action: String) =
        PendingIntent.getService(context, 0, Intent(context, SimulationService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)

    private fun action(context: Context, icon: Int, label: String, intent: PendingIntent) =
        Notification.Action.Builder(Icon.createWithResource(context, icon), label, intent).build()
}
