package ca.locationswitcher.app

import ca.locationswitcher.app.sim.Mode
import ca.locationswitcher.app.sim.RestartPolicy
import ca.locationswitcher.app.sim.Session
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestartPolicyTest {
    private val running = Session(Mode.RUNNING, bootCount = 7)
    private val paused = running.copy(mode = Mode.PAUSED)
    private val stopped = Session()

    @Test fun continuesOnlyTheSameSession() {
        assertTrue(RestartPolicy.mayContinueAfterKill(running, 7))
        assertTrue(RestartPolicy.mayContinueAfterKill(paused, 7))
    }

    @Test fun neverStartsAfterStop() {
        assertFalse(RestartPolicy.mayContinueAfterKill(stopped, 7))
        assertFalse(RestartPolicy.mayContinueAfterKill(stopped.copy(bootCount = 7), 7))
        assertFalse(RestartPolicy.wasInterrupted(stopped, serviceAlive = false))
    }

    @Test fun neverStartsByItselfAfterAPhoneRestart() {
        assertFalse(RestartPolicy.mayContinueAfterKill(running, 8))
        assertFalse(RestartPolicy.mayContinueAfterKill(paused, 8))
        assertTrue(RestartPolicy.wasInterrupted(running, serviceAlive = false))
        assertTrue(RestartPolicy.restarted(running, 8))
        assertFalse(RestartPolicy.restarted(running, 7))
        assertFalse(RestartPolicy.restarted(stopped, 8))
    }

    @Test fun reportsNothingWhileTheServiceIsAlive() {
        assertFalse(RestartPolicy.wasInterrupted(running, serviceAlive = true))
    }
}
