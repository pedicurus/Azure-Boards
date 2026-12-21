package com.example.domain

import com.example.domain.WorkItemFilterModels.BooleanFilterOption
import com.example.domain.WorkItemFilterModels.ChipFormatLabels
import com.example.domain.WorkItemFilterModels.DateFilterPreset
import com.example.domain.WorkItemFilterModels.FieldFilterValue
import com.example.domain.WorkItemFilterModels.FilterFieldDefinition
import com.example.domain.WorkItemFilterModels.FilterFieldKind
import com.example.domain.WorkItemFilterModels.FilterFieldValueOptions
import com.example.domain.WorkItemFilterModels.RawFieldMetadata
import kotlin.math.abs

/**
 * Pure Kotlin business rules for type-aware built-in and custom Azure DevOps work item filters.
 * Recognizes Azure DevOps field types from API metadata, known built-in rules, and observed values,
 * then applies type-appropriate validation, matching, and chip formatting.
 */
object WorkItemFilterPolicy {

    const val FIELD_ASSIGNED_TO = "System.AssignedTo"
    const val FIELD_AREA_PATH = "System.AreaPath"
    const val FIELD_ITERATION_PATH = "System.IterationPath"
    const val FIELD_TAGS = "System.Tags"
    const val FIELD_PRIORITY = "Microsoft.VSTS.Common.Priority"
    const val FIELD_CREATED_BY = "System.CreatedBy"
    const val FIELD_REASON = "System.Reason"
    const val FIELD_CREATED_DATE = "System.CreatedDate"
    const val FIELD_CHANGED_DATE = "System.ChangedDate"
    const val FIELD_SEVERITY = "Microsoft.VSTS.Common.Severity"
    const val FIELD_VALUE_AREA = "Microsoft.VSTS.Common.ValueArea"
    const val FIELD_ACTIVITY = "Microsoft.VSTS.Common.Activity"
    const val FIELD_RISK = "Microsoft.VSTS.Common.Risk"
    const val FIELD_STORY_POINTS = "Microsoft.VSTS.Scheduling.StoryPoints"
    const val FIELD_EFFORT = "Microsoft.VSTS.Scheduling.Effort"
    const val FIELD_DUE_DATE = "Microsoft.VSTS.Scheduling.DueDate"
    const val FIELD_TARGET_DATE = "Microsoft.VSTS.Scheduling.TargetDate"
    const val FIELD_START_DATE = "Microsoft.VSTS.Scheduling.StartDate"
    const val FIELD_FINISH_DATE = "Microsoft.VSTS.Scheduling.FinishDate"

    /** Sentinel value selected when filtering for items with no value (Not Set / Unassigned). */
    const val VALUE_NOT_SET = "__FILTER_NOT_SET__"

    private const val MAX_DISPLAY_NAME_LENGTH = 80
    private const val MAX_FIELD_VALUE_LENGTH = 120
    private const val MAX_ACTIVE_FILTERS_PER_PROJECT = 30
    private const val NUMERIC_EPSILON = 1e-9

    private val SAFE_REFERENCE_NAME_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
    private val SAFE_UUID_REGEX = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val CONTROL_CHARS_REGEX = Regex("[\\u0000-\\u001F\\u007F]")
    private val WHITESPACE_RUN_REGEX = Regex("\\s+")

    val DEFAULT_ACTIVE_FILTER_REFS: List<String> = listOf(
        FIELD_ASSIGNED_TO,
        FIELD_AREA_PATH,
        FIELD_ITERATION_PATH
    )

    val CORE_BUILT_IN_DEFINITIONS: List<FilterFieldDefinition> = listOf(
        FilterFieldDefinition(FIELD_ASSIGNED_TO, "Assigned To", isCustom = false, kind = FilterFieldKind.IDENTITY, rawFieldType = "identity"),
        FilterFieldDefinition(FIELD_AREA_PATH, "Area", isCustom = false, kind = FilterFieldKind.AREA_PATH, rawFieldType = "treePath"),
        FilterFieldDefinition(FIELD_ITERATION_PATH, "Iteration", isCustom = false, kind = FilterFieldKind.ITERATION_PATH, rawFieldType = "treePath"),
        FilterFieldDefinition(FIELD_TAGS, "Tags", isCustom = false, kind = FilterFieldKind.TAGS, rawFieldType = "plainText"),
        FilterFieldDefinition(FIELD_PRIORITY, "Priority", isCustom = false, kind = FilterFieldKind.PICKLIST, rawFieldType = "integer"),
        FilterFieldDefinition(FIELD_CREATED_BY, "Created By", isCustom = false, kind = FilterFieldKind.IDENTITY, rawFieldType = "identity"),
        FilterFieldDefinition(FIELD_REASON, "Reason", isCustom = false, kind = FilterFieldKind.PICKLIST, rawFieldType = "string"),
        FilterFieldDefinition(FIELD_CREATED_DATE, "Created Date", isCustom = false, kind = FilterFieldKind.DATE_TIME, rawFieldType = "dateTime"),
        FilterFieldDefinition(FIELD_CHANGED_DATE, "Changed Date", isCustom = false, kind = FilterFieldKind.DATE_TIME, rawFieldType = "dateTime")
    )

    val DEFAULT_BUILT_IN_DEFINITIONS: List<FilterFieldDefinition> =
        CORE_BUILT_IN_DEFINITIONS.take(3)

