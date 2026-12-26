package ca.locationswitcher.app.sim

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.IBinder
import android.util.Log
import ca.locationswitcher.app.MainActivity
import ca.locationswitcher.app.R
import ca.locationswitcher.app.SwitcherApp
import ca.locationswitcher.app.data.SimulationConfig
import ca.locationswitcher.app.data.Target
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Keeps feeding the chosen location to Android until the user stops it. It runs in the foreground with a
 * notification, so the simulation is never hidden. Target and settings are observed, so changes apply at once.
 */
class SimulationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val app get() = application as SwitcherApp
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val target = app.settings.target.value
        try {
            startForeground(NOTIFICATION_ID, notification(target), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } catch (e: IllegalStateException) {
            // Android refuses some background restarts. Stop cleanly instead of crashing.
            return fail("Android didn't allow the simulation to restart in the background. Open the app and press Start.", false, e)
        }
        if (target == null) return fail("Choose a location first.", false)
        if (job?.isActive != true) job = scope.launch { simulate() }
        return START_STICKY
    }

    private suspend fun simulate() {
        try {
            app.engine.releaseAll()
            var updates = 0L
            combine(app.settings.target, app.settings.config, ::Pair).collectLatest { (target, config) ->
                if (target == null) {
                    stopSelf()
                    return@collectLatest
                }
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(target))
                app.engine.useProviders(if (config.allProviders) MockEngine.ALL else MockEngine.GPS_ONLY)
                while (true) {
                    app.engine.push(target.point, config.accuracyMeters)
                    updates++
                    publish(target, config, updates)
                    delay(config.intervalMs)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            fail("Android refused the simulated location. Location Switcher isn't selected as the mock location app.", true, e)
        } catch (e: IllegalArgumentException) {
            fail("Another app or the system took over the simulated GPS. Press Start to try again.", false, e)
        }
    }

    private fun publish(target: Target, config: SimulationConfig, updates: Long) = Simulator.set(
        SimulationState.Running(target, config, app.engine.activeProviders, updates, app.engine.isLocationOn())
    )

    private fun fail(reason: String, needsSetup: Boolean, cause: Exception? = null): Int {
        Log.w("LocationSwitcher", reason, cause)
        Simulator.set(SimulationState.Failed(reason, needsSetup))
        stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        app.engine.releaseAll()
        // Keep a failure on screen; otherwise report that we are off.
        if (Simulator.state.value !is SimulationState.Failed) Simulator.set(SimulationState.Stopped)
        super.onDestroy()
    }

    private fun notification(target: Target?): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(
            this, 1, Intent(this, SimulationService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_mark)
            .setContentTitle("Simulating ${target?.name ?: "a location"}")
            .setContentText(target?.point?.format())
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stop), "Stop", stop).build())
            .build()
    }

    companion object {
        private const val CHANNEL = "simulation"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "ca.locationswitcher.app.STOP"

        fun createChannel(context: Context) {
            val channel = NotificationChannel(CHANNEL, "Active simulation", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Shown the whole time a location is being simulated"
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        fun start(context: Context) {
            context.startForegroundService(Intent(context, SimulationService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SimulationService::class.java))
        }
    }
}
