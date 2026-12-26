package ca.locationswitcher.app.sim

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.ApplicationExitInfo
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import ca.locationswitcher.app.SwitcherApp

/** Notices when a simulation the user started is no longer running, and says why. It never starts one. */
object SessionMonitor {
    private const val CHECK_EVERY_MS = 15 * 60_000L

    fun bootCount(context: Context): Int = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    /** Brings the on-screen state in line with what was saved, for example after Android closed the app. */
    fun reconcile(app: SwitcherApp) {
        val session = app.settings.session.value
        val state = Simulator.state.value
        when {
            state.alive || state is SimulationState.Failed -> Unit
            session.problem != null -> Simulator.set(SimulationState.Failed(session.problem.text, session.problem.needsSetup))
            RestartPolicy.wasInterrupted(session, serviceAlive = false) -> Simulator.set(SimulationState.Interrupted(reason(app, session)))
        }
    }

    fun reason(context: Context, session: Session): String {
        if (RestartPolicy.restarted(session, bootCount(context))) return "The phone restarted, so the simulation is off."
        val exit = context.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(context.packageName, 0, 5)
            .firstOrNull { it.timestamp >= session.startedAt }
        return when (exit?.reason) {
            ApplicationExitInfo.REASON_LOW_MEMORY -> "Android closed the app to free memory."
            ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED ->
                "The app was closed from Recents, Active apps or Android's settings, which ended the simulation."
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Android closed the app to save battery."
            ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_CRASH_NATIVE, ApplicationExitInfo.REASON_ANR ->
                "The app stopped working, which ended the simulation."
            ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "The app was updated, which ended the simulation."
            else -> "Android stopped the simulation in the background."
        }
    }

    /** A light check every 15 minutes or so, only while a session is active. Inexact, so it needs no extra permission. */
    fun scheduleCheck(context: Context) = context.getSystemService(AlarmManager::class.java)
        .setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + CHECK_EVERY_MS, checkIntent(context))

    fun cancelCheck(context: Context) = context.getSystemService(AlarmManager::class.java).cancel(checkIntent(context))

    private fun checkIntent(context: Context) = PendingIntent.getBroadcast(
        context, 0, Intent(context, SessionReceiver::class.java).setAction(SessionReceiver.CHECK), PendingIntent.FLAG_IMMUTABLE,
    )
}

/** Restart, app update and the periodic check. All it can do is ask the user whether to resume. */
class SessionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as SwitcherApp
        if (intent.action == DISMISS) return SimulationService.stop(app)
        val session = app.settings.session.value
        if (Simulator.state.value.alive) {
            if (intent.action == CHECK) SessionMonitor.scheduleCheck(app)
            return
        }
        // A restart clears notifications. If the user hasn't dealt with the last problem yet, show it again.
        session.problem?.let { return Notifications.problem(app, it.text) }
        if (!RestartPolicy.wasInterrupted(session, serviceAlive = false)) return
        SessionMonitor.reconcile(app)
        Notifications.offerResume(app, SessionMonitor.reason(app, session))
    }

    companion object {
        const val CHECK = "ca.locationswitcher.app.CHECK"
        const val DISMISS = "ca.locationswitcher.app.DISMISS"
    }
}