    private val CORE_BUILT_IN_BY_LOWER: Map<String, FilterFieldDefinition> =
        CORE_BUILT_IN_DEFINITIONS.associateBy { it.referenceName.lowercase() }

    private val KNOWN_IDENTITY_REFS_LOWER: Set<String> = setOf(
        FIELD_ASSIGNED_TO.lowercase(),
        FIELD_CREATED_BY.lowercase(),
        "system.changedby",
        "microsoft.vsts.common.activatedby",
        "microsoft.vsts.common.resolvedby",
        "microsoft.vsts.common.closedby"
    )

    private val KNOWN_PICKLIST_REFS_LOWER: Set<String> = setOf(
        FIELD_PRIORITY.lowercase(),
        FIELD_REASON.lowercase(),
        FIELD_SEVERITY.lowercase(),
        FIELD_VALUE_AREA.lowercase(),
        FIELD_ACTIVITY.lowercase(),
        FIELD_RISK.lowercase(),
        "microsoft.vsts.common.resolvedreason",
        "microsoft.vsts.common.discipline",
        "microsoft.vsts.common.triage"
    )

    private val KNOWN_NUMBER_REFS_LOWER: Set<String> = setOf(
        FIELD_STORY_POINTS.lowercase(),
        FIELD_EFFORT.lowercase(),
        "microsoft.vsts.common.businessvalue",
        "microsoft.vsts.common.timecriticality",
        "microsoft.vsts.scheduling.originalestimate",
        "microsoft.vsts.scheduling.remainingwork",
        "microsoft.vsts.scheduling.completedwork"
    )

    private val KNOWN_DATE_REFS_LOWER: Set<String> = setOf(
        FIELD_CREATED_DATE.lowercase(),
        FIELD_CHANGED_DATE.lowercase(),
        FIELD_DUE_DATE.lowercase(),
        FIELD_TARGET_DATE.lowercase(),
        FIELD_START_DATE.lowercase(),
        FIELD_FINISH_DATE.lowercase(),
        "microsoft.vsts.common.statechangedate",
        "microsoft.vsts.common.activateddate",
        "microsoft.vsts.common.resolveddate",
        "microsoft.vsts.common.closeddate"
    )

    private val KNOWN_EXTRA_BUILT_IN_LABELS: Map<String, String> = mapOf(
        FIELD_SEVERITY.lowercase() to "Severity",
        FIELD_VALUE_AREA.lowercase() to "Value Area",
        FIELD_ACTIVITY.lowercase() to "Activity",
        FIELD_RISK.lowercase() to "Risk",
        FIELD_STORY_POINTS.lowercase() to "Story Points",
        FIELD_EFFORT.lowercase() to "Effort",
        FIELD_DUE_DATE.lowercase() to "Due Date",
        FIELD_TARGET_DATE.lowercase() to "Target Date",
        FIELD_START_DATE.lowercase() to "Start Date",
        FIELD_FINISH_DATE.lowercase() to "Finish Date",
        "system.changedby" to "Changed By",
        "microsoft.vsts.common.activatedby" to "Activated By",
        "microsoft.vsts.common.resolvedby" to "Resolved By",
        "microsoft.vsts.common.closedby" to "Closed By",
        "microsoft.vsts.common.resolvedreason" to "Resolved Reason",
        "microsoft.vsts.common.discipline" to "Discipline",
        "microsoft.vsts.common.triage" to "Triage",
        "microsoft.vsts.common.businessvalue" to "Business Value",
        "microsoft.vsts.common.timecriticality" to "Time Criticality",
        "microsoft.vsts.common.statechangedate" to "State Change Date",
        "microsoft.vsts.common.activateddate" to "Activated Date",
        "microsoft.vsts.common.resolveddate" to "Resolved Date",
        "microsoft.vsts.common.closeddate" to "Closed Date",
        "microsoft.vsts.scheduling.originalestimate" to "Original Estimate",
        "microsoft.vsts.scheduling.remainingwork" to "Remaining Work",
        "microsoft.vsts.scheduling.completedwork" to "Completed Work"
    )

    /**
     * System and internal fields that are either handled by fixed board controls (Type, State,
     * Project, ID, Title) or contain noisy/unfilterable data (HTML, revision history, counters, ranks).
     */
    private val EXCLUDED_REFERENCE_NAMES_LOWER: Set<String> = setOf(
        "system.id",
        "system.rev",
        "system.watermark",
        "system.title",
        "system.workitemtype",
        "system.state",
        "system.teamproject",
        "system.description",
        "system.history",
        "system.nodename",
        "system.areaid",
        "system.iterationid",
        "system.parent",
        "system.authorizeddate",
        "system.reviseddate",
        "system.authorizedas",
        "system.personid",
        "system.commentcount",
        "system.externallinkcount",
        "system.hyperlinkcount",
        "system.attachedfilecount",
        "system.relatedlinkcount",
        "system.boardcolumn",
        "system.boardcolumndone",
        "system.boardlane",
        "system.isdeleted",
        "microsoft.vsts.common.stackrank",
        "microsoft.vsts.common.backlogpriority",
        "microsoft.vsts.common.acceptancecriteria",
        "microsoft.vsts.tcm.reprosteps",
        "microsoft.vsts.tcm.systeminfo"
    )

