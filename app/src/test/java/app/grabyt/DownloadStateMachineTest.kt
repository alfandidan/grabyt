package app.grabyt

import app.grabyt.core.DownloadStateMachine
import app.grabyt.engine.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadStateMachineTest {
    @Test
    fun happyPathTransitionsAreValid() {
        val path = listOf(
            DownloadStatus.QUEUED,
            DownloadStatus.RESOLVING,
            DownloadStatus.DOWNLOADING,
            DownloadStatus.MERGING,
            DownloadStatus.SAVING,
            DownloadStatus.COMPLETED,
        )
        for (i in 0 until path.lastIndex) {
            assertTrue("${path[i]} -> ${path[i + 1]}", DownloadStateMachine.canTransition(path[i], path[i + 1]))
        }
    }

    @Test
    fun pauseResumeAndRetryPaths() {
        assertTrue(DownloadStateMachine.canTransition(DownloadStatus.DOWNLOADING, DownloadStatus.PAUSED))
        assertTrue(DownloadStateMachine.canTransition(DownloadStatus.PAUSED, DownloadStatus.DOWNLOADING))
        assertTrue(DownloadStateMachine.canTransition(DownloadStatus.PAUSED, DownloadStatus.QUEUED))
        assertTrue(DownloadStateMachine.canTransition(DownloadStatus.PAUSED, DownloadStatus.CANCELLED))
        assertTrue(DownloadStateMachine.canTransition(DownloadStatus.FAILED, DownloadStatus.QUEUED))
        assertTrue(DownloadStateMachine.canRetry(DownloadStatus.FAILED))
        assertFalse(DownloadStateMachine.canRetry(DownloadStatus.COMPLETED))
        assertFalse(DownloadStateMachine.canRetry(DownloadStatus.CANCELLED))
        assertFalse(DownloadStateMachine.canRetry(DownloadStatus.PAUSED))
    }

    @Test
    fun cancelAndFailureReachableFromEveryNonTerminalState() {
        val directlyFailable = setOf(
            DownloadStatus.QUEUED, DownloadStatus.RESOLVING, DownloadStatus.DOWNLOADING,
            DownloadStatus.MERGING, DownloadStatus.SAVING,
        )
        for (s in DownloadStatus.values()) {
            if (s.isTerminal) continue
            assertTrue("cannot cancel $s", DownloadStateMachine.canCancel(s))
            if (s in directlyFailable) {
                assertTrue("cannot fail $s", DownloadStateMachine.canTransition(s, DownloadStatus.FAILED))
            }
        }
        // PAUSED reaches FAILED via QUEUED (resume then pre-flight/engine failure).
        assertTrue(DownloadStateMachine.canTransition(DownloadStatus.PAUSED, DownloadStatus.QUEUED))
        assertTrue(DownloadStateMachine.canTransition(DownloadStatus.QUEUED, DownloadStatus.FAILED))
    }

    @Test
    fun invalidTransitionsAreRejected() {
        assertFalse(DownloadStateMachine.canTransition(DownloadStatus.COMPLETED, DownloadStatus.QUEUED))
        assertFalse(DownloadStateMachine.canTransition(DownloadStatus.COMPLETED, DownloadStatus.DOWNLOADING))
        assertFalse(DownloadStateMachine.canTransition(DownloadStatus.COMPLETED, DownloadStatus.FAILED))
        assertFalse(DownloadStateMachine.canTransition(DownloadStatus.CANCELLED, DownloadStatus.QUEUED))
        assertFalse(DownloadStateMachine.canTransition(DownloadStatus.CANCELLED, DownloadStatus.DOWNLOADING))
        assertFalse(DownloadStateMachine.canTransition(DownloadStatus.QUEUED, DownloadStatus.COMPLETED))
        assertFalse(DownloadStateMachine.canTransition(DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING))
        assertFalse(DownloadStateMachine.canTransition(DownloadStatus.QUEUED, DownloadStatus.MERGING))
        assertFalse(DownloadStateMachine.canTransition(DownloadStatus.RESOLVING, DownloadStatus.COMPLETED))
        assertFalse(DownloadStateMachine.canTransition(DownloadStatus.SAVING, DownloadStatus.DOWNLOADING))
        assertFalse(DownloadStateMachine.canTransition(DownloadStatus.FAILED, DownloadStatus.DOWNLOADING))
        assertFalse(DownloadStateMachine.canTransition(DownloadStatus.FAILED, DownloadStatus.COMPLETED))
        assertNull(DownloadStateMachine.nextStatus(DownloadStatus.COMPLETED, DownloadStatus.QUEUED))
        assertEquals(DownloadStatus.QUEUED, DownloadStateMachine.nextStatus(DownloadStatus.FAILED, DownloadStatus.QUEUED))
    }

    @Test
    fun recoveryRequeuesOnlyInFlightStates() {
        assertEquals(DownloadStatus.QUEUED, DownloadStateMachine.recoveryTarget(DownloadStatus.RESOLVING))
        assertEquals(DownloadStatus.QUEUED, DownloadStateMachine.recoveryTarget(DownloadStatus.DOWNLOADING))
        assertEquals(DownloadStatus.QUEUED, DownloadStateMachine.recoveryTarget(DownloadStatus.MERGING))
        assertEquals(DownloadStatus.QUEUED, DownloadStateMachine.recoveryTarget(DownloadStatus.SAVING))
        assertNull(DownloadStateMachine.recoveryTarget(DownloadStatus.PAUSED))
        assertNull(DownloadStateMachine.recoveryTarget(DownloadStatus.QUEUED))
        assertNull(DownloadStateMachine.recoveryTarget(DownloadStatus.COMPLETED))
        assertNull(DownloadStateMachine.recoveryTarget(DownloadStatus.FAILED))
        assertNull(DownloadStateMachine.recoveryTarget(DownloadStatus.CANCELLED))
    }
}
