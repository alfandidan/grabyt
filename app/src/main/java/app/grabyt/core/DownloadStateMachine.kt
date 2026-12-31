package app.grabyt.core

import app.grabyt.engine.DownloadStatus

/**
 * Queue state machine from SPEC §4. Extra edges beyond the diagram are limited to
 * cancellation/failure of in-flight states and pre-flight failure of QUEUED items:
 * every state must be able to reach a terminal state.
 */
object DownloadStateMachine {
    private val transitions: Map<DownloadStatus, Set<DownloadStatus>> = mapOf(
        DownloadStatus.QUEUED to setOf(DownloadStatus.RESOLVING, DownloadStatus.PAUSED, DownloadStatus.CANCELLED, DownloadStatus.FAILED),
        DownloadStatus.RESOLVING to setOf(DownloadStatus.DOWNLOADING, DownloadStatus.PAUSED, DownloadStatus.FAILED, DownloadStatus.CANCELLED),
        DownloadStatus.DOWNLOADING to setOf(DownloadStatus.MERGING, DownloadStatus.PAUSED, DownloadStatus.FAILED, DownloadStatus.CANCELLED),
        DownloadStatus.MERGING to setOf(DownloadStatus.SAVING, DownloadStatus.FAILED, DownloadStatus.CANCELLED),
        DownloadStatus.SAVING to setOf(DownloadStatus.COMPLETED, DownloadStatus.FAILED, DownloadStatus.CANCELLED),
        DownloadStatus.PAUSED to setOf(DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED, DownloadStatus.CANCELLED),
        DownloadStatus.FAILED to setOf(DownloadStatus.QUEUED),
        DownloadStatus.COMPLETED to emptySet(),
        DownloadStatus.CANCELLED to emptySet(),
    )

    fun allowedNext(from: DownloadStatus): Set<DownloadStatus> = transitions[from] ?: emptySet()

    fun canTransition(from: DownloadStatus, to: DownloadStatus): Boolean = to in allowedNext(from)

    /** Only FAILED is retryable by the user; PAUSED is resumed via QUEUED. */
    fun canRetry(status: DownloadStatus): Boolean = status == DownloadStatus.FAILED

    fun canPause(status: DownloadStatus): Boolean =
        status == DownloadStatus.QUEUED || status == DownloadStatus.RESOLVING || status == DownloadStatus.DOWNLOADING

    fun canCancel(status: DownloadStatus): Boolean = canTransition(status, DownloadStatus.CANCELLED)

    fun nextStatus(current: DownloadStatus, target: DownloadStatus): DownloadStatus? =
        if (canTransition(current, target)) target else null

    /** Recovery after process death: in-flight work returns to QUEUED; PAUSED stays paused. */
    fun recoveryTarget(status: DownloadStatus): DownloadStatus? = when {
        status.isActive -> DownloadStatus.QUEUED
        else -> null
    }
}