    private val EXCLUDED_FIELD_TYPES_LOWER: Set<String> = setOf(
        "html",
        "history",
        "guid"
    )

    fun sanitizeReferenceName(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        return if (SAFE_REFERENCE_NAME_REGEX.matches(trimmed)) trimmed else null
    }

    fun sanitizePicklistId(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        return if (SAFE_UUID_REGEX.matches(trimmed)) trimmed else null
    }

    fun sanitizeDisplayName(raw: String?, fallbackReferenceName: String): String {
        val candidate = raw
            ?.replace(HTML_TAG_REGEX, " ")
            ?.replace(CONTROL_CHARS_REGEX, " ")
            ?.replace(WHITESPACE_RUN_REGEX, " ")
            ?.trim()
            ?.take(MAX_DISPLAY_NAME_LENGTH)
            .orEmpty()
        if (candidate.isNotEmpty()) return candidate
        return deriveReadableLabelFromReferenceName(fallbackReferenceName)
    }

    fun sanitizeFieldValue(raw: String?, maxLength: Int = MAX_FIELD_VALUE_LENGTH): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw
            .replace(HTML_TAG_REGEX, " ")
            .replace(CONTROL_CHARS_REGEX, " ")
            .replace(WHITESPACE_RUN_REGEX, " ")
            .trim()
        if (cleaned.isEmpty()) return null
        return if (cleaned.length > maxLength) {
            cleaned.take(maxLength).trimEnd()
        } else {
            cleaned
        }
    }

    fun isCustomReferenceName(referenceName: String): Boolean {
        val lower = referenceName.trim().lowercase()
        return !lower.startsWith("system.") && !lower.startsWith("microsoft.vsts.")
    }

    fun isFilterableField(
        referenceName: String,
        fieldType: String? = null,
        isIdentity: Boolean = false,
        isPicklist: Boolean = false
    ): Boolean {
        val cleanRef = sanitizeReferenceName(referenceName) ?: return false
        val lower = cleanRef.lowercase()
        if (lower in EXCLUDED_REFERENCE_NAMES_LOWER) return false
        if (lower.startsWith("wef_")) return false
        if (lower.startsWith("system.arealevel") || lower.startsWith("system.iterationlevel")) return false
        if (lower.endsWith("kanban.column") || lower.endsWith("kanban.column.done") || lower.endsWith("kanban.lane")) {
            return false
        }
        val cleanType = fieldType?.trim()?.lowercase().orEmpty()
        if (cleanType.isNotEmpty() && cleanType in EXCLUDED_FIELD_TYPES_LOWER) {
            return false
        }
        if (lower in CORE_BUILT_IN_BY_LOWER) return true
        if (lower in KNOWN_IDENTITY_REFS_LOWER ||
            lower in KNOWN_PICKLIST_REFS_LOWER ||
            lower in KNOWN_NUMBER_REFS_LOWER ||
            lower in KNOWN_DATE_REFS_LOWER
        ) {
            return true
        }
        if (cleanType == "string" || cleanType == "plaintext") {
            return isIdentity || isPicklist
        }
        if (lower in KNOWN_EXTRA_BUILT_IN_LABELS) return true
        return isCustomReferenceName(cleanRef)
    }

    /**
     * Recognizes the appropriate [FilterFieldKind] for an Azure DevOps field using 3 safe layers:
     * 1. Known Azure DevOps structural / categorical built-ins
     * 2. Official Azure DevOps Fields API metadata (`type`, `isIdentity`, `isPicklist`)
     * 3. Observed work-item values fallback (offline / before metadata finishes loading)
     *
     * Returns `null` for plain free-text fields (`string` / `plainText` that are neither picklists
     * nor identities/tags), which are excluded from customizable filters.
     */
    fun resolveFieldKind(
        referenceName: String,
        fieldType: String? = null,
        isIdentity: Boolean = false,
        isPicklist: Boolean = false,
        observedValues: Collection<String> = emptyList()
    ): FilterFieldKind? {
        val lower = referenceName.trim().lowercase()
        when (lower) {
            FIELD_AREA_PATH.lowercase() -> return FilterFieldKind.AREA_PATH
            FIELD_ITERATION_PATH.lowercase() -> return FilterFieldKind.ITERATION_PATH
            FIELD_TAGS.lowercase() -> return FilterFieldKind.TAGS
        }

        // Layer 1: Known built-in fields whose Azure API type alone doesn't distinguish picklist vs free text/number.
        if (lower in KNOWN_IDENTITY_REFS_LOWER) return FilterFieldKind.IDENTITY
        if (lower in KNOWN_PICKLIST_REFS_LOWER) return FilterFieldKind.PICKLIST
        if (lower in KNOWN_DATE_REFS_LOWER) return FilterFieldKind.DATE_TIME
        if (lower in KNOWN_NUMBER_REFS_LOWER) return FilterFieldKind.NUMBER

        // Layer 2: Official Azure DevOps Fields API metadata flags and FieldType enum.
        val typeLower = fieldType?.trim()?.lowercase().orEmpty()
        if (isIdentity || typeLower == "identity") return FilterFieldKind.IDENTITY
        if (typeLower == "treepath") {
            return if (lower.contains("area")) FilterFieldKind.AREA_PATH else FilterFieldKind.ITERATION_PATH
        }
        if (isPicklist || typeLower == "pickliststring" || typeLower == "picklistinteger" || typeLower == "picklistdouble") {
            return FilterFieldKind.PICKLIST
        }
        when (typeLower) {
            "boolean" -> return FilterFieldKind.BOOLEAN
            "datetime" -> return FilterFieldKind.DATE_TIME
            "integer", "double" -> return FilterFieldKind.NUMBER
            "string", "plaintext" -> return null
        }

        // Layer 3: Smart offline fallback using observed values on loaded work items.
        return inferKindFromObservedValues(observedValues)
    }

    internal fun inferKindFromObservedValues(observedValues: Collection<String>): FilterFieldKind? {
        val nonBlank = observedValues.asSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (nonBlank.isEmpty()) return null

        if (nonBlank.all { it.equals("true", ignoreCase = true) || it.equals("false", ignoreCase = true) }) {
            return FilterFieldKind.BOOLEAN
        }
        if (nonBlank.all { WorkItemFilterDateUtils.isIsoDateString(it) }) {
            return FilterFieldKind.DATE_TIME
        }
        if (nonBlank.all { it.toDoubleOrNull()?.isFinite() == true }) {
            return FilterFieldKind.NUMBER
        }
        return null
    }

    /**
     * Converts a raw Azure DevOps JSON field value (String, Number, Boolean, or Identity Map)
     * into a clean, bounded string suitable for filtering.
     */
    fun extractFilterableValue(rawValue: Any?): String? {
        return when (rawValue) {
            null -> null
            is String -> {
                val trimmed = rawValue.trim()
                if (trimmed.isEmpty()) return null
                // Skip large HTML/rich-text blobs that are not editable plain-text or filterable values.
                if (trimmed.length > 240 && (trimmed.contains("<div", ignoreCase = true) || trimmed.contains("<p", ignoreCase = true))) {
                    return null
                }
                sanitizeFieldValue(trimmed, maxLength = WorkItemFormFieldPolicy.MAX_FORM_TEXT_VALUE_LENGTH)
            }
            is Boolean -> if (rawValue) "True" else "False"
            is Number -> {
                val d = rawValue.toDouble()
                if (!d.isFinite()) return null
                formatCleanNumber(d)
            }
            is Map<*, *> -> {
                val displayName = (rawValue["displayName"] as? String)?.trim()
                val uniqueName = (rawValue["uniqueName"] as? String)?.trim()
                sanitizeFieldValue(displayName?.takeIf { it.isNotEmpty() } ?: uniqueName)
            }
            else -> null
        }
    }

    /**
     * Extracts all filterable extra built-in and custom field values from a raw Azure DevOps
     * work item fields map at the network parsing boundary.
     */
    fun extractExtraFilterableFields(rawFields: Map<String, Any?>): Map<String, String> {
        if (rawFields.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for ((rawKey, rawVal) in rawFields) {
            val cleanRef = sanitizeReferenceName(rawKey) ?: continue
            val lower = cleanRef.lowercase()
            // Dedicated top-level properties already hold AssignedTo, AreaPath, IterationPath, Tags, Priority, CreatedDate, ChangedDate.
            if (lower == FIELD_ASSIGNED_TO.lowercase() ||
                lower == FIELD_AREA_PATH.lowercase() ||
                lower == FIELD_ITERATION_PATH.lowercase() ||
                lower == FIELD_TAGS.lowercase() ||
                lower == FIELD_PRIORITY.lowercase() ||
                lower == FIELD_CREATED_DATE.lowercase() ||
                lower == FIELD_CHANGED_DATE.lowercase()
            ) {
                continue
            }
            if (!isFilterableField(cleanRef)) continue
            val formatted = extractFilterableValue(rawVal) ?: continue
            result[cleanRef] = formatted
        }
        return result
    }

    fun deriveReadableLabelFromReferenceName(referenceName: String): String {
        val tail = referenceName.substringAfterLast('.').ifBlank { referenceName }
        val spaced = tail
            .replace('_', ' ')
            .replace('-', ' ')
            .replace(Regex("([a-z])([A-Z])"), "$1 $2")
            .replace(Regex("([A-Z]+)([A-Z][a-z])"), "$1 $2")
            .replace(WHITESPACE_RUN_REGEX, " ")
            .trim()
        return spaced.ifEmpty { referenceName }
    }

    /**
     * Builds the deduplicated, type-aware catalog of available filter fields for a project.
     */
    fun buildAvailableFilterFields(
        projectFieldMetadata: List<RawFieldMetadata>,
        observedCustomFieldRefs: Collection<String>,
        savedActiveFilterRefs: Collection<String> = emptyList(),
        observedValuesByRefLower: Map<String, Collection<String>> = emptyMap()
    ): List<FilterFieldDefinition> {
        val byLower = LinkedHashMap<String, FilterFieldDefinition>()

        // 1. Core built-in fields always appear first in deterministic order.
        for (core in CORE_BUILT_IN_DEFINITIONS) {
            byLower[core.referenceName.lowercase()] = core
        }

        val extraBuiltIns = LinkedHashMap<String, FilterFieldDefinition>()
        val customFields = LinkedHashMap<String, FilterFieldDefinition>()

        fun registerCandidate(
            refName: String,
            displayName: String?,
            fieldType: String?,
            isIdentity: Boolean,
            isPicklist: Boolean
        ) {
            val cleanRef = sanitizeReferenceName(refName) ?: return
            val lower = cleanRef.lowercase()
            if (lower in byLower) return
            if (!isFilterableField(cleanRef, fieldType, isIdentity = isIdentity, isPicklist = isPicklist)) return
            val resolvedKind = resolveFieldKind(
                referenceName = cleanRef,
                fieldType = fieldType,
                isIdentity = isIdentity,
                isPicklist = isPicklist,
                observedValues = observedValuesByRefLower[lower].orEmpty()
            ) ?: return
            val isCustom = isCustomReferenceName(cleanRef)
            val resolvedName = if (!isCustom && displayName.isNullOrBlank()) {
                KNOWN_EXTRA_BUILT_IN_LABELS[lower] ?: sanitizeDisplayName(null, cleanRef)
            } else {
                sanitizeDisplayName(displayName, cleanRef)
            }
            val def = FilterFieldDefinition(
                referenceName = cleanRef,
                displayName = resolvedName,
                isCustom = isCustom,
                kind = resolvedKind,
                rawFieldType = fieldType?.trim()?.takeIf { it.isNotEmpty() }
            )
            if (isCustom) {
                customFields.putIfAbsent(lower, def)
            } else {
                extraBuiltIns.putIfAbsent(lower, def)
            }
        }

        // 2. Fields reported by Azure DevOps project fields API (authoritative type info).
        for (meta in projectFieldMetadata) {
            registerCandidate(
                refName = meta.referenceName,
                displayName = meta.displayName,
                fieldType = meta.fieldType,
                isIdentity = meta.isIdentity,
                isPicklist = meta.isPicklist
            )
        }

        // 3. Fields discovered directly on loaded work items (offline / limited-PAT fallback).
        for (ref in observedCustomFieldRefs) {
            registerCandidate(ref, null, null, isIdentity = false, isPicklist = false)
        }

        // 4. Preserve previously saved custom fields even before metadata or items finish loading.
        for (savedRef in savedActiveFilterRefs) {
            registerCandidate(savedRef, null, null, isIdentity = false, isPicklist = false)
        }

        val sortedExtraBuiltIns = extraBuiltIns.values.sortedBy { it.displayName.lowercase() }
        val sortedCustom = customFields.values.sortedBy { it.displayName.lowercase() }

        return byLower.values.toList() + sortedExtraBuiltIns + sortedCustom
    }

    /**
     * Resolves the ordered list of active filter definitions for a project.
     * Passing `null` for [savedRefs] uses defaults; passing an empty list hides all customizable filters.
     */
    fun resolveActiveFilterFields(
        availableFields: List<FilterFieldDefinition>,
        savedRefs: List<String>?
    ): List<FilterFieldDefinition> {
        val availableByLower = availableFields.associateBy { it.referenceName.lowercase() }
        val refsToUse = savedRefs ?: DEFAULT_ACTIVE_FILTER_REFS
        val seen = HashSet<String>()
        val active = ArrayList<FilterFieldDefinition>()
        for (rawRef in refsToUse) {
            if (active.size >= MAX_ACTIVE_FILTERS_PER_PROJECT) break
            val clean = sanitizeReferenceName(rawRef) ?: continue
            val lower = clean.lowercase()
            if (!seen.add(lower)) continue
            val resolved = availableByLower[lower] ?: run {
                val fallbackKind = if (isFilterableField(clean)) resolveFieldKind(clean) else null
                fallbackKind?.let { kind ->
                    FilterFieldDefinition(
                        referenceName = clean,
                        displayName = KNOWN_EXTRA_BUILT_IN_LABELS[lower] ?: deriveReadableLabelFromReferenceName(clean),
                        isCustom = isCustomReferenceName(clean),
                        kind = kind
                    )
                }
            }
            if (resolved != null) {
                active.add(resolved)
            }
        }
        return active
    }

    fun normalizeSavedFilterRefs(rawRefs: Collection<String>): List<String> {
        val seen = HashSet<String>()
        val cleanList = ArrayList<String>()
        for (raw in rawRefs) {
            if (cleanList.size >= MAX_ACTIVE_FILTERS_PER_PROJECT) break
            val clean = sanitizeReferenceName(raw) ?: continue
            val lower = clean.lowercase()
            if (seen.add(lower) && isFilterableField(clean)) {
                cleanList.add(clean)
            }
        }
        return cleanList
    }

    fun toggleFilterRef(
        currentRefs: List<String>,
        referenceName: String
    ): Pair<List<String>, Boolean> {
        val clean = sanitizeReferenceName(referenceName) ?: return currentRefs to false
        if (!isFilterableField(clean)) return currentRefs to false
        val targetLower = clean.lowercase()
        val exists = currentRefs.any { it.equals(targetLower, ignoreCase = true) }
        return if (exists) {
            currentRefs.filterNot { it.equals(targetLower, ignoreCase = true) } to false
        } else {
            val next = if (currentRefs.size >= MAX_ACTIVE_FILTERS_PER_PROJECT) {
                currentRefs
            } else {
                currentRefs + clean
            }
            next to true
        }
    }

    /** Validates and sanitizes a user-supplied [FieldFilterValue] at the boundary; returns null if inactive. */
    fun sanitizeFieldFilterValue(value: FieldFilterValue?): FieldFilterValue? {
        if (value == null) return null
        val sanitized = when (value) {
            is FieldFilterValue.MultiSelect -> {
                val cleanSet = value.selectedValues
                    .mapNotNull { item ->
                        if (item == VALUE_NOT_SET) item else sanitizeFieldValue(item)
                    }
                    .toSet()
                FieldFilterValue.MultiSelect(cleanSet)
            }
            is FieldFilterValue.BooleanChoice -> value
            is FieldFilterValue.NumberFilter -> {
                val exact = value.exactValue?.takeIf { it.isFinite() }
                if (exact != null) {
                    FieldFilterValue.NumberFilter(exactValue = exact, includeNotSet = value.includeNotSet)
                } else {
                    val rawMin = value.minValue?.takeIf { it.isFinite() }
                    val rawMax = value.maxValue?.takeIf { it.isFinite() }
                    val (normMin, normMax) = if (rawMin != null && rawMax != null && rawMin > rawMax) {
                        rawMax to rawMin
                    } else {
                        rawMin to rawMax
                    }
                    FieldFilterValue.NumberFilter(
                        minValue = normMin,
                        maxValue = normMax,
                        includeNotSet = value.includeNotSet
                    )
                }
            }
            is FieldFilterValue.DateFilter -> {
                if (value.preset != null) {
                    FieldFilterValue.DateFilter(preset = value.preset, includeNotSet = value.includeNotSet)
                } else {
                    val rawStart = WorkItemFilterDateUtils.sanitizeEpochDay(value.startEpochDay)
                    val rawEnd = WorkItemFilterDateUtils.sanitizeEpochDay(value.endEpochDay)
                    val (normStart, normEnd) = if (rawStart != null && rawEnd != null && rawStart > rawEnd) {
                        rawEnd to rawStart
                    } else {
                        rawStart to rawEnd
                    }
                    FieldFilterValue.DateFilter(
                        startEpochDay = normStart,
                        endEpochDay = normEnd,
                        includeNotSet = value.includeNotSet
                    )
                }
            }
        }
        return sanitized.takeIf { it.isActive }
    }

    /**
     * Checks whether a work item satisfies all active type-aware filters (AND across fields).
     */
    fun matchesTypedFilters(
        activeFilters: Map<String, FieldFilterValue>,
        assignedToNameLower: String,
        isUnassigned: Boolean,
        tagsLower: List<String>,
        priority: Int?,
        createdDate: String?,
        changedDate: String?,
        customFieldsLower: Map<String, String>,
        todayEpochDay: Long = WorkItemFilterDateUtils.currentLocalEpochDay()
    ): Boolean {
        if (activeFilters.isEmpty()) return true

        for ((rawRef, filterValue) in activeFilters) {
            if (!filterValue.isActive) continue
            val refLower = rawRef.trim().lowercase()
            val matched = when (filterValue) {
                is FieldFilterValue.MultiSelect -> matchesMultiSelectValue(
                    refLower = refLower,
                    selectedValues = filterValue.selectedValues,
                    assignedToNameLower = assignedToNameLower,
                    isUnassigned = isUnassigned,
                    tagsLower = tagsLower,
                    priority = priority,
                    customFieldsLower = customFieldsLower
                )
                is FieldFilterValue.BooleanChoice -> matchesBooleanChoice(
                    rawValueLower = resolveItemFieldLower(refLower, assignedToNameLower, isUnassigned, priority, createdDate, changedDate, customFieldsLower),
                    option = filterValue.option
                )
                is FieldFilterValue.NumberFilter -> matchesNumberFilter(
                    rawValueLower = resolveItemFieldLower(refLower, assignedToNameLower, isUnassigned, priority, createdDate, changedDate, customFieldsLower),
                    filter = filterValue
                )
                is FieldFilterValue.DateFilter -> matchesDateFilter(
                    rawDateValue = resolveItemDateRaw(refLower, createdDate, changedDate, customFieldsLower),
                    filter = filterValue,
                    todayEpochDay = todayEpochDay
                )
            }
            if (!matched) return false
        }
        return true
    }

    private fun resolveItemFieldLower(
        refLower: String,
        assignedToNameLower: String,
        isUnassigned: Boolean,
        priority: Int?,
        createdDate: String?,
        changedDate: String?,
        customFieldsLower: Map<String, String>
    ): String? {
        return when (refLower) {
            FIELD_ASSIGNED_TO.lowercase() -> if (isUnassigned) null else assignedToNameLower.takeIf { it.isNotEmpty() }
            FIELD_PRIORITY.lowercase() -> priority?.toString() ?: customFieldsLower[refLower]
            FIELD_CREATED_DATE.lowercase() -> createdDate?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            FIELD_CHANGED_DATE.lowercase() -> changedDate?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
            else -> customFieldsLower[refLower]?.takeIf { it.isNotBlank() }
        }
    }

    private fun resolveItemDateRaw(
        refLower: String,
        createdDate: String?,
        changedDate: String?,
        customFieldsLower: Map<String, String>
    ): String? {
        return when (refLower) {
            FIELD_CREATED_DATE.lowercase() -> createdDate?.trim()?.takeIf { it.isNotEmpty() }
            FIELD_CHANGED_DATE.lowercase() -> changedDate?.trim()?.takeIf { it.isNotEmpty() }
            else -> customFieldsLower[refLower]?.trim()?.takeIf { it.isNotEmpty() }
        }
    }

    private fun matchesMultiSelectValue(
        refLower: String,
        selectedValues: Set<String>,
        assignedToNameLower: String,
        isUnassigned: Boolean,
        tagsLower: List<String>,
        priority: Int?,
        customFieldsLower: Map<String, String>
    ): Boolean {
        val includeNotSet = VALUE_NOT_SET in selectedValues
        val selectedLower = selectedValues
            .asSequence()
            .filter { it != VALUE_NOT_SET }
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
            .toSet()

        return when (refLower) {
            FIELD_ASSIGNED_TO.lowercase() -> {
                if (isUnassigned) includeNotSet else assignedToNameLower in selectedLower
            }
            FIELD_TAGS.lowercase() -> {
                (includeNotSet && tagsLower.isEmpty()) || tagsLower.any { it in selectedLower }
            }
            FIELD_PRIORITY.lowercase() -> {
                val itemValue = priority?.toString() ?: customFieldsLower[refLower]
                if (itemValue.isNullOrBlank()) includeNotSet else itemValue.lowercase() in selectedLower
            }
            else -> {
                val itemValue = customFieldsLower[refLower]
                if (itemValue.isNullOrBlank()) includeNotSet else itemValue in selectedLower
            }
        }
    }

    private fun matchesBooleanChoice(rawValueLower: String?, option: BooleanFilterOption): Boolean {
        return when (option) {
            BooleanFilterOption.NOT_SET -> rawValueLower.isNullOrBlank()
            BooleanFilterOption.YES -> rawValueLower == "true" || rawValueLower == "1" || rawValueLower == "yes"
            BooleanFilterOption.NO -> rawValueLower == "false" || rawValueLower == "0" || rawValueLower == "no"
        }
    }

    private fun matchesNumberFilter(rawValueLower: String?, filter: FieldFilterValue.NumberFilter): Boolean {
        val parsed = rawValueLower?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() }
        if (parsed == null) return filter.includeNotSet
        if (filter.exactValue != null) {
            return abs(parsed - filter.exactValue) <= NUMERIC_EPSILON
        }
        val min = filter.minValue
        val max = filter.maxValue
        if (min == null && max == null) return false
        val meetsMin = min == null || parsed >= min - NUMERIC_EPSILON
        val meetsMax = max == null || parsed <= max + NUMERIC_EPSILON
        return meetsMin && meetsMax
    }

    private fun matchesDateFilter(
        rawDateValue: String?,
        filter: FieldFilterValue.DateFilter,
        todayEpochDay: Long
    ): Boolean {
        val itemDay = WorkItemFilterDateUtils.parseIsoDateToEpochDay(rawDateValue)
        if (itemDay == null) return filter.includeNotSet
        val (rangeStart, rangeEnd) = if (filter.preset != null) {
            WorkItemFilterDateUtils.resolvePresetRange(filter.preset, todayEpochDay)
        } else {
            filter.startEpochDay to filter.endEpochDay
        }
        if (rangeStart == null && rangeEnd == null) return false
        val meetsStart = rangeStart == null || itemDay >= rangeStart
        val meetsEnd = rangeEnd == null || itemDay <= rangeEnd
        return meetsStart && meetsEnd
    }

    /**
     * Collects distinct selectable values (or suggestions) and whether any item has no value for [referenceName].
     */
    fun <T> collectFieldValueOptions(
        referenceName: String,
        items: List<T>,
        assigneeProvider: (T) -> String? = { null },
        isUnassignedProvider: (T) -> Boolean = { true },
        tagsProvider: (T) -> List<String>,
        priorityProvider: (T) -> Int?,
        customFieldProvider: (T, String) -> String?,
        extraKnownValues: Collection<String> = emptyList()
    ): FilterFieldValueOptions {
        val refLower = referenceName.trim().lowercase()
        var hasUnset = false

        if (refLower == FIELD_ASSIGNED_TO.lowercase()) {
            val canonicalByLower = LinkedHashMap<String, String>()
            for (item in items) {
                if (isUnassignedProvider(item)) {
                    hasUnset = true
                } else {
                    val clean = assigneeProvider(item)?.trim()
                    if (!clean.isNullOrEmpty() && !clean.equals("Unassigned", ignoreCase = true)) {
                        canonicalByLower.putIfAbsent(clean.lowercase(), clean)
                    }
                }
            }
            for (extra in extraKnownValues) {
                val clean = extra.trim()
                if (clean.isNotEmpty() &&
                    !clean.equals("All", ignoreCase = true) &&
                    !clean.equals("Unassigned", ignoreCase = true)
                ) {
                    canonicalByLower.putIfAbsent(clean.lowercase(), clean)
                }
            }
            val sortedPeople = canonicalByLower.values.sortedBy { it.lowercase() }
            return FilterFieldValueOptions(values = sortedPeople, hasUnsetItems = true)
        }

        if (refLower == FIELD_TAGS.lowercase()) {
            val counts = LinkedHashMap<String, Pair<String, Int>>()
            for (item in items) {
                val tags = tagsProvider(item)
                if (tags.isEmpty()) {
                    hasUnset = true
                } else {
                    for (rawTag in tags) {
                        val clean = rawTag.trim()
                        if (clean.isEmpty()) continue
                        val key = clean.lowercase()
                        val prev = counts[key]
                        counts[key] = if (prev == null) clean to 1 else prev.first to (prev.second + 1)
                    }
                }
            }
            val sortedTags = counts.values
                .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.lowercase() })
                .map { it.first }
            return FilterFieldValueOptions(values = sortedTags, hasUnsetItems = hasUnset)
        }

        val canonicalByLower = LinkedHashMap<String, String>()
        for (item in items) {
            val rawVal = if (refLower == FIELD_PRIORITY.lowercase()) {
                priorityProvider(item)?.toString() ?: customFieldProvider(item, refLower)
            } else {
                customFieldProvider(item, refLower)
            }
            val clean = rawVal?.trim()
            if (clean.isNullOrEmpty()) {
                hasUnset = true
            } else {
                canonicalByLower.putIfAbsent(clean.lowercase(), clean)
            }
        }

        val values = canonicalByLower.values.sortedWith { a, b ->
            val aNum = a.toDoubleOrNull()
            val bNum = b.toDoubleOrNull()
            if (aNum != null && bNum != null) {
                aNum.compareTo(bNum)
            } else {
                a.lowercase().compareTo(b.lowercase())
            }
        }
        return FilterFieldValueOptions(values = values, hasUnsetItems = hasUnset)
    }

    fun formatCleanNumber(value: Double): String {
        return if (value == value.toLong().toDouble()) {
            value.toLong().toString()
        } else {
            value.toBigDecimal().stripTrailingZeros().toPlainString()
        }
    }

    /** Formats a compact, scannable filter chip label obeying Miller's Law. */
    fun formatTypedFilterChipLabel(
        field: FilterFieldDefinition,
        filterValue: FieldFilterValue?,
        labels: ChipFormatLabels = ChipFormatLabels(),
        todayEpochDay: Long = WorkItemFilterDateUtils.currentLocalEpochDay()
    ): String {
        if (filterValue == null || !filterValue.isActive) return field.displayName
        val unsetLabel = if (field.kind == FilterFieldKind.IDENTITY) labels.unassigned else labels.notSet

        return when (filterValue) {
            is FieldFilterValue.MultiSelect -> {
                val values = filterValue.selectedValues
                if (values.size == 1) {
                    val only = values.first()
                    val label = if (only == VALUE_NOT_SET) unsetLabel else only
                    "${field.displayName}: $label"
                } else {
                    "${field.displayName} (${values.size})"
                }
            }
            is FieldFilterValue.BooleanChoice -> {
                val choiceText = when (filterValue.option) {
                    BooleanFilterOption.YES -> labels.yes
                    BooleanFilterOption.NO -> labels.no
                    BooleanFilterOption.NOT_SET -> labels.notSet
                }
                "${field.displayName}: $choiceText"
            }
            is FieldFilterValue.NumberFilter -> {
                val summary = when {
                    filterValue.exactValue != null -> formatCleanNumber(filterValue.exactValue)
                    filterValue.minValue != null && filterValue.maxValue != null ->
                        "${formatCleanNumber(filterValue.minValue)}–${formatCleanNumber(filterValue.maxValue)}"
                    filterValue.minValue != null -> "≥ ${formatCleanNumber(filterValue.minValue)}"
                    filterValue.maxValue != null -> "≤ ${formatCleanNumber(filterValue.maxValue)}"
                    else -> labels.notSet
                }
                if (filterValue.includeNotSet && summary != labels.notSet) {
                    "${field.displayName}: $summary+"
                } else {
                    "${field.displayName}: $summary"
                }
            }
            is FieldFilterValue.DateFilter -> {
                val summary = when {
                    filterValue.preset != null -> when (filterValue.preset) {
                        DateFilterPreset.TODAY -> labels.today
                        DateFilterPreset.LAST_7_DAYS -> labels.last7Days
                        DateFilterPreset.LAST_30_DAYS -> labels.last30Days
                        DateFilterPreset.THIS_MONTH -> labels.thisMonth
                    }
                    filterValue.startEpochDay != null && filterValue.endEpochDay != null -> {
                        val startStr = WorkItemFilterDateUtils.formatEpochDayShort(filterValue.startEpochDay, todayEpochDay)
                        if (filterValue.startEpochDay == filterValue.endEpochDay) {
                            startStr
                        } else {
                            val endStr = WorkItemFilterDateUtils.formatEpochDayShort(filterValue.endEpochDay, todayEpochDay)
                            "$startStr–$endStr"
                        }
                    }
                    filterValue.startEpochDay != null ->
                        "${labels.fromPrefix} ${WorkItemFilterDateUtils.formatEpochDayShort(filterValue.startEpochDay, todayEpochDay)}"
                    filterValue.endEpochDay != null ->
                        "${labels.untilPrefix} ${WorkItemFilterDateUtils.formatEpochDayShort(filterValue.endEpochDay, todayEpochDay)}"
                    else -> labels.notSet
                }
                if (filterValue.includeNotSet && summary != labels.notSet) {
                    "${field.displayName}: $summary+"
                } else {
                    "${field.displayName}: $summary"
                }
            }
        }
    }
}
