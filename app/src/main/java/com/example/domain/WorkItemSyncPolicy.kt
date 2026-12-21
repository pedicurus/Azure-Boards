package com.example.domain

import java.io.IOException
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Pure domain rules for work item freshness, delta sync watermarks, foreground resume throttling,
 * and post-timeout server verification. Kept free of Android, UI, and third-party library types.
 */
object WorkItemSyncPolicy {

    const val DEFAULT_RESUME_SYNC_COOLDOWN_MS: Long = 30_000L

    private const val MAX_CAUSE_CHAIN_DEPTH = 10
    private val STRICT_ISO_DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    private val FRACTIONAL_SECONDS_REGEX = Regex("\\.(\\d{1,9})(Z|[+-]\\d{2}:?\\d{2})?$")

    private val ISO_TIMESTAMP_PATTERNS = arrayOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSS",
        "yyyy-MM-dd'T'HH:mm:ss"
    )

    /**
     * Minimal field projection used to compare an attempted edit against a server snapshot
     * without coupling domain logic to transport or UI models.
     */
    data class FieldSnapshot(
        val title: String,
        val state: String,
        val assignedToName: String?,
        val description: String?,
        val areaPath: String?,
        val iterationPath: String?,
        val tags: List<String>,
        val rev: Int? = null,
        val changedDate: String? = null,
        val priority: Int? = null,
        val customFields: Map<String, String> = emptyMap()
    )

    /**
     * Returns `true` when an incoming server snapshot is strictly older than the version already
     * held in memory, so stale in-flight fetches never overwrite a newer confirmed state.
     */
    fun isIncomingSnapshotStale(
        existingRev: Int?,
        existingChangedDate: String?,
        incomingRev: Int?,
        incomingChangedDate: String?
    ): Boolean {
        if (existingRev != null && incomingRev != null) {
            return incomingRev < existingRev
        }
        val existingEpochMs = parseIsoTimestampToUtcEpochMs(existingChangedDate)
        val incomingEpochMs = parseIsoTimestampToUtcEpochMs(incomingChangedDate)
        if (existingEpochMs > 0L && incomingEpochMs > 0L) {
            return incomingEpochMs < existingEpochMs
        }
        return false
    }

    /**
     * Parses an ISO-8601 UTC/offset timestamp into epoch milliseconds, or `0L` if blank/invalid.
     * Requires the entire string to match so trailing non-timestamp text is rejected.
     */
    fun parseIsoTimestampToUtcEpochMs(iso: String?): Long {
        val clean = iso?.trim().orEmpty()
        if (clean.isEmpty()) return 0L

        val normalized = FRACTIONAL_SECONDS_REGEX.replace(clean) { match ->
            val millis = match.groupValues[1].padEnd(3, '0').take(3)
            val tz = match.groupValues[2]
            ".$millis$tz"
        }

        val utc = TimeZone.getTimeZone("UTC")
        for (pattern in ISO_TIMESTAMP_PATTERNS) {
            try {
                val formatter = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = utc
                    isLenient = false
                }
                val position = ParsePosition(0)
                val parsed = formatter.parse(normalized, position)
                if (parsed != null && position.index == normalized.length && position.errorIndex < 0) {
                    return parsed.time
                }
            } catch (_: Exception) {
                // Try the next supported ISO-8601 shape.
            }
        }
        return 0L
    }

    /**
     * Computes a safe `yyyy-MM-dd` WIQL watermark by taking the leading UTC date of [watermarkIso]
     * and subtracting one full calendar day. Subtracting one day avoids missing updates when WIQL
     * evaluates whole-day comparisons in the user's Azure DevOps profile time zone.
     *
     * Returns `null` if the input is not a valid `yyyy-MM-dd` date or full ISO-8601 timestamp,
     * blocking malformed or injected values from ever entering a WIQL query.
     */
    fun computeDeltaWatermarkDateUtc(watermarkIso: String?): String? {
        val clean = watermarkIso?.trim().orEmpty()
        if (clean.length < 10) return null
        val leadingDate = clean.take(10)
        if (!STRICT_ISO_DATE_REGEX.matches(leadingDate)) return null
        // When extra timestamp characters are present, require a full valid ISO-8601 timestamp so
        // crafted payloads like "2026-12-20' OR 1=1" or "2026-12-20 ' OR 1=1" are rejected.
        if (clean.length > 10 && parseIsoTimestampToUtcEpochMs(clean) <= 0L) {
            return null
        }

        val utc = TimeZone.getTimeZone("UTC")
        val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = utc
            isLenient = false
        }
        val position = ParsePosition(0)
        val parsedDate = try {
            parser.parse(leadingDate, position)?.takeIf {
                position.index == leadingDate.length && position.errorIndex < 0
            }
        } catch (_: Exception) {
            null
        } ?: return null

        val cal = Calendar.getInstance(utc).apply {
            time = parsedDate
            add(Calendar.DAY_OF_MONTH, -1)
        }
        val adjusted = parser.format(cal.time)
        return adjusted.takeIf { STRICT_ISO_DATE_REGEX.matches(it) }
    }

    /**
     * Returns `true` when enough elapsed time has passed since the last sync to trigger a quiet
     * foreground resume refresh.
     */
    fun shouldRunResumeSync(
        lastSyncElapsedMs: Long,
        nowElapsedMs: Long,
        cooldownMs: Long = DEFAULT_RESUME_SYNC_COOLDOWN_MS
    ): Boolean {
        if (lastSyncElapsedMs <= 0L) return true
        val elapsed = nowElapsedMs - lastSyncElapsedMs
        return elapsed < 0L || elapsed >= cooldownMs
    }

    /**
     * Distinguishes transport/timeout failures (where the server may have already applied the
     * PATCH before the response dropped) from explicit HTTP rejections such as 400/403/404.
     */
    fun isTransportOrTimeoutFailure(error: Throwable?): Boolean {
        var current = error
        var depth = 0
        while (current != null && depth < MAX_CAUSE_CHAIN_DEPTH) {
            if (current is IOException) return true
            current = current.cause
            depth++
        }
        return false
    }

    /**
     * Returns `true` if [serverItem] reflects every field the user attempted to change from
     * [previousItem] to [attemptedItem], proving that a timed-out PATCH actually landed on the
     * server.
     */
    fun doesServerItemConfirmAttemptedUpdate(
        previousItem: FieldSnapshot?,
        attemptedItem: FieldSnapshot,
        serverItem: FieldSnapshot
    ): Boolean {
        if (previousItem == null) {
            return serverItem.state.equals(attemptedItem.state, ignoreCase = false) &&
                serverItem.title.trim() == attemptedItem.title.trim()
        }

        var checkedAnyChange = false

        if (previousItem.title != attemptedItem.title) {
            checkedAnyChange = true
            if (serverItem.title.trim() != attemptedItem.title.trim()) return false
        }
        if (previousItem.state != attemptedItem.state) {
            checkedAnyChange = true
            if (!serverItem.state.trim().equals(attemptedItem.state.trim(), ignoreCase = false)) {
                return false
            }
        }
        val prevAssignee = normalizeAssignee(previousItem.assignedToName)
        val attemptedAssignee = normalizeAssignee(attemptedItem.assignedToName)
        if (!prevAssignee.equals(attemptedAssignee, ignoreCase = true)) {
            checkedAnyChange = true
            val serverAssignee = normalizeAssignee(serverItem.assignedToName)
            if (!serverAssignee.equals(attemptedAssignee, ignoreCase = true)) return false
        }
        if ((previousItem.description ?: "") != (attemptedItem.description ?: "")) {
            checkedAnyChange = true
            if ((serverItem.description ?: "").trim() != (attemptedItem.description ?: "").trim()) {
                return false
            }
        }
        if (normalizePath(previousItem.areaPath) != normalizePath(attemptedItem.areaPath)) {
            checkedAnyChange = true
            if (normalizePath(serverItem.areaPath) != normalizePath(attemptedItem.areaPath)) {
                return false
            }
        }
        if (normalizePath(previousItem.iterationPath) != normalizePath(attemptedItem.iterationPath)) {
            checkedAnyChange = true
            if (normalizePath(serverItem.iterationPath) != normalizePath(attemptedItem.iterationPath)) {
                return false
            }
        }
        val prevTags = normalizeTags(previousItem.tags)
        val attemptedTags = normalizeTags(attemptedItem.tags)
        if (prevTags != attemptedTags) {
            checkedAnyChange = true
            if (normalizeTags(serverItem.tags) != attemptedTags) return false
        }
        if (previousItem.priority != attemptedItem.priority) {
            checkedAnyChange = true
            if (serverItem.priority != attemptedItem.priority) return false
        }
        val prevExtra = normalizeExtraFields(previousItem.customFields)
        val attemptedExtra = normalizeExtraFields(attemptedItem.customFields)
        if (prevExtra != attemptedExtra) {
            val serverExtra = normalizeExtraFields(serverItem.customFields)
            val allKeys = (prevExtra.keys + attemptedExtra.keys)
            for (key in allKeys) {
                if (prevExtra[key] != attemptedExtra[key]) {
                    checkedAnyChange = true
                    if (!serverExtra[key].equals(attemptedExtra[key], ignoreCase = true)) {
                        return false
                    }
                }
            }
        }

        return checkedAnyChange
    }

    private fun normalizeExtraFields(fields: Map<String, String>): Map<String, String> {
        if (fields.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>(fields.size)
        for ((k, v) in fields) {
            val cleanKey = k.trim().lowercase()
            val cleanVal = v.trim()
            if (cleanKey.isNotEmpty() && cleanVal.isNotEmpty()) {
                result[cleanKey] = cleanVal
            }
        }
        return result
    }

    private fun normalizeAssignee(name: String?): String? =
        name?.trim()?.takeUnless { it.isEmpty() || it.equals("Unassigned", ignoreCase = true) }

    private fun normalizePath(path: String?): String =
        path?.trim().orEmpty()

    private fun normalizeTags(tags: List<String>): List<String> =
        tags.map { it.trim() }.filter { it.isNotEmpty() }
}
