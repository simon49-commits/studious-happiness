package ca.locationswitcher.app.sim

/**
 * What the user last asked for. Saved on the phone, so it outlives the process and a restart.
 * Only the user's own actions move this to RUNNING. Stop always moves it to STOPPED.
 */
enum class Mode { STOPPED, RUNNING, PAUSED }

data class Session(
    val mode: Mode = Mode.STOPPED,
    /** Android's boot counter when the user pressed Start. A different number means the phone restarted. */
    val bootCount: Int = -1,
    val startedAt: Long = 0,
    /** Why the last session ended, when Android ended it. Kept until the user has seen it. */
    val problem: Problem? = null,
) {
    val active get() = mode != Mode.STOPPED
}

data class Problem(val text: String, val needsSetup: Boolean)

/** The rules for when a simulation may begin. No Android types, so they can be tested on a PC. */
object RestartPolicy {
    /** Android may bring the service back by itself after closing it. That is allowed only to continue the same session. */
    fun mayContinueAfterKill(session: Session, bootCount: Int): Boolean = session.active && session.bootCount == bootCount

    /** True when something the user started is no longer running, and they should be told and asked. */
    fun wasInterrupted(session: Session, serviceAlive: Boolean): Boolean = session.active && !serviceAlive

    fun restarted(session: Session, bootCount: Int): Boolean = session.active && session.bootCount != bootCount
}
