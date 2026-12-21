package com.example.domain

/**
 * Pure Kotlin domain models for type-aware Azure DevOps work item filters.
 * Independent of Android, Compose, Retrofit, and storage libraries.
 */
object WorkItemFilterModels {

    /** Semantic filter categories recognized from Azure DevOps field definitions and values. */
    enum class FilterFieldKind {
        IDENTITY,
        AREA_PATH,
        ITERATION_PATH,
        TAGS,
        PICKLIST,
        BOOLEAN,
        NUMBER,
        DATE_TIME
    }

    data class FilterFieldDefinition(
        val referenceName: String,
        val displayName: String,
        val isCustom: Boolean,
        val kind: FilterFieldKind,
        val rawFieldType: String? = null
    )

    data class RawFieldMetadata(
        val referenceName: String,
        val displayName: String,
        val fieldType: String? = null,
        val isIdentity: Boolean = false,
        val isPicklist: Boolean = false,
        val picklistId: String? = null,
        val isReadOnly: Boolean = false
    )

    data class FilterFieldValueOptions(
        val values: List<String> = emptyList(),
        val hasUnsetItems: Boolean = false
    )

    enum class BooleanFilterOption {
        YES,
        NO,
        NOT_SET
    }

    enum class DateFilterPreset {
        TODAY,
        LAST_7_DAYS,
        LAST_30_DAYS,
        THIS_MONTH
    }

    /** Type-safe active filter criteria for any non-hierarchy customizable field. */
    sealed interface FieldFilterValue {
        val isActive: Boolean

        data class MultiSelect(
            val selectedValues: Set<String>
        ) : FieldFilterValue {
            override val isActive: Boolean get() = selectedValues.isNotEmpty()
        }

        data class BooleanChoice(
            val option: BooleanFilterOption
        ) : FieldFilterValue {
            override val isActive: Boolean get() = true
        }

        data class NumberFilter(
            val exactValue: Double? = null,
            val minValue: Double? = null,
            val maxValue: Double? = null,
            val includeNotSet: Boolean = false
        ) : FieldFilterValue {
            override val isActive: Boolean
                get() = exactValue != null || minValue != null || maxValue != null || includeNotSet
        }

        data class DateFilter(
            val preset: DateFilterPreset? = null,
            val startEpochDay: Long? = null,
            val endEpochDay: Long? = null,
            val includeNotSet: Boolean = false
        ) : FieldFilterValue {
            override val isActive: Boolean
                get() = preset != null || startEpochDay != null || endEpochDay != null || includeNotSet
        }
    }

    data class ChipFormatLabels(
        val notSet: String = "Not Set",
        val unassigned: String = "Unassigned",
        val yes: String = "Yes",
        val no: String = "No",
        val today: String = "Today",
        val last7Days: String = "Last 7d",
        val last30Days: String = "Last 30d",
        val thisMonth: String = "This month",
        val fromPrefix: String = "From",
        val untilPrefix: String = "Until"
    )
}
