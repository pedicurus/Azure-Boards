package com.example.domain

import com.example.domain.WorkItemFilterModels.RawFieldMetadata
import com.example.domain.WorkItemFormFieldPolicy.FieldPatchValue
import com.example.domain.WorkItemFormFieldPolicy.FormFieldDefinition
import com.example.domain.WorkItemFormFieldPolicy.FormFieldKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkItemFormFieldPolicyTest {

    @Test
    fun `isEditableFormField excludes core fixed fields, read-only audit fields, and unsafe refs`() {
        // Core fixed fields stay pinned permanently on the form and cannot be added/removed
        assertFalse(WorkItemFormFieldPolicy.isEditableFormField("System.Title", "string"))
        assertFalse(WorkItemFormFieldPolicy.isEditableFormField("System.State", "string"))
        assertFalse(WorkItemFormFieldPolicy.isEditableFormField("System.AssignedTo", "string", isIdentity = true))
        assertFalse(WorkItemFormFieldPolicy.isEditableFormField("System.AreaPath", "treePath"))
        assertFalse(WorkItemFormFieldPolicy.isEditableFormField("System.IterationPath", "treePath"))
        assertFalse(WorkItemFormFieldPolicy.isEditableFormField("System.Tags", "plainText"))
        assertFalse(WorkItemFormFieldPolicy.isEditableFormField("System.Description", "html"))

        // Read-only system/audit/computed fields
        assertFalse(WorkItemFormFieldPolicy.isEditableFormField("System.CreatedBy", "string", isIdentity = true))
        assertFalse(WorkItemFormFieldPolicy.isEditableFormField("System.CreatedDate", "dateTime"))
        assertFalse(WorkItemFormFieldPolicy.isEditableFormField("System.ChangedDate", "dateTime"))
        assertFalse(WorkItemFormFieldPolicy.isEditableFormField("System.Reason", "string"))
        assertFalse(WorkItemFormFieldPolicy.isEditableFormField("WEF_12345_Kanban.Column", "string"))

        // Server-marked readOnly custom field or HTML/GUID/TreePath types
        assertFalse(WorkItemFormFieldPolicy.isEditableFormField("Custom.Computed", "string", isReadOnly = true))
        assertFalse(WorkItemFormFieldPolicy.isEditableFormField("Custom.RichHtml", "html"))
        assertFalse(WorkItemFormFieldPolicy.isEditableFormField("Custom.ExternalGuid", "guid"))

        // Unsafe/path-traversal reference names rejected at boundary
        assertFalse(WorkItemFormFieldPolicy.isEditableFormField("../System.Title", "string"))
        assertFalse(WorkItemFormFieldPolicy.isEditableFormField("Custom.Field/../../System.State", "string"))
        assertFalse(WorkItemFormFieldPolicy.isEditableFormField("Custom.Bad\nRef", "string"))
    }

    @Test
    fun `isEditableFormField includes editable built-ins and custom fields including custom text`() {
        assertTrue(WorkItemFormFieldPolicy.isEditableFormField("Microsoft.VSTS.Common.Priority", "integer"))
        assertTrue(WorkItemFormFieldPolicy.isEditableFormField("Microsoft.VSTS.Common.Severity", "string"))
        assertTrue(WorkItemFormFieldPolicy.isEditableFormField("Microsoft.VSTS.Scheduling.StoryPoints", "double"))
        assertTrue(WorkItemFormFieldPolicy.isEditableFormField("Microsoft.VSTS.Scheduling.DueDate", "dateTime"))
        assertTrue(WorkItemFormFieldPolicy.isEditableFormField("Custom.CustomerNotes", "plainText"))
        assertTrue(WorkItemFormFieldPolicy.isEditableFormField("Custom.ReleaseChannel", "string", isPicklist = true))
        assertTrue(WorkItemFormFieldPolicy.isEditableFormField("Custom.IsEscalated", "boolean"))
        assertTrue(WorkItemFormFieldPolicy.isEditableFormField("Custom.Reviewer", "string", isIdentity = true))
    }

    @Test
    fun `buildAvailableFormFields orders editable built-ins before custom fields and resolves kinds`() {
        val metadata = listOf(
            RawFieldMetadata("System.CreatedBy", "Created By", "string", isIdentity = true, isReadOnly = true),
            RawFieldMetadata("Custom.Notes", "Customer Notes", "plainText"),
            RawFieldMetadata("Custom.IsBlocked", "Is Blocked", "boolean"),
            RawFieldMetadata("Custom.Region", "Region", "string", isPicklist = true),
            RawFieldMetadata("Microsoft.VSTS.Common.Priority", "Priority", "integer"),
            RawFieldMetadata("Microsoft.VSTS.Scheduling.StoryPoints", "Story Points", "double")
        )

        val catalog = WorkItemFormFieldPolicy.buildAvailableFormFields(
            projectFieldMetadata = metadata,
            observedCustomFieldRefs = emptyList()
        )

        assertEquals(
            listOf(
                "Microsoft.VSTS.Common.Priority",
                "Microsoft.VSTS.Scheduling.StoryPoints",
                "Custom.Notes",
                "Custom.IsBlocked",
                "Custom.Region"
            ),
            catalog.map { it.referenceName }
        )
        assertEquals(FormFieldKind.PICKLIST, catalog[0].kind)
        assertTrue(catalog[0].isInteger)
        assertEquals(FormFieldKind.NUMBER, catalog[1].kind)
        assertEquals(FormFieldKind.TEXT, catalog[2].kind)
        assertEquals(FormFieldKind.BOOLEAN, catalog[3].kind)
        assertEquals(FormFieldKind.PICKLIST, catalog[4].kind)
    }

    @Test
    fun `resolveVisibleFormFields shows only pinned on Create and pinned plus filled item fields on Detail`() {
        val available = listOf(
            FormFieldDefinition("Microsoft.VSTS.Common.Priority", "Priority", false, FormFieldKind.PICKLIST, isInteger = true),
            FormFieldDefinition("Custom.Notes", "Customer Notes", true, FormFieldKind.TEXT),
            FormFieldDefinition("Custom.IsBlocked", "Is Blocked", true, FormFieldKind.BOOLEAN)
        )
        val itemValues = mapOf(
            "Microsoft.VSTS.Common.Priority" to "2",
            "Custom.Notes" to "Enterprise escalation",
            "Custom.IsBlocked" to ""
        )

        // Create view: only pinned fields appear
        val createVisible = WorkItemFormFieldPolicy.resolveVisibleFormFields(
            availableFields = available,
            pinnedRefs = listOf("Microsoft.VSTS.Common.Priority"),
            itemFieldValues = itemValues,
            includePopulatedItemFields = false
        )
        assertEquals(1, createVisible.size)
        assertEquals("Microsoft.VSTS.Common.Priority", createVisible[0].definition.referenceName)
        assertTrue(createVisible[0].isPinned)

        // Detail view: pinned fields first, then non-blank item fields (with isPinned = false)
        val detailVisible = WorkItemFormFieldPolicy.resolveVisibleFormFields(
            availableFields = available,
            pinnedRefs = listOf("Microsoft.VSTS.Common.Priority"),
            itemFieldValues = itemValues,
            includePopulatedItemFields = true
        )
        assertEquals(2, detailVisible.size)
        assertEquals("Microsoft.VSTS.Common.Priority", detailVisible[0].definition.referenceName)
        assertTrue(detailVisible[0].isPinned)
        assertEquals("Custom.Notes", detailVisible[1].definition.referenceName)
        assertFalse(detailVisible[1].isPinned)
    }

    @Test
    fun `extractEditableValuesMap and applyEditableValuesToItemFields sync Priority and preserve read-only fields`() {
        val existingCustom = mapOf(
            "System.CreatedBy" to "Ada Lovelace",
            "Custom.Notes" to "Old note",
            "Custom.Region" to "EMEA"
        )
        val extracted = WorkItemFormFieldPolicy.extractEditableValuesMap(
            priority = 1,
            customFields = existingCustom
        )
        assertEquals(
            mapOf(
                "Microsoft.VSTS.Common.Priority" to "1",
                "Custom.Notes" to "Old note",
                "Custom.Region" to "EMEA"
            ),
            extracted
        )
        assertFalse("Read-only System.CreatedBy must not be exposed as editable", extracted.containsKey("System.CreatedBy"))

        val updated = mapOf(
            "Microsoft.VSTS.Common.Priority" to "3",
            "Custom.Notes" to "Updated note"
        )
        val (newPriority, newCustomFields) = WorkItemFormFieldPolicy.applyEditableValuesToItemFields(
            existingCustomFields = existingCustom,
            updatedEditableValues = updated
        )
        assertEquals(3, newPriority)
        assertEquals("Ada Lovelace", newCustomFields["System.CreatedBy"])
        assertEquals("Updated note", newCustomFields["Custom.Notes"])
        assertFalse("Removed editable Custom.Region should be cleared", newCustomFields.containsKey("Custom.Region"))
    }

    @Test
    fun `sanitizeFormFieldValue strips HTML tags, control chars, and enforces safe length bounds`() {
        val sanitizedText = WorkItemFormFieldPolicy.sanitizeFormFieldValue(
            rawValue = "<b>Hello</b>\u0007\nWorld",
            kind = FormFieldKind.TEXT
        )
        assertEquals("Hello \nWorld", sanitizedText)

        val oversized = "x".repeat(WorkItemFormFieldPolicy.MAX_FORM_TEXT_VALUE_LENGTH + 500)
        assertEquals(
            WorkItemFormFieldPolicy.MAX_FORM_TEXT_VALUE_LENGTH,
            WorkItemFormFieldPolicy.sanitizeFormFieldValue(oversized, FormFieldKind.TEXT)?.length
        )

        assertEquals("True", WorkItemFormFieldPolicy.sanitizeFormFieldValue("yes", FormFieldKind.BOOLEAN))
        assertEquals("False", WorkItemFormFieldPolicy.sanitizeFormFieldValue("No", FormFieldKind.BOOLEAN))
        assertNull(WorkItemFormFieldPolicy.sanitizeFormFieldValue("maybe", FormFieldKind.BOOLEAN))
        assertEquals("2026-05-15T00:00:00Z", WorkItemFormFieldPolicy.sanitizeFormFieldValue("2026-05-15", FormFieldKind.DATE_TIME))
    }

    @Test
    fun `validateDraftValue validates numeric, integer, date, and boolean inputs`() {
        val decimalField = FormFieldDefinition("Microsoft.VSTS.Scheduling.StoryPoints", "Story Points", false, FormFieldKind.NUMBER, isInteger = false)
        val intField = FormFieldDefinition("Microsoft.VSTS.Common.BusinessValue", "Business Value", false, FormFieldKind.NUMBER, isInteger = true)
        val priorityField = FormFieldDefinition("Microsoft.VSTS.Common.Priority", "Priority", false, FormFieldKind.PICKLIST, isInteger = true)

        assertNull(WorkItemFormFieldPolicy.validateDraftValue(decimalField, ""))
        assertNull(WorkItemFormFieldPolicy.validateDraftValue(decimalField, "5.5"))
        assertNotNull(WorkItemFormFieldPolicy.validateDraftValue(decimalField, "abc"))

        assertNull(WorkItemFormFieldPolicy.validateDraftValue(intField, "10"))
        assertNotNull(WorkItemFormFieldPolicy.validateDraftValue(intField, "10.5"))

        assertNull(WorkItemFormFieldPolicy.validateDraftValue(priorityField, "2"))
        assertNotNull(WorkItemFormFieldPolicy.validateDraftValue(priorityField, "High"))
    }

    @Test
    fun `toJsonPatchValue emits typed values, Remove on clear, and rejects unsafe reference names`() {
        assertEquals(
            FieldPatchValue.Set(true),
            WorkItemFormFieldPolicy.toJsonPatchValue("Custom.IsBlocked", FormFieldKind.BOOLEAN, false, "Yes")
        )
        assertEquals(
            FieldPatchValue.Set(3.5),
            WorkItemFormFieldPolicy.toJsonPatchValue("Microsoft.VSTS.Scheduling.StoryPoints", FormFieldKind.NUMBER, false, "3.5")
        )
        assertEquals(
            FieldPatchValue.Set(2),
            WorkItemFormFieldPolicy.toJsonPatchValue("Microsoft.VSTS.Common.Priority", FormFieldKind.PICKLIST, true, "2")
        )
        assertEquals(
            FieldPatchValue.Set("2026-08-20T00:00:00Z"),
            WorkItemFormFieldPolicy.toJsonPatchValue("Microsoft.VSTS.Scheduling.DueDate", FormFieldKind.DATE_TIME, false, "2026-08-20")
        )
        assertEquals(
            FieldPatchValue.Set("ada@contoso.com"),
            WorkItemFormFieldPolicy.toJsonPatchValue(
                referenceName = "Custom.Reviewer",
                kind = FormFieldKind.IDENTITY,
                isInteger = false,
                rawValue = "Ada Lovelace",
                resolveIdentity = { "ada@contoso.com" }
            )
        )
        assertEquals(
            FieldPatchValue.Remove,
            WorkItemFormFieldPolicy.toJsonPatchValue("Custom.Notes", FormFieldKind.TEXT, false, "   ")
        )
        assertEquals(
            FieldPatchValue.Remove,
            WorkItemFormFieldPolicy.toJsonPatchValue("Custom.Reviewer", FormFieldKind.IDENTITY, false, "Unassigned")
        )

        // Security: unsafe paths or read-only fields must never generate patch values
        assertNull(WorkItemFormFieldPolicy.toJsonPatchValue("../System.Title", FormFieldKind.TEXT, false, "Injected"))
        assertNull(WorkItemFormFieldPolicy.toJsonPatchValue("System.CreatedBy", FormFieldKind.IDENTITY, false, "Hacker"))
        assertNull(WorkItemFormFieldPolicy.toJsonPatchValue("System.Title", FormFieldKind.TEXT, false, "Core field"))
    }

    @Test
    fun `toggleFormFieldRef enforces allow-list and cap while preserving order`() {
        val (added, isPinned) = WorkItemFormFieldPolicy.toggleFormFieldRef(emptyList(), "Custom.Notes")
        assertTrue(isPinned)
        assertEquals(listOf("Custom.Notes"), added)

        val (removed, stillPinned) = WorkItemFormFieldPolicy.toggleFormFieldRef(added, "custom.notes")
        assertFalse(stillPinned)
        assertTrue(removed.isEmpty())

        // Unsafe or read-only refs cannot be toggled in
        val (unchanged, addedUnsafe) = WorkItemFormFieldPolicy.toggleFormFieldRef(emptyList(), "../Evil.Ref")
        assertFalse(addedUnsafe)
        assertTrue(unchanged.isEmpty())
    }

    @Test
    fun `sync policy confirms attempted custom field and priority updates`() {
        val previous = WorkItemSyncPolicy.FieldSnapshot(
            title = "Bug",
            state = "Active",
            assignedToName = null,
            areaPath = "Proj",
            iterationPath = "Proj",
            tags = emptyList(),
            description = "",
            priority = 3,
            customFields = mapOf("Custom.Notes" to "Old")
        )
        val attempted = previous.copy(
            priority = 1,
            customFields = mapOf("Custom.Notes" to "New")
        )
        val serverUnchanged = previous
        val serverConfirmed = attempted

        assertFalse(
            WorkItemSyncPolicy.doesServerItemConfirmAttemptedUpdate(
                previousItem = previous,
                attemptedItem = attempted,
                serverItem = serverUnchanged
            )
        )
        assertTrue(
            WorkItemSyncPolicy.doesServerItemConfirmAttemptedUpdate(
                previousItem = previous,
                attemptedItem = attempted,
                serverItem = serverConfirmed
            )
        )
    }
}
