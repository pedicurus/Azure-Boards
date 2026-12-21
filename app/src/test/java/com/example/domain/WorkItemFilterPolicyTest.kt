package com.example.domain

import com.example.domain.WorkItemFilterModels.BooleanFilterOption
import com.example.domain.WorkItemFilterModels.DateFilterPreset
import com.example.domain.WorkItemFilterModels.FieldFilterValue
import com.example.domain.WorkItemFilterModels.FilterFieldDefinition
import com.example.domain.WorkItemFilterModels.FilterFieldKind
import com.example.domain.WorkItemFilterModels.RawFieldMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkItemFilterPolicyTest {

    @Test
    fun `sanitizeReferenceName and sanitizePicklistId reject unsafe or injected identifiers`() {
        assertEquals("Custom.Customer", WorkItemFilterPolicy.sanitizeReferenceName("  Custom.Customer  "))
        assertEquals("System.Tags", WorkItemFilterPolicy.sanitizeReferenceName("System.Tags"))
        assertNull(WorkItemFilterPolicy.sanitizeReferenceName("../Custom.Customer"))
        assertNull(WorkItemFilterPolicy.sanitizeReferenceName("Custom.Name' OR 1=1"))
        assertNull(WorkItemFilterPolicy.sanitizeReferenceName("Custom.Bad\nField"))
        assertNull(WorkItemFilterPolicy.sanitizeReferenceName("   "))

        assertEquals(
            "12345678-1234-1234-1234-1234567890ab",
            WorkItemFilterPolicy.sanitizePicklistId("  12345678-1234-1234-1234-1234567890ab ")
        )
        assertNull(WorkItemFilterPolicy.sanitizePicklistId("not-a-uuid"))
        assertNull(WorkItemFilterPolicy.sanitizePicklistId("../../../etc/passwd"))
    }

    @Test
    fun `sanitizeDisplayName and sanitizeFieldValue strip HTML tags and control chars`() {
        assertEquals(
            "Alert Customer",
            WorkItemFilterPolicy.sanitizeDisplayName("<b>Alert</b>\u0007  Customer", "Custom.Customer")
        )
        assertEquals(
            "Enterprise Tier",
            WorkItemFilterPolicy.sanitizeFieldValue("<script>Enterprise</script>\n\tTier")
        )
        val veryLong = "A".repeat(200)
        assertEquals(120, WorkItemFilterPolicy.sanitizeFieldValue(veryLong)?.length)
    }

    @Test
    fun `isFilterableField excludes free-text fields while keeping picklists identities dates and numbers`() {
        assertTrue(WorkItemFilterPolicy.isFilterableField("System.AssignedTo", "string"))
        assertTrue(WorkItemFilterPolicy.isFilterableField("System.Tags", "plainText"))
        assertTrue(WorkItemFilterPolicy.isFilterableField("System.Reason", "string"))
        assertTrue(WorkItemFilterPolicy.isFilterableField("Microsoft.VSTS.Common.Severity", "string"))
        assertTrue(WorkItemFilterPolicy.isFilterableField("System.CreatedDate", "dateTime"))
        assertTrue(WorkItemFilterPolicy.isFilterableField("Microsoft.VSTS.Scheduling.DueDate", "dateTime"))
        assertTrue(WorkItemFilterPolicy.isFilterableField("Custom.TargetDate", "dateTime"))
        assertTrue(WorkItemFilterPolicy.isFilterableField("Custom.IsEscalated", "boolean"))
        assertTrue(WorkItemFilterPolicy.isFilterableField("Custom.Region", "string", isPicklist = true))
        assertTrue(WorkItemFilterPolicy.isFilterableField("Custom.Owner", "string", isIdentity = true))

        // Free-text fields (non-picklist, non-identity string/plainText) must be excluded.
        assertFalse(WorkItemFilterPolicy.isFilterableField("Custom.Customer", "string"))
        assertFalse(WorkItemFilterPolicy.isFilterableField("Custom.PlainNotes", "plainText"))
        assertFalse(WorkItemFilterPolicy.isFilterableField("Microsoft.VSTS.Build.FoundIn", "string"))

        // Fixed board controls and unfilterable/internal fields remain excluded.
        assertFalse(WorkItemFilterPolicy.isFilterableField("System.WorkItemType"))
        assertFalse(WorkItemFilterPolicy.isFilterableField("System.State"))
        assertFalse(WorkItemFilterPolicy.isFilterableField("System.History"))
        assertFalse(WorkItemFilterPolicy.isFilterableField("System.AuthorizedDate", "dateTime"))
        assertFalse(WorkItemFilterPolicy.isFilterableField("WEF_98A1B2_Kanban.Column"))
        assertFalse(WorkItemFilterPolicy.isFilterableField("Custom.RichNotes", "html"))
        assertFalse(WorkItemFilterPolicy.isFilterableField("Custom.ExternalId", "guid"))
        assertFalse(WorkItemFilterPolicy.isFilterableField("Custom.AuditLog", "history"))
    }

    @Test
    fun `resolveFieldKind classifies structured fields and returns null for free-text`() {
        // Layer 1: Built-in Azure DevOps semantics
        assertEquals(FilterFieldKind.IDENTITY, WorkItemFilterPolicy.resolveFieldKind("System.AssignedTo", "string"))
        assertEquals(FilterFieldKind.IDENTITY, WorkItemFilterPolicy.resolveFieldKind("System.CreatedBy", "string"))
        assertEquals(FilterFieldKind.AREA_PATH, WorkItemFilterPolicy.resolveFieldKind("System.AreaPath", "treePath"))
        assertEquals(FilterFieldKind.ITERATION_PATH, WorkItemFilterPolicy.resolveFieldKind("System.IterationPath", "treePath"))
        assertEquals(FilterFieldKind.TAGS, WorkItemFilterPolicy.resolveFieldKind("System.Tags", "plainText"))
        assertEquals(FilterFieldKind.PICKLIST, WorkItemFilterPolicy.resolveFieldKind("Microsoft.VSTS.Common.Priority", "integer"))
        assertEquals(FilterFieldKind.PICKLIST, WorkItemFilterPolicy.resolveFieldKind("System.Reason", "string"))
        assertEquals(FilterFieldKind.NUMBER, WorkItemFilterPolicy.resolveFieldKind("Microsoft.VSTS.Scheduling.StoryPoints", "double"))
        assertEquals(FilterFieldKind.DATE_TIME, WorkItemFilterPolicy.resolveFieldKind("System.CreatedDate", "dateTime"))
        assertEquals(FilterFieldKind.DATE_TIME, WorkItemFilterPolicy.resolveFieldKind("Microsoft.VSTS.Scheduling.DueDate", "dateTime"))

        // Layer 2: Official Azure DevOps Fields API metadata flags & FieldType enum
        assertEquals(
            FilterFieldKind.IDENTITY,
            WorkItemFilterPolicy.resolveFieldKind("Custom.ProductOwner", fieldType = "string", isIdentity = true)
        )
        assertEquals(
            FilterFieldKind.PICKLIST,
            WorkItemFilterPolicy.resolveFieldKind("Custom.Region", fieldType = "string", isPicklist = true)
        )
        assertEquals(
            FilterFieldKind.PICKLIST,
            WorkItemFilterPolicy.resolveFieldKind("Custom.Tier", fieldType = "picklistString")
        )
        assertEquals(
            FilterFieldKind.PICKLIST,
            WorkItemFilterPolicy.resolveFieldKind("Custom.RankLevel", fieldType = "picklistInteger")
        )
        assertEquals(
            FilterFieldKind.BOOLEAN,
            WorkItemFilterPolicy.resolveFieldKind("Custom.IsEscalated", fieldType = "boolean")
        )
        assertEquals(
            FilterFieldKind.NUMBER,
            WorkItemFilterPolicy.resolveFieldKind("Custom.EstimatedCost", fieldType = "double")
        )
        assertEquals(
            FilterFieldKind.DATE_TIME,
            WorkItemFilterPolicy.resolveFieldKind("Custom.LaunchDate", fieldType = "dateTime")
        )
        assertNull(WorkItemFilterPolicy.resolveFieldKind("Custom.Customer", fieldType = "string"))
        assertNull(WorkItemFilterPolicy.resolveFieldKind("Custom.Summary", fieldType = "plainText"))

        // Layer 3: Offline fallback from observed values
        assertEquals(
            FilterFieldKind.BOOLEAN,
            WorkItemFilterPolicy.resolveFieldKind("Custom.OfflineFlag", observedValues = listOf("True", "False"))
        )
        assertEquals(
            FilterFieldKind.DATE_TIME,
            WorkItemFilterPolicy.resolveFieldKind(
                "Custom.OfflineDate",
                observedValues = listOf("2026-05-01T10:30:00Z", "2026-05-14")
            )
        )
        assertEquals(
            FilterFieldKind.NUMBER,
            WorkItemFilterPolicy.resolveFieldKind("Custom.OfflineScore", observedValues = listOf("1", "2.5", "10"))
        )
        assertNull(
            WorkItemFilterPolicy.resolveFieldKind("Custom.OfflineNotes", observedValues = listOf("Contoso", "Fabrikam"))
        )
    }

    @Test
    fun `extractExtraFilterableFields handles dates strings numbers booleans identities and skips noise`() {
        val rawFields: Map<String, Any?> = mapOf(
            "System.Title" to "Should be skipped",
            "System.AssignedTo" to mapOf("displayName" to "Alice"),
            "System.CreatedDate" to "2026-05-10T08:00:00Z",
            "System.CreatedBy" to mapOf("displayName" to "Bob Smith", "uniqueName" to "bob@contoso.com"),
            "System.Reason" to "New",
            "Microsoft.VSTS.Scheduling.DueDate" to "2026-06-01T00:00:00Z",
            "WEF_ABC_Kanban.Column" to "Doing",
            "Custom.Region" to "<b>EMEA</b>",
            "Custom.ReleaseNumber" to 42.0,
            "Custom.IsEscalated" to true,
            "Custom.LaunchDate" to "2026-07-15T12:00:00Z",
            "Custom.Bad'Key" to "Injected"
        )

        val extracted = WorkItemFilterPolicy.extractExtraFilterableFields(rawFields)

        assertEquals("Bob Smith", extracted["System.CreatedBy"])
        assertEquals("New", extracted["System.Reason"])
        assertEquals("2026-06-01T00:00:00Z", extracted["Microsoft.VSTS.Scheduling.DueDate"])
        assertEquals("EMEA", extracted["Custom.Region"])
        assertEquals("42", extracted["Custom.ReleaseNumber"])
        assertEquals("True", extracted["Custom.IsEscalated"])
        assertEquals("2026-07-15T12:00:00Z", extracted["Custom.LaunchDate"])
        assertFalse(extracted.containsKey("System.Title"))
        assertFalse(extracted.containsKey("System.AssignedTo"))
        assertFalse(extracted.containsKey("System.CreatedDate"))
        assertFalse(extracted.containsKey("WEF_ABC_Kanban.Column"))
        assertFalse(extracted.containsKey("Custom.Bad'Key"))
    }

    @Test
    fun `buildAvailableFilterFields excludes free-text fields and stale free-text saves while keeping picklists`() {
        val catalog = WorkItemFilterPolicy.buildAvailableFilterFields(
            projectFieldMetadata = listOf(
                RawFieldMetadata("Custom.FreeTextNotes", "Free Text Notes", "string"),
                RawFieldMetadata("Custom.Region", "Region", "string", isPicklist = true),
                RawFieldMetadata("Custom.Owner", "Owner", "string", isIdentity = true),
                RawFieldMetadata("Custom.IsUrgent", "Is Urgent", "boolean"),
                RawFieldMetadata("Custom.Budget", "Budget", "double"),
                RawFieldMetadata("Custom.LaunchDate", "Launch Date", "dateTime"),
                RawFieldMetadata("Custom.HtmlNotes", "Notes", "html"),
                RawFieldMetadata("Microsoft.VSTS.Common.Severity", "Severity", "string")
            ),
            observedCustomFieldRefs = listOf("Custom.ReleaseTrack", "Custom.FreeTextNotes", "Custom.ObservedPlainText"),
            savedActiveFilterRefs = listOf("Custom.StaleSavedFreeText", "Custom.Region"),
            observedValuesByRefLower = mapOf(
                "custom.releasetrack" to listOf("1", "2"),
                "custom.observedplaintext" to listOf("Alpha", "Beta")
            )
        )

        assertEquals(WorkItemFilterPolicy.FIELD_ASSIGNED_TO, catalog[0].referenceName)
        assertEquals(FilterFieldKind.IDENTITY, catalog[0].kind)
        assertTrue(catalog.any { it.referenceName == "System.CreatedDate" && it.kind == FilterFieldKind.DATE_TIME })
        assertTrue(catalog.any { it.referenceName == "Microsoft.VSTS.Common.Severity" && it.kind == FilterFieldKind.PICKLIST })
        assertEquals(FilterFieldKind.PICKLIST, catalog.first { it.referenceName == "Custom.Region" }.kind)
        assertEquals(FilterFieldKind.IDENTITY, catalog.first { it.referenceName == "Custom.Owner" }.kind)
        assertEquals(FilterFieldKind.BOOLEAN, catalog.first { it.referenceName == "Custom.IsUrgent" }.kind)
        assertEquals(FilterFieldKind.NUMBER, catalog.first { it.referenceName == "Custom.Budget" }.kind)
        assertEquals(FilterFieldKind.DATE_TIME, catalog.first { it.referenceName == "Custom.LaunchDate" }.kind)
        assertEquals(FilterFieldKind.NUMBER, catalog.first { it.referenceName == "Custom.ReleaseTrack" }.kind)

        assertFalse(catalog.any { it.referenceName == "Custom.FreeTextNotes" })
        assertFalse(catalog.any { it.referenceName == "Custom.ObservedPlainText" })
        assertFalse(catalog.any { it.referenceName == "Custom.StaleSavedFreeText" })
        assertFalse(catalog.any { it.referenceName == "Custom.HtmlNotes" })

        val resolvedActive = WorkItemFilterPolicy.resolveActiveFilterFields(
            availableFields = catalog,
            savedRefs = listOf("System.AssignedTo", "Custom.Region", "Custom.StaleSavedFreeText")
        )
        assertEquals(
            listOf("System.AssignedTo", "Custom.Region"),
            resolvedActive.map { it.referenceName }
        )
    }

    @Test
    fun `sanitizeFieldFilterValue normalizes reversed bounds rejects NaN and strips unsafe values`() {
        val badNumber = WorkItemFilterPolicy.sanitizeFieldFilterValue(
            FieldFilterValue.NumberFilter(exactValue = Double.NaN)
        )
        assertNull(badNumber)

        val reversedNumber = WorkItemFilterPolicy.sanitizeFieldFilterValue(
            FieldFilterValue.NumberFilter(minValue = 20.0, maxValue = 5.0)
        ) as FieldFilterValue.NumberFilter
        assertEquals(5.0, reversedNumber.minValue!!, 0.0)
        assertEquals(20.0, reversedNumber.maxValue!!, 0.0)

        val sanitizedMulti = WorkItemFilterPolicy.sanitizeFieldFilterValue(
            FieldFilterValue.MultiSelect(setOf("<b>EMEA</b>\u0000", WorkItemFilterPolicy.VALUE_NOT_SET))
        ) as FieldFilterValue.MultiSelect
        assertEquals(setOf("EMEA", WorkItemFilterPolicy.VALUE_NOT_SET), sanitizedMulti.selectedValues)

        val reversedDates = WorkItemFilterPolicy.sanitizeFieldFilterValue(
            FieldFilterValue.DateFilter(startEpochDay = 20_500L, endEpochDay = 20_400L)
        ) as FieldFilterValue.DateFilter
        assertEquals(20_400L, reversedDates.startEpochDay)
        assertEquals(20_500L, reversedDates.endEpochDay)

        val outOfRangeDate = WorkItemFilterPolicy.sanitizeFieldFilterValue(
            FieldFilterValue.DateFilter(startEpochDay = Long.MAX_VALUE)
        )
        assertNull(outOfRangeDate)
    }

    @Test
    fun `matchesTypedFilters evaluates MultiSelect People Picklists and Tags with Unassigned and Not Set`() {
        val filters = mapOf<String, FieldFilterValue>(
            WorkItemFilterPolicy.FIELD_ASSIGNED_TO to FieldFilterValue.MultiSelect(
                setOf("Alice", WorkItemFilterPolicy.VALUE_NOT_SET)
            ),
            WorkItemFilterPolicy.FIELD_TAGS to FieldFilterValue.MultiSelect(setOf("Urgent", "Backend")),
            "Custom.Region" to FieldFilterValue.MultiSelect(setOf("EMEA", WorkItemFilterPolicy.VALUE_NOT_SET))
        )

        assertTrue(
            WorkItemFilterPolicy.matchesTypedFilters(
                activeFilters = filters,
                assignedToNameLower = "alice",
                isUnassigned = false,
                tagsLower = listOf("urgent"),
                priority = 1,
                createdDate = null,
                changedDate = null,
                customFieldsLower = mapOf("custom.region" to "emea")
            )
        )
        assertTrue(
            WorkItemFilterPolicy.matchesTypedFilters(
                activeFilters = filters,
                assignedToNameLower = "unassigned",
                isUnassigned = true,
                tagsLower = listOf("backend"),
                priority = 2,
                createdDate = null,
                changedDate = null,
                customFieldsLower = emptyMap()
            )
        )
        assertFalse(
            WorkItemFilterPolicy.matchesTypedFilters(
                activeFilters = filters,
                assignedToNameLower = "bob",
                isUnassigned = false,
                tagsLower = listOf("urgent"),
                priority = 1,
                createdDate = null,
                changedDate = null,
                customFieldsLower = mapOf("custom.region" to "emea")
            )
        )
    }

    @Test
    fun `matchesTypedFilters evaluates Boolean Number and Date filters accurately`() {
        val today = WorkItemFilterDateUtils.daysFromCivil(2026, 5, 15)

        val booleanYes = mapOf<String, FieldFilterValue>(
            "Custom.IsEscalated" to FieldFilterValue.BooleanChoice(BooleanFilterOption.YES)
        )
        assertTrue(
            WorkItemFilterPolicy.matchesTypedFilters(
                activeFilters = booleanYes,
                assignedToNameLower = "",
                isUnassigned = true,
                tagsLower = emptyList(),
                priority = null,
                createdDate = null,
                changedDate = null,
                customFieldsLower = mapOf("custom.isescalated" to "true")
            )
        )
        assertFalse(
            WorkItemFilterPolicy.matchesTypedFilters(
                activeFilters = booleanYes,
                assignedToNameLower = "",
                isUnassigned = true,
                tagsLower = emptyList(),
                priority = null,
                createdDate = null,
                changedDate = null,
                customFieldsLower = mapOf("custom.isescalated" to "false")
            )
        )

        val numberRange = mapOf<String, FieldFilterValue>(
            "Microsoft.VSTS.Scheduling.Effort" to FieldFilterValue.NumberFilter(minValue = 3.0, maxValue = 8.0)
        )
        assertTrue(
            WorkItemFilterPolicy.matchesTypedFilters(
                activeFilters = numberRange,
                assignedToNameLower = "",
                isUnassigned = true,
                tagsLower = emptyList(),
                priority = null,
                createdDate = null,
                changedDate = null,
                customFieldsLower = mapOf("microsoft.vsts.scheduling.effort" to "5.5")
            )
        )
        assertFalse(
            WorkItemFilterPolicy.matchesTypedFilters(
                activeFilters = numberRange,
                assignedToNameLower = "",
                isUnassigned = true,
                tagsLower = emptyList(),
                priority = null,
                createdDate = null,
                changedDate = null,
                customFieldsLower = mapOf("microsoft.vsts.scheduling.effort" to "13")
            )
        )

        val numberExact = mapOf<String, FieldFilterValue>(
            "Microsoft.VSTS.Scheduling.Effort" to FieldFilterValue.NumberFilter(exactValue = 5.0, includeNotSet = true)
        )
        assertTrue(
            WorkItemFilterPolicy.matchesTypedFilters(
                activeFilters = numberExact,
                assignedToNameLower = "",
                isUnassigned = true,
                tagsLower = emptyList(),
                priority = null,
                createdDate = null,
                changedDate = null,
                customFieldsLower = emptyMap()
            )
        )

        val datePreset = mapOf<String, FieldFilterValue>(
            WorkItemFilterPolicy.FIELD_CREATED_DATE to FieldFilterValue.DateFilter(preset = DateFilterPreset.LAST_7_DAYS)
        )
        assertTrue(
            WorkItemFilterPolicy.matchesTypedFilters(
                activeFilters = datePreset,
                assignedToNameLower = "",
                isUnassigned = true,
                tagsLower = emptyList(),
                priority = null,
                createdDate = "2026-05-09T14:22:10Z",
                changedDate = null,
                customFieldsLower = emptyMap(),
                todayEpochDay = today
            )
        )
        assertFalse(
            WorkItemFilterPolicy.matchesTypedFilters(
                activeFilters = datePreset,
                assignedToNameLower = "",
                isUnassigned = true,
                tagsLower = emptyList(),
                priority = null,
                createdDate = "2026-05-08T23:59:59Z",
                changedDate = null,
                customFieldsLower = emptyMap(),
                todayEpochDay = today
            )
        )

        val customDateRange = mapOf<String, FieldFilterValue>(
            "Custom.LaunchDate" to FieldFilterValue.DateFilter(
                startEpochDay = WorkItemFilterDateUtils.daysFromCivil(2026, 6, 1),
                endEpochDay = WorkItemFilterDateUtils.daysFromCivil(2026, 6, 30)
            )
        )
        assertTrue(
            WorkItemFilterPolicy.matchesTypedFilters(
                activeFilters = customDateRange,
                assignedToNameLower = "",
                isUnassigned = true,
                tagsLower = emptyList(),
                priority = null,
                createdDate = null,
                changedDate = null,
                customFieldsLower = mapOf("custom.launchdate" to "2026-06-15T00:00:00Z"),
                todayEpochDay = today
            )
        )
    }

    @Test
    fun `date utils validate leap years civil round-trip and presets deterministically`() {
        assertEquals(0L, WorkItemFilterDateUtils.daysFromCivil(1970, 1, 1))
        assertEquals(Triple(1970, 1, 1), WorkItemFilterDateUtils.civilFromDays(0L))

        val leapDay = WorkItemFilterDateUtils.parseIsoDateToEpochDay("2024-02-29T12:00:00Z")
        assertEquals("2024-02-29", WorkItemFilterDateUtils.formatEpochDayToIso(leapDay!!))
        assertNull(WorkItemFilterDateUtils.parseIsoDateToEpochDay("2025-02-29"))
        assertNull(WorkItemFilterDateUtils.parseIsoDateToEpochDay("not-a-date"))

        val may15 = WorkItemFilterDateUtils.daysFromCivil(2026, 5, 15)
        val (monthStart, monthEnd) = WorkItemFilterDateUtils.resolvePresetRange(DateFilterPreset.THIS_MONTH, may15)
        assertEquals("2026-05-01", WorkItemFilterDateUtils.formatEpochDayToIso(monthStart))
        assertEquals("2026-05-15", WorkItemFilterDateUtils.formatEpochDayToIso(monthEnd))
    }

    @Test
    fun `formatTypedFilterChipLabel produces compact scannable labels for every field kind`() {
        val today = WorkItemFilterDateUtils.daysFromCivil(2026, 5, 15)

        val assignedField = FilterFieldDefinition("System.AssignedTo", "Assigned To", false, FilterFieldKind.IDENTITY)
        assertEquals(
            "Assigned To: Unassigned",
            WorkItemFilterPolicy.formatTypedFilterChipLabel(
                assignedField,
                FieldFilterValue.MultiSelect(setOf(WorkItemFilterPolicy.VALUE_NOT_SET))
            )
        )
        assertEquals(
            "Assigned To (2)",
            WorkItemFilterPolicy.formatTypedFilterChipLabel(
                assignedField,
                FieldFilterValue.MultiSelect(setOf("Alice", "Bob"))
            )
        )

        val picklistField = FilterFieldDefinition("Custom.Region", "Region", true, FilterFieldKind.PICKLIST)
        assertEquals(
            "Region: EMEA",
            WorkItemFilterPolicy.formatTypedFilterChipLabel(
                picklistField,
                FieldFilterValue.MultiSelect(setOf("EMEA"))
            )
        )

        val boolField = FilterFieldDefinition("Custom.IsEscalated", "Is Escalated", true, FilterFieldKind.BOOLEAN)
        assertEquals(
            "Is Escalated: Yes",
            WorkItemFilterPolicy.formatTypedFilterChipLabel(boolField, FieldFilterValue.BooleanChoice(BooleanFilterOption.YES))
        )

        val numberField = FilterFieldDefinition("Microsoft.VSTS.Scheduling.Effort", "Effort", false, FilterFieldKind.NUMBER)
        assertEquals(
            "Effort: 3–8",
            WorkItemFilterPolicy.formatTypedFilterChipLabel(numberField, FieldFilterValue.NumberFilter(minValue = 3.0, maxValue = 8.0))
        )
        assertEquals(
            "Effort: 5",
            WorkItemFilterPolicy.formatTypedFilterChipLabel(numberField, FieldFilterValue.NumberFilter(exactValue = 5.0))
        )

        val dateField = FilterFieldDefinition("System.CreatedDate", "Created Date", false, FilterFieldKind.DATE_TIME)
        assertEquals(
            "Created Date: Last 7d",
            WorkItemFilterPolicy.formatTypedFilterChipLabel(
                dateField,
                FieldFilterValue.DateFilter(preset = DateFilterPreset.LAST_7_DAYS),
                todayEpochDay = today
            )
        )
        assertEquals(
            "Created Date: May 1–May 15",
            WorkItemFilterPolicy.formatTypedFilterChipLabel(
                dateField,
                FieldFilterValue.DateFilter(
                    startEpochDay = WorkItemFilterDateUtils.daysFromCivil(2026, 5, 1),
                    endEpochDay = today
                ),
                todayEpochDay = today
            )
        )
    }

    @Test
    fun `resolveActiveFilterFields and toggleFilterRef preserve order and distinguish empty vs default`() {
        val catalog = WorkItemFilterPolicy.CORE_BUILT_IN_DEFINITIONS

        val defaults = WorkItemFilterPolicy.resolveActiveFilterFields(catalog, savedRefs = null)
        assertEquals(WorkItemFilterPolicy.DEFAULT_ACTIVE_FILTER_REFS, defaults.map { it.referenceName })

        val intentionallyEmpty = WorkItemFilterPolicy.resolveActiveFilterFields(catalog, savedRefs = emptyList())
        assertTrue(intentionallyEmpty.isEmpty())

        val initial = WorkItemFilterPolicy.DEFAULT_ACTIVE_FILTER_REFS
        val (withTags, addedTags) = WorkItemFilterPolicy.toggleFilterRef(initial, WorkItemFilterPolicy.FIELD_TAGS)
        assertTrue(addedTags)
        assertEquals(initial + WorkItemFilterPolicy.FIELD_TAGS, withTags)

        val (withoutArea, addedArea) = WorkItemFilterPolicy.toggleFilterRef(withTags, WorkItemFilterPolicy.FIELD_AREA_PATH)
        assertFalse(addedArea)
        assertEquals(
            listOf(
                WorkItemFilterPolicy.FIELD_ASSIGNED_TO,
                WorkItemFilterPolicy.FIELD_ITERATION_PATH,
                WorkItemFilterPolicy.FIELD_TAGS
            ),
            withoutArea
        )
    }
}
