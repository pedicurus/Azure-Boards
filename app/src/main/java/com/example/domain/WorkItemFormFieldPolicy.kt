package com.example.domain

import com.example.domain.WorkItemFilterModels.RawFieldMetadata
import kotlin.math.abs

/**
 * Pure Kotlin business rules for customizable fields inside the Create and Detail work item forms.
 * Keeps field eligibility, type mapping, validation, option derivation, and Azure DevOps JSON Patch
 * serialization completely independent of Android, Compose, Retrofit, and storage libraries.
 */
object WorkItemFormFieldPolicy {

    const val MAX_PINNED_FORM_FIELDS_PER_PROJECT = 30
    const val MAX_FORM_TEXT_VALUE_LENGTH = 2000

    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val NON_NEWLINE_CONTROL_CHARS_REGEX = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]")
    private val SINGLE_LINE_CONTROL_CHARS_REGEX = Regex("[\\u0000-\\u001F\\u007F]")
    private val WHITESPACE_RUN_REGEX = Regex("\\s+")

    enum class FormFieldKind {
        PICKLIST,
        IDENTITY,
        BOOLEAN,
        NUMBER,
        DATE_TIME,
        TEXT
    }

    data class FormFieldDefinition(
        val referenceName: String,
        val displayName: String,
        val isCustom: Boolean,
        val kind: FormFieldKind,
        val rawFieldType: String? = null,
        val isInteger: Boolean = false
    )

    data class VisibleFormField(
        val definition: FormFieldDefinition,
        val isPinned: Boolean
    )

    sealed interface FieldPatchValue {
        data class Set(val value: Any) : FieldPatchValue
        data object Remove : FieldPatchValue
    }

    /**
     * Core fields permanently rendered in Create & Detail forms (cannot be added/removed as extra fields).
     */
    private val CORE_FIXED_FORM_REFS_LOWER: Set<String> = setOf(
        "system.id",
        "system.rev",
        "system.title",
        "system.workitemtype",
        "system.state",
        "system.teamproject",
        "system.description",
        "system.assignedto",
        "system.areapath",
        "system.iterationpath",
        "system.tags",
        "system.parent",
        "system.history"
    )

    /**
     * Read-only system/audit/internal fields that Azure DevOps computes automatically and rejects on edit.
     */
    private val READ_ONLY_SYSTEM_REFS_LOWER: Set<String> = setOf(
        "system.watermark",
        "system.nodename",
        "system.areaid",
        "system.iterationid",
        "system.createdby",
        "system.createddate",
        "system.changedby",
        "system.changeddate",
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
        "system.reason",
        "microsoft.vsts.common.stackrank",
        "microsoft.vsts.common.backlogpriority",
        "microsoft.vsts.common.activatedby",
        "microsoft.vsts.common.activateddate",
        "microsoft.vsts.common.resolvedby",
        "microsoft.vsts.common.resolveddate",
        "microsoft.vsts.common.closedby",
        "microsoft.vsts.common.closeddate",
        "microsoft.vsts.common.statechangedate"
    )

    private val EXCLUDED_FORM_FIELD_TYPES_LOWER: Set<String> = setOf(
        "html",
        "history",
        "guid",
        "treepath"
    )

    private val KNOWN_INTEGER_REFS_LOWER: Set<String> = setOf(
        WorkItemFilterPolicy.FIELD_PRIORITY.lowercase(),
        "microsoft.vsts.common.businessvalue"
    )

    private val KNOWN_EDITABLE_PICKLIST_REFS_LOWER: Set<String> = setOf(
        WorkItemFilterPolicy.FIELD_PRIORITY.lowercase(),
        WorkItemFilterPolicy.FIELD_SEVERITY.lowercase(),
        WorkItemFilterPolicy.FIELD_VALUE_AREA.lowercase(),
        WorkItemFilterPolicy.FIELD_ACTIVITY.lowercase(),
        WorkItemFilterPolicy.FIELD_RISK.lowercase(),
        "microsoft.vsts.common.resolvedreason",
        "microsoft.vsts.common.discipline",
        "microsoft.vsts.common.triage"
    )

    private val KNOWN_EDITABLE_NUMBER_REFS_LOWER: Set<String> = setOf(
        WorkItemFilterPolicy.FIELD_STORY_POINTS.lowercase(),
        WorkItemFilterPolicy.FIELD_EFFORT.lowercase(),
        "microsoft.vsts.common.businessvalue",
        "microsoft.vsts.common.timecriticality",
        "microsoft.vsts.scheduling.originalestimate",
        "microsoft.vsts.scheduling.remainingwork",
        "microsoft.vsts.scheduling.completedwork"
    )

    private val KNOWN_EDITABLE_DATE_REFS_LOWER: Set<String> = setOf(
        WorkItemFilterPolicy.FIELD_DUE_DATE.lowercase(),
        WorkItemFilterPolicy.FIELD_TARGET_DATE.lowercase(),
        WorkItemFilterPolicy.FIELD_START_DATE.lowercase(),
        WorkItemFilterPolicy.FIELD_FINISH_DATE.lowercase()
    )

    /** Standard editable built-in fields available even offline or before API metadata finishes loading. */
    val DEFAULT_EDITABLE_BUILT_IN_DEFINITIONS: List<FormFieldDefinition> = listOf(
        FormFieldDefinition(
            referenceName = WorkItemFilterPolicy.FIELD_PRIORITY,
            displayName = "Priority",
            isCustom = false,
            kind = FormFieldKind.PICKLIST,
            rawFieldType = "integer",
            isInteger = true
        ),
        FormFieldDefinition(
            referenceName = WorkItemFilterPolicy.FIELD_SEVERITY,
            displayName = "Severity",
            isCustom = false,
            kind = FormFieldKind.PICKLIST,
            rawFieldType = "string"
        ),
        FormFieldDefinition(
            referenceName = WorkItemFilterPolicy.FIELD_STORY_POINTS,
            displayName = "Story Points",
            isCustom = false,
            kind = FormFieldKind.NUMBER,
            rawFieldType = "double"
        ),
        FormFieldDefinition(
            referenceName = WorkItemFilterPolicy.FIELD_EFFORT,
            displayName = "Effort",
            isCustom = false,
            kind = FormFieldKind.NUMBER,
            rawFieldType = "double"
        ),
        FormFieldDefinition(
            referenceName = "Microsoft.VSTS.Scheduling.OriginalEstimate",
            displayName = "Original Estimate",
            isCustom = false,
            kind = FormFieldKind.NUMBER,
            rawFieldType = "double"
        ),
        FormFieldDefinition(
            referenceName = "Microsoft.VSTS.Scheduling.RemainingWork",
            displayName = "Remaining Work",
            isCustom = false,
            kind = FormFieldKind.NUMBER,
            rawFieldType = "double"
        ),
        FormFieldDefinition(
            referenceName = "Microsoft.VSTS.Scheduling.CompletedWork",
            displayName = "Completed Work",
            isCustom = false,
            kind = FormFieldKind.NUMBER,
            rawFieldType = "double"
        ),
        FormFieldDefinition(
            referenceName = WorkItemFilterPolicy.FIELD_DUE_DATE,
            displayName = "Due Date",
            isCustom = false,
            kind = FormFieldKind.DATE_TIME,
            rawFieldType = "dateTime"
        ),
        FormFieldDefinition(
            referenceName = WorkItemFilterPolicy.FIELD_TARGET_DATE,
            displayName = "Target Date",
            isCustom = false,
            kind = FormFieldKind.DATE_TIME,
            rawFieldType = "dateTime"
        ),
        FormFieldDefinition(
            referenceName = WorkItemFilterPolicy.FIELD_START_DATE,
            displayName = "Start Date",
            isCustom = false,
            kind = FormFieldKind.DATE_TIME,
            rawFieldType = "dateTime"
        ),
        FormFieldDefinition(
            referenceName = WorkItemFilterPolicy.FIELD_FINISH_DATE,
            displayName = "Finish Date",
            isCustom = false,
            kind = FormFieldKind.DATE_TIME,
            rawFieldType = "dateTime"
        ),
        FormFieldDefinition(
            referenceName = WorkItemFilterPolicy.FIELD_VALUE_AREA,
            displayName = "Value Area",
            isCustom = false,
            kind = FormFieldKind.PICKLIST,
            rawFieldType = "string"
        ),
        FormFieldDefinition(
            referenceName = WorkItemFilterPolicy.FIELD_ACTIVITY,
            displayName = "Activity",
            isCustom = false,
            kind = FormFieldKind.PICKLIST,
            rawFieldType = "string"
        ),
        FormFieldDefinition(
            referenceName = WorkItemFilterPolicy.FIELD_RISK,
            displayName = "Risk",
            isCustom = false,
            kind = FormFieldKind.PICKLIST,
            rawFieldType = "string"
        ),
        FormFieldDefinition(
            referenceName = "Microsoft.VSTS.Common.BusinessValue",
            displayName = "Business Value",
            isCustom = false,
            kind = FormFieldKind.NUMBER,
            rawFieldType = "integer",
            isInteger = true
        ),
        FormFieldDefinition(
            referenceName = "Microsoft.VSTS.Common.TimeCriticality",
            displayName = "Time Criticality",
            isCustom = false,
            kind = FormFieldKind.NUMBER,
            rawFieldType = "double"
        )
    )

    private val DEFAULT_BUILT_IN_BY_LOWER: Map<String, FormFieldDefinition> =
        DEFAULT_EDITABLE_BUILT_IN_DEFINITIONS.associateBy { it.referenceName.lowercase() }

    private val DEFAULT_PICKLIST_OPTIONS_BY_REF_LOWER: Map<String, List<String>> = mapOf(
        WorkItemFilterPolicy.FIELD_PRIORITY.lowercase() to listOf("1", "2", "3", "4"),
        WorkItemFilterPolicy.FIELD_SEVERITY.lowercase() to listOf(
            "1 - Critical",
            "2 - High",
            "3 - Medium",
            "4 - Low"
        ),
        WorkItemFilterPolicy.FIELD_RISK.lowercase() to listOf("1 - High", "2 - Medium", "3 - Low"),
        WorkItemFilterPolicy.FIELD_VALUE_AREA.lowercase() to listOf("Business", "Architectural"),
        WorkItemFilterPolicy.FIELD_ACTIVITY.lowercase() to listOf(
            "Deployment",
            "Design",
            "Development",
            "Documentation",
            "Requirements",
            "Testing"
        )
    )

    /**
     * Determines whether an Azure DevOps field can be added and edited inside Create/Detail forms.
     * Excludes core fixed fields, read-only system/audit fields, and unsupported internal/HTML fields.
     * Includes editable built-in fields and custom fields (including custom plain-text fields).
     */
    fun isEditableFormField(
        referenceName: String,
        fieldType: String? = null,
        isIdentity: Boolean = false,
        isPicklist: Boolean = false,
        isReadOnly: Boolean = false
    ): Boolean {
        if (isReadOnly) return false
        val cleanRef = WorkItemFilterPolicy.sanitizeReferenceName(referenceName) ?: return false
        val lower = cleanRef.lowercase()
        if (lower in CORE_FIXED_FORM_REFS_LOWER) return false
        if (lower in READ_ONLY_SYSTEM_REFS_LOWER) return false
        if (lower.startsWith("wef_")) return false
        if (lower.startsWith("system.arealevel") || lower.startsWith("system.iterationlevel")) return false
        if (lower.endsWith("kanban.column") || lower.endsWith("kanban.column.done") || lower.endsWith("kanban.lane")) {
            return false
        }
        val cleanType = fieldType?.trim()?.lowercase().orEmpty()
        if (cleanType.isNotEmpty() && cleanType in EXCLUDED_FORM_FIELD_TYPES_LOWER) {
            return false
        }
        if (lower in DEFAULT_BUILT_IN_BY_LOWER ||
            lower in KNOWN_EDITABLE_PICKLIST_REFS_LOWER ||
            lower in KNOWN_EDITABLE_NUMBER_REFS_LOWER ||
            lower in KNOWN_EDITABLE_DATE_REFS_LOWER
        ) {
            return true
        }
        if (WorkItemFilterPolicy.isCustomReferenceName(cleanRef)) {
            return true
        }
        // Other Microsoft.VSTS / System non-readonly editable fields only if structured (picklist/identity/bool/number/date)
        return isIdentity || isPicklist ||
            cleanType == "boolean" ||
            cleanType == "datetime" ||
            cleanType == "integer" ||
            cleanType == "double" ||
            cleanType == "pickliststring" ||
            cleanType == "picklistinteger" ||
            cleanType == "picklistdouble"
    }

    fun isIntegerField(referenceName: String, fieldType: String? = null): Boolean {
        val lower = referenceName.trim().lowercase()
        if (lower in KNOWN_INTEGER_REFS_LOWER) return true
        val typeLower = fieldType?.trim()?.lowercase().orEmpty()
        return typeLower == "integer" || typeLower == "picklistinteger"
    }

    fun resolveFormFieldKind(
        referenceName: String,
        fieldType: String? = null,
        isIdentity: Boolean = false,
        isPicklist: Boolean = false,
        observedValues: Collection<String> = emptyList()
    ): FormFieldKind {
        val lower = referenceName.trim().lowercase()
        DEFAULT_BUILT_IN_BY_LOWER[lower]?.let { return it.kind }
        if (lower in KNOWN_EDITABLE_PICKLIST_REFS_LOWER) return FormFieldKind.PICKLIST
        if (lower in KNOWN_EDITABLE_NUMBER_REFS_LOWER) return FormFieldKind.NUMBER
        if (lower in KNOWN_EDITABLE_DATE_REFS_LOWER) return FormFieldKind.DATE_TIME

        val typeLower = fieldType?.trim()?.lowercase().orEmpty()
        if (isIdentity || typeLower == "identity") return FormFieldKind.IDENTITY
        if (isPicklist || typeLower == "pickliststring" || typeLower == "picklistinteger" || typeLower == "picklistdouble") {
            return FormFieldKind.PICKLIST
        }
        when (typeLower) {
            "boolean" -> return FormFieldKind.BOOLEAN
            "datetime" -> return FormFieldKind.DATE_TIME
            "integer", "double" -> return FormFieldKind.NUMBER
            "string", "plaintext" -> return FormFieldKind.TEXT
        }

        // Offline fallback using observed values when API metadata isn't available yet
        val inferredFilterKind = WorkItemFilterPolicy.inferKindFromObservedValues(observedValues)
        return when (inferredFilterKind) {
            WorkItemFilterModels.FilterFieldKind.BOOLEAN -> FormFieldKind.BOOLEAN
            WorkItemFilterModels.FilterFieldKind.DATE_TIME -> FormFieldKind.DATE_TIME
            WorkItemFilterModels.FilterFieldKind.NUMBER -> FormFieldKind.NUMBER
            WorkItemFilterModels.FilterFieldKind.IDENTITY -> FormFieldKind.IDENTITY
            WorkItemFilterModels.FilterFieldKind.PICKLIST -> FormFieldKind.PICKLIST
            else -> FormFieldKind.TEXT
        }
    }

    /**
     * Builds the deduplicated, type-aware catalog of editable form fields for a project.
     * Built-in editable fields appear first, followed by custom fields sorted alphabetically.
     */
    fun buildAvailableFormFields(
        projectFieldMetadata: List<RawFieldMetadata>,
        observedCustomFieldRefs: Collection<String>,
        savedPinnedRefs: Collection<String> = emptyList(),
        observedValuesByRefLower: Map<String, Collection<String>> = emptyMap()
    ): List<FormFieldDefinition> {
        val builtInMap = LinkedHashMap<String, FormFieldDefinition>()
        val customMap = LinkedHashMap<String, FormFieldDefinition>()

        fun registerCandidate(
            refName: String,
            displayName: String?,
            fieldType: String?,
            isIdentity: Boolean,
            isPicklist: Boolean,
            isReadOnly: Boolean
        ) {
            val cleanRef = WorkItemFilterPolicy.sanitizeReferenceName(refName) ?: return
            val lower = cleanRef.lowercase()
            if (lower in builtInMap || lower in customMap) return
            if (!isEditableFormField(
                    referenceName = cleanRef,
                    fieldType = fieldType,
                    isIdentity = isIdentity,
                    isPicklist = isPicklist,
                    isReadOnly = isReadOnly
                )
            ) {
                return
            }
            val isCustom = WorkItemFilterPolicy.isCustomReferenceName(cleanRef)
            val defaultBuiltIn = DEFAULT_BUILT_IN_BY_LOWER[lower]
            val kind = resolveFormFieldKind(
                referenceName = cleanRef,
                fieldType = fieldType ?: defaultBuiltIn?.rawFieldType,
                isIdentity = isIdentity,
                isPicklist = isPicklist,
                observedValues = observedValuesByRefLower[lower].orEmpty()
            )
            val resolvedName = when {
                !displayName.isNullOrBlank() -> WorkItemFilterPolicy.sanitizeDisplayName(displayName, cleanRef)
                defaultBuiltIn != null -> defaultBuiltIn.displayName
                else -> WorkItemFilterPolicy.sanitizeDisplayName(null, cleanRef)
            }
            val def = FormFieldDefinition(
                referenceName = cleanRef,
                displayName = resolvedName,
                isCustom = isCustom,
                kind = kind,
                rawFieldType = fieldType?.trim()?.takeIf { it.isNotEmpty() } ?: defaultBuiltIn?.rawFieldType,
                isInteger = isIntegerField(cleanRef, fieldType ?: defaultBuiltIn?.rawFieldType)
            )
            if (isCustom) {
                customMap[lower] = def
            } else {
                builtInMap[lower] = def
            }
        }

        // 1. Authoritative project fields from Azure DevOps API.
        for (meta in projectFieldMetadata) {
            registerCandidate(
                refName = meta.referenceName,
                displayName = meta.displayName,
                fieldType = meta.fieldType,
                isIdentity = meta.isIdentity,
                isPicklist = meta.isPicklist,
                isReadOnly = meta.isReadOnly
            )
        }

        // 2. If API metadata has not loaded yet, include standard built-in editable fields.
        if (projectFieldMetadata.isEmpty()) {
            for (defaultField in DEFAULT_EDITABLE_BUILT_IN_DEFINITIONS) {
                builtInMap.putIfAbsent(defaultField.referenceName.lowercase(), defaultField)
            }
        }

        // 3. Editable fields observed directly on loaded work items.
        for (ref in observedCustomFieldRefs) {
            registerCandidate(
                refName = ref,
                displayName = null,
                fieldType = null,
                isIdentity = false,
                isPicklist = false,
                isReadOnly = false
            )
        }

        // 4. Preserve previously pinned fields even before metadata finishes loading.
        for (pinnedRef in savedPinnedRefs) {
            registerCandidate(
                refName = pinnedRef,
                displayName = null,
                fieldType = null,
                isIdentity = false,
                isPicklist = false,
                isReadOnly = false
            )
        }

        val priorityOrder = DEFAULT_EDITABLE_BUILT_IN_DEFINITIONS
            .mapIndexed { idx, def -> def.referenceName.lowercase() to idx }
            .toMap()
        val sortedBuiltIns = builtInMap.values.sortedWith(
            compareBy<FormFieldDefinition>(
                { priorityOrder[it.referenceName.lowercase()] ?: Int.MAX_VALUE },
                { it.displayName.lowercase() }
            )
        )
        val sortedCustom = customMap.values.sortedBy { it.displayName.lowercase() }

        return sortedBuiltIns + sortedCustom
    }

    /**
     * Resolves which extra fields should be visible in a form:
     * - Pinned project fields appear first in the user's saved order (`isPinned = true`).
     * - When [includePopulatedItemFields] is true (Detail view), any other editable field that
     *   already has a non-blank value on the work item appears below (`isPinned = false`).
     */
    fun resolveVisibleFormFields(
        availableFields: List<FormFieldDefinition>,
        pinnedRefs: List<String>,
        itemFieldValues: Map<String, String> = emptyMap(),
        includePopulatedItemFields: Boolean = false
    ): List<VisibleFormField> {
        val availableByLower = availableFields.associateBy { it.referenceName.lowercase() }
        val seen = HashSet<String>()
        val result = ArrayList<VisibleFormField>()

        for (rawRef in pinnedRefs) {
            if (result.size >= MAX_PINNED_FORM_FIELDS_PER_PROJECT) break
            val clean = WorkItemFilterPolicy.sanitizeReferenceName(rawRef) ?: continue
            val lower = clean.lowercase()
            if (!seen.add(lower)) continue
            val def = availableByLower[lower] ?: buildFallbackDefinition(clean) ?: continue
            result.add(VisibleFormField(definition = def, isPinned = true))
        }

        if (includePopulatedItemFields && itemFieldValues.isNotEmpty()) {
            val extraPopulated = ArrayList<FormFieldDefinition>()
            for ((rawRef, rawVal) in itemFieldValues) {
                if (rawVal.trim().isEmpty()) continue
                val clean = WorkItemFilterPolicy.sanitizeReferenceName(rawRef) ?: continue
                val lower = clean.lowercase()
                if (!seen.add(lower)) continue
                val def = availableByLower[lower] ?: buildFallbackDefinition(clean, listOf(rawVal)) ?: continue
                extraPopulated.add(def)
            }
            extraPopulated
                .sortedBy { it.displayName.lowercase() }
                .forEach { def ->
                    result.add(VisibleFormField(definition = def, isPinned = false))
                }
        }

        return result
    }

    private fun buildFallbackDefinition(
        cleanRef: String,
        observedValues: Collection<String> = emptyList()
    ): FormFieldDefinition? {
        if (!isEditableFormField(cleanRef)) return null
        val lower = cleanRef.lowercase()
        DEFAULT_BUILT_IN_BY_LOWER[lower]?.let { return it }
        return FormFieldDefinition(
            referenceName = cleanRef,
            displayName = WorkItemFilterPolicy.sanitizeDisplayName(null, cleanRef),
            isCustom = WorkItemFilterPolicy.isCustomReferenceName(cleanRef),
            kind = resolveFormFieldKind(cleanRef, observedValues = observedValues),
            isInteger = isIntegerField(cleanRef)
        )
    }

    fun normalizeSavedFormFieldRefs(rawRefs: Collection<String>): List<String> {
        val seen = HashSet<String>()
        val cleanList = ArrayList<String>()
        for (raw in rawRefs) {
            if (cleanList.size >= MAX_PINNED_FORM_FIELDS_PER_PROJECT) break
            val clean = WorkItemFilterPolicy.sanitizeReferenceName(raw) ?: continue
            val lower = clean.lowercase()
            if (seen.add(lower) && isEditableFormField(clean)) {
                cleanList.add(clean)
            }
        }
        return cleanList
    }

    fun toggleFormFieldRef(
        currentRefs: List<String>,
        referenceName: String
    ): Pair<List<String>, Boolean> {
        val clean = WorkItemFilterPolicy.sanitizeReferenceName(referenceName) ?: return currentRefs to false
        if (!isEditableFormField(clean)) return currentRefs to false
        val targetLower = clean.lowercase()
        val exists = currentRefs.any { it.equals(targetLower, ignoreCase = true) }
        return if (exists) {
            currentRefs.filterNot { it.equals(targetLower, ignoreCase = true) } to false
        } else {
            val next = if (currentRefs.size >= MAX_PINNED_FORM_FIELDS_PER_PROJECT) {
                currentRefs
            } else {
                currentRefs + clean
            }
            next to true
        }
    }

    /**
     * Merges Priority (`Microsoft.VSTS.Common.Priority`) with [customFields] into a single editable
     * field map keyed by canonical reference name so form editors handle all extra fields uniformly.
     */
    fun extractEditableValuesMap(
        priority: Int?,
        customFields: Map<String, String>
    ): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        if (priority != null) {
            result[WorkItemFilterPolicy.FIELD_PRIORITY] = priority.toString()
        }
        for ((rawRef, rawVal) in customFields) {
            val cleanRef = WorkItemFilterPolicy.sanitizeReferenceName(rawRef) ?: continue
            val lower = cleanRef.lowercase()
            if (lower == WorkItemFilterPolicy.FIELD_PRIORITY.lowercase()) {
                if (priority == null && rawVal.isNotBlank()) {
                    result[WorkItemFilterPolicy.FIELD_PRIORITY] = rawVal.trim()
                }
                continue
            }
            if (!isEditableFormField(cleanRef)) continue
            val trimmed = rawVal.trim()
            if (trimmed.isNotEmpty()) {
                result[cleanRef] = trimmed
            }
        }
        return result
    }

    /**
     * Splits an updated editable field map back into `(priority, updatedCustomFields)`,
     * preserving any non-editable read-only filter fields (like CreatedBy) already on the item.
     */
    fun applyEditableValuesToItemFields(
        existingCustomFields: Map<String, String>,
        updatedEditableValues: Map<String, String>
    ): Pair<Int?, Map<String, String>> {
        var resolvedPriority: Int? = null
        val nextCustom = LinkedHashMap<String, String>()

        // Preserve non-editable filter fields (e.g. System.CreatedBy, System.Reason) intact.
        for ((rawRef, rawVal) in existingCustomFields) {
            val cleanRef = WorkItemFilterPolicy.sanitizeReferenceName(rawRef) ?: continue
            if (!isEditableFormField(cleanRef)) {
                nextCustom[cleanRef] = rawVal
            }
        }

        for ((rawRef, rawVal) in updatedEditableValues) {
            val cleanRef = WorkItemFilterPolicy.sanitizeReferenceName(rawRef) ?: continue
            val lower = cleanRef.lowercase()
            val trimmed = rawVal.trim()
            if (trimmed.isEmpty()) continue
            if (lower == WorkItemFilterPolicy.FIELD_PRIORITY.lowercase()) {
                resolvedPriority = trimmed.toIntOrNull()
                    ?: trimmed.toDoubleOrNull()?.takeIf { it.isFinite() }?.toInt()
                continue
            }
            if (!isEditableFormField(cleanRef)) continue
            nextCustom[cleanRef] = trimmed
        }

        return resolvedPriority to nextCustom
    }

    /**
     * Sanitizes user input for an editable form field at the boundary.
     * Strips HTML tags and disallowed control characters, and enforces safe length bounds.
     */
    fun sanitizeFormFieldValue(
        rawValue: String?,
        kind: FormFieldKind
    ): String? {
        if (rawValue.isNullOrBlank()) return null
        return when (kind) {
            FormFieldKind.TEXT -> {
                val cleaned = rawValue
                    .replace(HTML_TAG_REGEX, " ")
                    .replace(NON_NEWLINE_CONTROL_CHARS_REGEX, "")
                    .trim()
                if (cleaned.isEmpty()) null
                else cleaned.take(MAX_FORM_TEXT_VALUE_LENGTH).trimEnd()
            }
            FormFieldKind.BOOLEAN -> {
                when (rawValue.trim().lowercase()) {
                    "true", "yes", "1" -> "True"
                    "false", "no", "0" -> "False"
                    else -> null
                }
            }
            FormFieldKind.NUMBER -> {
                val parsed = rawValue.trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
                WorkItemFilterPolicy.formatCleanNumber(parsed)
            }
            FormFieldKind.DATE_TIME -> {
                val epochDay = WorkItemFilterDateUtils.parseIsoDateToEpochDay(rawValue) ?: return null
                "${WorkItemFilterDateUtils.formatEpochDayToIso(epochDay)}T00:00:00Z"
            }
            FormFieldKind.PICKLIST,
            FormFieldKind.IDENTITY -> {
                val cleaned = rawValue
                    .replace(HTML_TAG_REGEX, " ")
                    .replace(SINGLE_LINE_CONTROL_CHARS_REGEX, " ")
                    .replace(WHITESPACE_RUN_REGEX, " ")
                    .trim()
                if (cleaned.isEmpty()) null else cleaned.take(240).trimEnd()
            }
        }
    }

    /**
     * Validates a draft text value entered by the user. Returns a human-readable error message or null if valid.
     */
    fun validateDraftValue(
        field: FormFieldDefinition,
        rawValue: String
    ): String? {
        val trimmed = rawValue.trim()
        if (trimmed.isEmpty()) return null
        return when (field.kind) {
            FormFieldKind.NUMBER -> {
                val number = trimmed.toDoubleOrNull()
                if (number == null || !number.isFinite()) {
                    "Enter a valid number"
                } else if (field.isInteger && abs(number - number.toLong().toDouble()) > 1e-9) {
                    "Enter a whole number"
                } else {
                    null
                }
            }
            FormFieldKind.PICKLIST -> {
                if (field.isInteger) {
                    val intVal = trimmed.toIntOrNull()
                    if (intVal == null) "Enter a whole number" else null
                } else {
                    null
                }
            }
            FormFieldKind.DATE_TIME -> {
                if (WorkItemFilterDateUtils.parseIsoDateToEpochDay(trimmed) == null) {
                    "Select a valid date"
                } else {
                    null
                }
            }
            FormFieldKind.BOOLEAN -> {
                val lower = trimmed.lowercase()
                if (lower !in setOf("true", "false", "yes", "no")) "Select Yes or No" else null
            }
            FormFieldKind.IDENTITY,
            FormFieldKind.TEXT -> null
        }
    }

    /**
     * Converts a validated field value into the strict typed Azure DevOps JSON Patch value.
     * Returns [FieldPatchValue.Remove] when cleared, or `null` if the referenceName is unsafe or value invalid.
     */
    fun toJsonPatchValue(
        referenceName: String,
        kind: FormFieldKind,
        isInteger: Boolean,
        rawValue: String?,
        resolveIdentity: (String) -> String? = { null }
    ): FieldPatchValue? {
        val cleanRef = WorkItemFilterPolicy.sanitizeReferenceName(referenceName) ?: return null
        if (!isEditableFormField(cleanRef)) return null

        val trimmed = rawValue?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            return FieldPatchValue.Remove
        }

        return when (kind) {
            FormFieldKind.BOOLEAN -> {
                when (trimmed.lowercase()) {
                    "true", "yes", "1" -> FieldPatchValue.Set(true)
                    "false", "no", "0" -> FieldPatchValue.Set(false)
                    else -> null
                }
            }
            FormFieldKind.NUMBER -> {
                val parsed = trimmed.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
                if (isInteger) {
                    val longVal = parsed.toLong()
                    if (abs(parsed - longVal.toDouble()) > 1e-9) return null
                    if (longVal in Int.MIN_VALUE..Int.MAX_VALUE) {
                        FieldPatchValue.Set(longVal.toInt())
                    } else {
                        FieldPatchValue.Set(longVal)
                    }
                } else {
                    val longVal = parsed.toLong()
                    if (abs(parsed - longVal.toDouble()) < 1e-9 && longVal in Int.MIN_VALUE..Int.MAX_VALUE) {
                        FieldPatchValue.Set(longVal.toInt())
                    } else {
                        FieldPatchValue.Set(parsed)
                    }
                }
            }
            FormFieldKind.DATE_TIME -> {
                val epochDay = WorkItemFilterDateUtils.parseIsoDateToEpochDay(trimmed) ?: return null
                FieldPatchValue.Set("${WorkItemFilterDateUtils.formatEpochDayToIso(epochDay)}T00:00:00Z")
            }
            FormFieldKind.IDENTITY -> {
                if (trimmed.equals("Unassigned", ignoreCase = true)) {
                    FieldPatchValue.Remove
                } else {
                    val sanitized = sanitizeFormFieldValue(trimmed, FormFieldKind.IDENTITY) ?: return null
                    val resolved = resolveIdentity(sanitized)?.trim()?.takeIf { it.isNotEmpty() } ?: sanitized
                    FieldPatchValue.Set(resolved)
                }
            }
            FormFieldKind.PICKLIST -> {
                val sanitized = sanitizeFormFieldValue(trimmed, FormFieldKind.PICKLIST) ?: return null
                if (isInteger) {
                    val intVal = sanitized.toIntOrNull()
                    if (intVal != null) FieldPatchValue.Set(intVal) else FieldPatchValue.Set(sanitized)
                } else {
                    FieldPatchValue.Set(sanitized)
                }
            }
            FormFieldKind.TEXT -> {
                val sanitized = sanitizeFormFieldValue(trimmed, FormFieldKind.TEXT) ?: return null
                FieldPatchValue.Set(sanitized)
            }
        }
    }

    /**
     * Builds the ordered, deduplicated list of selectable suggestions for a Picklist or Identity field.
     */
    fun buildSelectableOptions(
        field: FormFieldDefinition,
        observedValues: Collection<String>,
        knownPeople: Collection<String> = emptyList()
    ): List<String> {
        val seen = HashSet<String>()
        val result = ArrayList<String>()

        fun addIfNew(raw: String?) {
            val clean = raw?.trim().orEmpty()
            if (clean.isEmpty()) return
            if (clean.equals("All", ignoreCase = true) || clean.equals("Unassigned", ignoreCase = true)) return
            if (seen.add(clean.lowercase())) {
                result.add(clean)
            }
        }

        if (field.kind == FormFieldKind.IDENTITY) {
            knownPeople.forEach(::addIfNew)
            observedValues.forEach(::addIfNew)
            return result.sortedBy { it.lowercase() }
        }

        val defaults = DEFAULT_PICKLIST_OPTIONS_BY_REF_LOWER[field.referenceName.lowercase()].orEmpty()
        defaults.forEach(::addIfNew)
        observedValues
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .sortedBy { it.lowercase() }
            .forEach(::addIfNew)
        return result
    }

    /**
     * Formats an ISO-8601 date string (`YYYY-MM-DD` or UTC timestamp) as `MMM d, yyyy` for form display.
     */
    fun formatDateForFormDisplay(rawIso: String?): String {
        val epochDay = WorkItemFilterDateUtils.parseIsoDateToEpochDay(rawIso) ?: return rawIso?.trim().orEmpty()
        val (year, month, day) = WorkItemFilterDateUtils.civilFromDays(epochDay)
        val shortMonths = arrayOf(
            "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
        )
        val monthLabel = shortMonths[(month - 1).coerceIn(0, 11)]
        return "$monthLabel $day, $year"
    }

    fun formatBooleanForDisplay(rawValue: String?): Boolean? {
        return when (rawValue?.trim()?.lowercase()) {
            "true", "yes", "1" -> true
            "false", "no", "0" -> false
            else -> null
        }
    }
}
