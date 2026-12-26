package ca.locationswitcher.app.sim

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps feeding the chosen location to Android until the user stops it, whether or not the app is open.
 *
 * It runs in the foreground with a notification, so the simulation is never hidden. Location, settings and
 * pause are observed, so all of them change without restarting the service.
 */
class SimulationService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val app get() = application as SwitcherApp
    private val settings get() = app.settings
    private var job: Job? = null
    private var shown: Triple<Target?, Boolean, Boolean>? = null
    private val wakeLock by lazy {
        getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LocationSwitcher:updates").apply { setReferenceCounted(false) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val running = job?.isActive == true
        return when (intent?.action) {
            STOP -> {
                stop(this)
                START_NOT_STICKY
            }
            PAUSE -> if (running) { settings.setMode(Mode.PAUSED); START_STICKY } else quit()
            SHOW -> if (running) { shown = null; showNotification(); START_STICKY } else quit()
            // The only ways to begin: Start or Resume, pressed by the user in the app or a notification.
            START -> begin(byUser = true)
            // Android is bringing the service back after closing it. Continue only what the user left running.
            else -> if (RestartPolicy.mayContinueAfterKill(settings.session.value, SessionMonitor.bootCount(this))) begin(byUser = false) else quit()
        }
    }

    private fun quit(): Int {
        stopSelf()
        return START_NOT_STICKY
    }

    private fun begin(byUser: Boolean): Int {
        val target = settings.target.value
        try {
            val paused = !byUser && settings.session.value.mode == Mode.PAUSED
            startForeground(
                Notifications.ONGOING_ID, Notifications.ongoing(this, target, paused, app.engine.isLocationOn()),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
            )
        } catch (e: IllegalStateException) {
            // Android refuses some background restarts. The session stays saved, so the user can resume it.
            Log.w(TAG, "Not allowed to start in the background", e)
            val reason = "Android stopped the simulation and didn't let it restart in the background."
            Simulator.set(SimulationState.Interrupted(reason))
            Notifications.offerResume(app, reason)
            return quit()
        }
        if (target == null) return fail("Choose a location first.", false)
        if (byUser) settings.startSession(SessionMonitor.bootCount(this))
        Notifications.clearAlert(this)
        SessionMonitor.scheduleCheck(this)
        if (job?.isActive != true) job = scope.launch { simulate() }
        return START_STICKY
    }

    private suspend fun simulate() {
        try {
            app.engine.releaseAll()
            var updates = 0L
            var heldBack = 0L
            combine(settings.target, settings.config, settings.session.map { it.mode }.distinctUntilChanged(), ::Triple)
                .collectLatest { (target, config, mode) ->
                    if (mode == Mode.STOPPED) return@collectLatest stopSelf()
                    if (target == null) return@collectLatest stop(this)
                    if (mode == Mode.PAUSED) {
                        app.engine.releaseAll()
                        letSleep()
                        Simulator.set(SimulationState.Paused(target))
                        showNotification()
                        return@collectLatest
                    }
                    app.engine.useProviders(if (config.allProviders) MockEngine.ALL else MockEngine.GPS_ONLY)
                    var last = 0L
                    while (true) {
                        keepAwake(config)
                        app.engine.push(target.point, config.accuracyMeters)
                        val now = SystemClock.elapsedRealtime()
                        if (last != 0L && now - last > config.intervalMs + LATE_MS) heldBack = maxOf(heldBack, now - last)
                        last = now
                        updates++
                        Simulator.set(
                            SimulationState.Running(target, config, app.engine.activeProviders, updates, app.engine.isLocationOn(), heldBack)
                        )
                        showNotification()
                        delay(config.intervalMs)
                    }
                }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            fail("Android stopped the simulation because Location Switcher is no longer the mock location app.", true, e)
        } catch (e: IllegalArgumentException) {
            fail("Another app or the system took over the simulated GPS. Press Start to try again.", false, e)
        }
    }

    /** Holds the processor awake just past the next update, so the lock always expires if this service dies. */
    private fun keepAwake(config: SimulationConfig) {
        if (config.keepAwake) wakeLock.acquire(config.intervalMs + 30_000) else letSleep()
    }

    private fun letSleep() { if (wakeLock.isHeld) wakeLock.release() }

    private fun showNotification() {
        val now = Triple(settings.target.value, settings.session.value.mode == Mode.PAUSED, app.engine.isLocationOn())
        if (now == shown) return
        shown = now
        getSystemService(NotificationManager::class.java)
            .notify(Notifications.ONGOING_ID, Notifications.ongoing(this, now.first, now.second, now.third))
    }

    private fun fail(reason: String, needsSetup: Boolean, cause: Exception? = null): Int {
        Log.w(TAG, reason, cause)
        settings.endSession(Problem(reason, needsSetup))
        SessionMonitor.cancelCheck(this)
        Simulator.set(SimulationState.Failed(reason, needsSetup))
        Notifications.problem(this, reason)
        return quit()
    }

    override fun onDestroy() {
        scope.cancel()
        letSleep()
        app.engine.releaseAll()
        when {
            Simulator.state.value is SimulationState.Failed || Simulator.state.value is SimulationState.Interrupted -> Unit
            // The user didn't stop it, so say so instead of quietly showing "off".
            settings.session.value.active -> {
                val reason = "Android stopped the simulation in the background."
                Simulator.set(SimulationState.Interrupted(reason))
                Notifications.offerResume(app, reason)
            }
            else -> Simulator.set(SimulationState.Stopped)
        }
        super.onDestroy()
    }

    companion object {
        private const val TAG = "LocationSwitcher"
        private const val LATE_MS = 10_000L
        const val START = "ca.locationswitcher.app.START"
        const val PAUSE = "ca.locationswitcher.app.PAUSE"
        const val STOP = "ca.locationswitcher.app.STOP"
        const val SHOW = "ca.locationswitcher.app.SHOW"

        /** Starts, or resumes after a pause. Call only for something the user just pressed. */
        fun start(context: Context) {
            context.startForegroundService(Intent(context, SimulationService::class.java).setAction(START))
        }

        fun pause(context: Context) = (context.applicationContext as SwitcherApp).settings.setMode(Mode.PAUSED)

        /** The user's Stop. It is written to storage first, so nothing can bring the simulation back afterwards. */
        fun stop(context: Context) {
            val app = context.applicationContext as SwitcherApp
            app.settings.endSession()
            SessionMonitor.cancelCheck(app)
            Notifications.clearAlert(app)
            if (!Simulator.state.value.alive) Simulator.set(SimulationState.Stopped)
            app.stopService(Intent(app, SimulationService::class.java))
        }
    }
}
