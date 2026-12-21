package com.example.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * Pure JVM unit tests for [WorkItemSyncPolicy], including WIQL watermark input validation
 * security tests.
 */
class WorkItemSyncPolicyTest {

    @Test
    fun `isIncomingSnapshotStale prefers revision numbers when both present`() {
        assertTrue(
            WorkItemSyncPolicy.isIncomingSnapshotStale(
                existingRev = 6,
                existingChangedDate = "2026-12-20T00:00:00Z",
                incomingRev = 5,
                incomingChangedDate = "2026-12-20T01:00:00Z"
            )
        )
        assertFalse(
            WorkItemSyncPolicy.isIncomingSnapshotStale(
                existingRev = 6,
                existingChangedDate = "2026-12-20T01:00:00Z",
                incomingRev = 6,
                incomingChangedDate = "2026-12-20T00:00:00Z"
            )
        )
        assertFalse(
            WorkItemSyncPolicy.isIncomingSnapshotStale(
                existingRev = 6,
                existingChangedDate = "2026-12-20T01:00:00Z",
                incomingRev = 7,
                incomingChangedDate = "2026-12-20T00:00:00Z"
            )
        )
    }

    @Test
    fun `isIncomingSnapshotStale falls back to UTC changedDate with fractional seconds and offsets`() {
        assertTrue(
            WorkItemSyncPolicy.isIncomingSnapshotStale(
                existingRev = null,
                existingChangedDate = "2026-12-20T10:05:00.1234567Z",
                incomingRev = null,
                incomingChangedDate = "2026-12-20T10:04:59.999Z"
            )
        )
        assertTrue(
            WorkItemSyncPolicy.isIncomingSnapshotStale(
                existingRev = 5,
                existingChangedDate = "2026-12-20T12:00:00Z",
                incomingRev = null,
                incomingChangedDate = "2026-12-20T13:30:00+02:00" // 11:30:00Z < 12:00:00Z
            )
        )
        assertFalse(
            WorkItemSyncPolicy.isIncomingSnapshotStale(
                existingRev = null,
                existingChangedDate = "2026-12-20T10:00:00Z",
                incomingRev = null,
                incomingChangedDate = "2026-12-20T10:00:00Z"
            )
        )
        assertFalse(
            WorkItemSyncPolicy.isIncomingSnapshotStale(
                existingRev = null,
                existingChangedDate = null,
                incomingRev = null,
                incomingChangedDate = "2026-12-20T10:00:00Z"
            )
        )
    }

    @Test
    fun `computeDeltaWatermarkDateUtc subtracts one day across month, year, and leap boundaries`() {
        assertEquals("2026-12-19", WorkItemSyncPolicy.computeDeltaWatermarkDateUtc("2026-12-20T00:05:00Z"))
        assertEquals("2025-12-31", WorkItemSyncPolicy.computeDeltaWatermarkDateUtc("2026-01-01T00:00:01.123456Z"))
        assertEquals("2024-02-29", WorkItemSyncPolicy.computeDeltaWatermarkDateUtc("2024-03-01T12:00:00Z"))
        assertEquals("2025-02-28", WorkItemSyncPolicy.computeDeltaWatermarkDateUtc("2025-03-01"))
    }

    @Test
    fun `computeDeltaWatermarkDateUtc rejects WIQL injection payloads and invalid calendar dates`() {
        assertNull(WorkItemSyncPolicy.computeDeltaWatermarkDateUtc(null))
        assertNull(WorkItemSyncPolicy.computeDeltaWatermarkDateUtc(""))
        assertNull(WorkItemSyncPolicy.computeDeltaWatermarkDateUtc("2026-12-20' OR 1=1 --"))
        assertNull(WorkItemSyncPolicy.computeDeltaWatermarkDateUtc("2026-12-20 ' OR 1=1"))
        assertNull(WorkItemSyncPolicy.computeDeltaWatermarkDateUtc("2026-12-20T10:00:00Z' OR 1=1"))
        assertNull(WorkItemSyncPolicy.computeDeltaWatermarkDateUtc("2026-12-20Tnot-a-time"))
        assertNull(WorkItemSyncPolicy.computeDeltaWatermarkDateUtc("2026-02-30T10:00:00Z"))
        assertNull(WorkItemSyncPolicy.computeDeltaWatermarkDateUtc("2026-99-99T10:00:00Z"))
        assertNull(WorkItemSyncPolicy.computeDeltaWatermarkDateUtc("not-a-date"))
    }

    @Test
    fun `shouldRunResumeSync enforces cooldown and handles initial or wrapped clock`() {
        assertTrue(WorkItemSyncPolicy.shouldRunResumeSync(lastSyncElapsedMs = 0L, nowElapsedMs = 1_000L))
        assertFalse(WorkItemSyncPolicy.shouldRunResumeSync(lastSyncElapsedMs = 10_000L, nowElapsedMs = 39_999L))
        assertTrue(WorkItemSyncPolicy.shouldRunResumeSync(lastSyncElapsedMs = 10_000L, nowElapsedMs = 40_000L))
        assertTrue(WorkItemSyncPolicy.shouldRunResumeSync(lastSyncElapsedMs = 50_000L, nowElapsedMs = 1_000L))
    }

    @Test
    fun `isTransportOrTimeoutFailure detects IOException across cause chain and excludes HTTP errors`() {
        assertTrue(WorkItemSyncPolicy.isTransportOrTimeoutFailure(SocketTimeoutException("timeout")))
        assertTrue(
            WorkItemSyncPolicy.isTransportOrTimeoutFailure(
                RuntimeException("wrapped", IOException("connection reset"))
            )
        )
        assertFalse(WorkItemSyncPolicy.isTransportOrTimeoutFailure(IllegalStateException("Failed (403)")))
        assertFalse(WorkItemSyncPolicy.isTransportOrTimeoutFailure(null))
    }

    @Test
    fun `doesServerItemConfirmAttemptedUpdate verifies all modified fields`() {
        val prev = WorkItemSyncPolicy.FieldSnapshot(
            title = "Fix board",
            state = "Active",
            assignedToName = "Alice",
            description = "Old desc",
            areaPath = "Core\\Web",
            iterationPath = "Core\\Sprint 1",
            tags = listOf("bug")
        )
        val attempted = prev.copy(state = "Done", tags = listOf("bug", "verified"))

        assertTrue(
            WorkItemSyncPolicy.doesServerItemConfirmAttemptedUpdate(
                previousItem = prev,
                attemptedItem = attempted,
                serverItem = attempted.copy(rev = 8)
            )
        )
        assertFalse(
            WorkItemSyncPolicy.doesServerItemConfirmAttemptedUpdate(
                previousItem = prev,
                attemptedItem = attempted,
                serverItem = prev.copy(rev = 7)
            )
        )
        // Partial match (state updated, tags missing) must return false.
        assertFalse(
            WorkItemSyncPolicy.doesServerItemConfirmAttemptedUpdate(
                previousItem = prev,
                attemptedItem = attempted,
                serverItem = prev.copy(state = "Done")
            )
        )
    }
}
