package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.WorkItemFilterDateUtils
import com.example.domain.WorkItemFormFieldPolicy
import com.example.domain.WorkItemFormFieldPolicy.FormFieldDefinition
import com.example.domain.WorkItemFormFieldPolicy.FormFieldKind
import com.example.domain.WorkItemFormFieldPolicy.VisibleFormField
import com.example.ui.theme.NeumorphicTeal
import com.example.ui.theme.NeumorphicTealLight
import com.example.ui.theme.NeumorphicTextSecondary
import com.example.ui.theme.SurfaceBorder
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.TextPrimary

/**
 * Shared Additional Fields section rendered inside both Create and Detail work item forms.
 * Shows user-pinned fields (and populated item fields on Detail) with type-appropriate controls.
 */
@Composable
internal fun WorkItemAdditionalFieldsSection(
    visibleFields: List<VisibleFormField>,
    fieldValues: Map<String, String>,
    fieldOptionsByRef: Map<String, List<String>>,
    availablePeople: List<String>,
    fallbackRtlText: String,
    testTagPrefix: String,
    onValueChange: (field: FormFieldDefinition, newValue: String?, isImmediateCommit: Boolean) -> Unit,
    onTextFieldBlurCommit: (field: FormFieldDefinition) -> Unit = {},
    onOpenCustomizeFields: () -> Unit,
    onExpandRequest: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var activePicklistField by remember { mutableStateOf<FormFieldDefinition?>(null) }
    var activeIdentityField by remember { mutableStateOf<FormFieldDefinition?>(null) }
    var activeDateField by remember { mutableStateOf<FormFieldDefinition?>(null) }

    val valuesByLower = remember(fieldValues) {
        fieldValues.entries.associateBy({ it.key.lowercase() }, { it.value })
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_additional_fields_section")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.form_fields_section_title),
                color = TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
            TextButton(
                onClick = onOpenCustomizeFields,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("${testTagPrefix}_customize_fields_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Tune,
                    contentDescription = null,
                    tint = NeumorphicTeal,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(
                        if (visibleFields.isEmpty()) R.string.form_fields_add_button
                        else R.string.form_fields_customize_button
                    ),
                    color = NeumorphicTeal,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        if (visibleFields.isEmpty()) {
            Surface(
                onClick = onOpenCustomizeFields,
                color = Color(0xFFF8FAFC),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, SurfaceBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("${testTagPrefix}_empty_add_fields_card")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        tint = NeumorphicTeal,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.form_fields_empty_prompt),
                        color = NeumorphicTextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                visibleFields.forEach { visibleField ->
                    val def = visibleField.definition
                    val currentVal = valuesByLower[def.referenceName.lowercase()].orEmpty()
                    AdditionalFieldItemRow(
                        field = def,
                        isPinned = visibleField.isPinned,
                        currentValue = currentVal,
                        fallbackRtlText = fallbackRtlText,
                        testTagPrefix = testTagPrefix,
                        onOpenPicklist = { activePicklistField = def },
                        onOpenIdentity = { activeIdentityField = def },
                        onOpenDatePicker = { activeDateField = def },
                        onImmediateValueChange = { newVal -> onValueChange(def, newVal, true) },
                        onDraftValueChange = { newVal -> onValueChange(def, newVal, false) },
                        onBlurCommit = { onTextFieldBlurCommit(def) },
                        onExpandRequest = onExpandRequest
                    )
                }
            }
        }
    }

    activePicklistField?.let { field ->
        val refLower = field.referenceName.lowercase()
        val currentVal = valuesByLower[refLower].orEmpty()
        val options = remember(field.referenceName, fieldOptionsByRef, currentVal) {
            val base = fieldOptionsByRef[refLower].orEmpty()
            if (currentVal.isNotBlank() && base.none { it.equals(currentVal, ignoreCase = true) }) {
                listOf(currentVal) + base
            } else {
                base
            }
        }
        FormPicklistFieldDialog(
            field = field,
            currentValue = currentVal,
            options = options,
            onSelectValue = { chosen ->
                onValueChange(field, chosen, true)
                activePicklistField = null
            },
            onDismiss = { activePicklistField = null }
        )
    }

    activeIdentityField?.let { field ->
        val refLower = field.referenceName.lowercase()
        val currentVal = valuesByLower[refLower].orEmpty().ifBlank { "Unassigned" }
        val peopleOptions = remember(field.referenceName, fieldOptionsByRef, availablePeople, currentVal) {
            val fromField = fieldOptionsByRef[refLower].orEmpty()
            val activeName = currentVal.takeIf { !it.equals("Unassigned", ignoreCase = true) }
            (listOfNotNull(activeName) + fromField + availablePeople + "Unassigned")
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals("All", ignoreCase = true) }
                .distinctBy { it.lowercase() }
        }
        AssigneeSearchDialog(
            currentAssignee = currentVal,
            availableAssignees = peopleOptions,
            testTagPrefix = "${testTagPrefix}_field_${field.referenceName}",
            onSelectAssignee = { chosen ->
                val cleaned = chosen.takeUnless { it.equals("Unassigned", ignoreCase = true) }
                onValueChange(field, cleaned, true)
            },
            onDismiss = { activeIdentityField = null }
        )
    }

    activeDateField?.let { field ->
        val refLower = field.referenceName.lowercase()
        val currentVal = valuesByLower[refLower].orEmpty()
        FormDateFieldPickerDialog(
            field = field,
            currentIsoValue = currentVal,
            onSelectIsoDate = { isoOrNull ->
                onValueChange(field, isoOrNull, true)
                activeDateField = null
            },
            onDismiss = { activeDateField = null }
        )
    }
}

@Composable
private fun AdditionalFieldItemRow(
    field: FormFieldDefinition,
    isPinned: Boolean,
    currentValue: String,
    fallbackRtlText: String,
    testTagPrefix: String,
    onOpenPicklist: () -> Unit,
    onOpenIdentity: () -> Unit,
    onOpenDatePicker: () -> Unit,
    onImmediateValueChange: (String?) -> Unit,
    onDraftValueChange: (String?) -> Unit,
    onBlurCommit: () -> Unit,
    onExpandRequest: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_field_item_${field.referenceName}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = field.displayName,
                color = TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (!isPinned) {
                Surface(
                    color = Color(0xFFEEF2F8),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.testTag("${testTagPrefix}_field_from_item_badge_${field.referenceName}")
                ) {
                    Text(
                        text = stringResource(R.string.form_fields_from_item_badge),
                        color = NeumorphicTextSecondary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(6.dp))

        when (field.kind) {
            FormFieldKind.PICKLIST -> {
                SelectableFieldCard(
                    valueText = currentValue,
                    placeholder = stringResource(R.string.form_fields_select_placeholder, field.displayName),
                    fieldName = field.displayName,
                    leadingContent = null,
                    testTagName = "${testTagPrefix}_field_control_${field.referenceName}",
                    onClick = onOpenPicklist,
                    onClear = if (currentValue.isNotBlank()) {
                        { onImmediateValueChange(null) }
                    } else null
                )
            }
            FormFieldKind.IDENTITY -> {
                SelectableFieldCard(
                    valueText = currentValue,
                    placeholder = stringResource(R.string.filters_picker_unassigned),
                    fieldName = field.displayName,
                    leadingContent = {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(NeumorphicTealLight.copy(alpha = 0.2f))
                        ) {
                            Icon(
                                imageVector = Icons.Default.Person,
                                contentDescription = null,
                                tint = NeumorphicTeal,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    },
                    testTagName = "${testTagPrefix}_field_control_${field.referenceName}",
                    onClick = onOpenIdentity,
                    onClear = if (currentValue.isNotBlank()) {
                        { onImmediateValueChange(null) }
                    } else null
                )
            }
            FormFieldKind.DATE_TIME -> {
                val formattedDate = remember(currentValue) {
                    if (currentValue.isBlank()) ""
                    else WorkItemFormFieldPolicy.formatDateForFormDisplay(currentValue)
                }
                SelectableFieldCard(
                    valueText = formattedDate,
                    placeholder = stringResource(R.string.form_fields_select_date_placeholder),
                    fieldName = field.displayName,
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Default.CalendarToday,
                            contentDescription = null,
                            tint = NeumorphicTeal,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    testTagName = "${testTagPrefix}_field_control_${field.referenceName}",
                    onClick = onOpenDatePicker,
                    onClear = if (currentValue.isNotBlank()) {
                        { onImmediateValueChange(null) }
                    } else null
                )
            }
            FormFieldKind.BOOLEAN -> {
                val currentBool = WorkItemFormFieldPolicy.formatBooleanForDisplay(currentValue)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("${testTagPrefix}_field_control_${field.referenceName}")
                ) {
                    BooleanSegmentButton(
                        label = stringResource(R.string.filters_boolean_yes_short),
                        selected = currentBool == true,
                        onClick = { onImmediateValueChange("True") },
                        testTagName = "${testTagPrefix}_field_bool_yes_${field.referenceName}",
                        modifier = Modifier.weight(1f)
                    )
                    BooleanSegmentButton(
                        label = stringResource(R.string.filters_boolean_no_short),
                        selected = currentBool == false,
                        onClick = { onImmediateValueChange("False") },
                        testTagName = "${testTagPrefix}_field_bool_no_${field.referenceName}",
                        modifier = Modifier.weight(1f)
                    )
                    BooleanSegmentButton(
                        label = stringResource(R.string.form_fields_unset_label),
                        selected = currentBool == null,
                        onClick = { onImmediateValueChange(null) },
                        testTagName = "${testTagPrefix}_field_bool_unset_${field.referenceName}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            FormFieldKind.NUMBER -> {
                val validationError = remember(field, currentValue) {
                    WorkItemFormFieldPolicy.validateDraftValue(field, currentValue)
                }
                var wasFocused by remember(field.referenceName) { mutableStateOf(false) }
                OutlinedTextField(
                    value = currentValue,
                    onValueChange = { updated ->
                        onDraftValueChange(updated.ifBlank { null })
                    },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.form_fields_enter_number_placeholder),
                            color = NeumorphicTextSecondary,
                            fontSize = 13.sp
                        )
                    },
                    isError = validationError != null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (field.isInteger) KeyboardType.Number else KeyboardType.Decimal
                    ),
                    trailingIcon = if (currentValue.isNotEmpty()) {
                        {
                            IconButton(onClick = { onImmediateValueChange(null) }) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = stringResource(R.string.form_fields_clear_value_cd, field.displayName),
                                    tint = NeumorphicTextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    } else null,
                    textStyle = TextStyle(
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeumorphicTeal,
                        unfocusedBorderColor = SurfaceBorder,
                        focusedContainerColor = SurfaceCard,
                        unfocusedContainerColor = SurfaceCard,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focusState ->
                            if (focusState.isFocused) {
                                wasFocused = true
                                onExpandRequest()
                            } else if (wasFocused) {
                                wasFocused = false
                                onBlurCommit()
                            }
                        }
                        .testTag("${testTagPrefix}_field_control_${field.referenceName}")
                )
                if (validationError != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = validationError,
                        color = Color(0xFFDC2626),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.testTag("${testTagPrefix}_field_error_${field.referenceName}")
                    )
                }
            }
            FormFieldKind.TEXT -> {
                val isRtl = remember(currentValue, fallbackRtlText) {
                    isAlmostPersian(currentValue.ifBlank { fallbackRtlText })
                }
                var wasFocused by remember(field.referenceName) { mutableStateOf(false) }
                CompositionLocalProvider(
                    LocalLayoutDirection provides if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                ) {
                    OutlinedTextField(
                        value = currentValue,
                        onValueChange = { updated ->
                            onDraftValueChange(updated.ifBlank { null })
                        },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.form_fields_enter_text_placeholder, field.displayName),
                                color = NeumorphicTextSecondary,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Start,
                                modifier = Modifier.fillMaxWidth()
                            )
                        },
                        trailingIcon = if (currentValue.isNotEmpty()) {
                            {
                                IconButton(onClick = { onImmediateValueChange(null) }) {
                                    Icon(
                                        imageVector = Icons.Default.Clear,
                                        contentDescription = stringResource(R.string.form_fields_clear_value_cd, field.displayName),
                                        tint = NeumorphicTextSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        } else null,
                        textStyle = TextStyle(
                            color = TextPrimary,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            textAlign = if (isRtl) TextAlign.Right else TextAlign.Left,
                            textDirection = if (isRtl) TextDirection.Rtl else TextDirection.Ltr
                        ),
                        minLines = 1,
                        maxLines = 4,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = NeumorphicTeal,
                            unfocusedBorderColor = SurfaceBorder,
                            focusedContainerColor = SurfaceCard,
                            unfocusedContainerColor = SurfaceCard,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { focusState ->
                                if (focusState.isFocused) {
                                    wasFocused = true
                                    onExpandRequest()
                                } else if (wasFocused) {
                                    wasFocused = false
                                    onBlurCommit()
                                }
                            }
                            .testTag("${testTagPrefix}_field_control_${field.referenceName}")
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectableFieldCard(
    valueText: String,
    placeholder: String,
    fieldName: String,
    leadingContent: (@Composable () -> Unit)?,
    testTagName: String,
    onClick: () -> Unit,
    onClear: (() -> Unit)?
) {
    Surface(
        onClick = onClick,
        color = SurfaceCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, SurfaceBorder),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag(testTagName)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = if (onClear != null) 2.dp else 12.dp)
        ) {
            if (leadingContent != null) {
                leadingContent()
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = valueText.ifBlank { placeholder },
                color = if (valueText.isNotBlank()) TextPrimary else NeumorphicTextSecondary,
                fontSize = 14.sp,
                fontWeight = if (valueText.isNotBlank()) FontWeight.Medium else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 12.dp)
            )
            if (onClear != null) {
                IconButton(onClick = onClear) {
                    Icon(
                        imageVector = Icons.Default.Clear,
                        contentDescription = stringResource(R.string.form_fields_clear_value_cd, fieldName),
                        tint = NeumorphicTextSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            } else {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = NeumorphicTextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun BooleanSegmentButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTagName: String,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = if (selected) NeumorphicTeal.copy(alpha = 0.14f) else SurfaceCard,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (selected) NeumorphicTeal else SurfaceBorder),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(testTagName)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
        ) {
            Text(
                text = label,
                color = if (selected) NeumorphicTeal else NeumorphicTextSecondary,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun FormPicklistFieldDialog(
    field: FormFieldDefinition,
    currentValue: String,
    options: List<String>,
    onSelectValue: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember(field.referenceName) { mutableStateOf("") }
    val trimmedQuery = query.trim()
    val filteredOptions = remember(options, trimmedQuery) {
        if (trimmedQuery.isEmpty()) options
        else options.filter { it.contains(trimmedQuery, ignoreCase = true) }
    }
    val customValidationError = remember(field, trimmedQuery) {
        if (trimmedQuery.isEmpty()) null else WorkItemFormFieldPolicy.validateDraftValue(field, trimmedQuery)
    }
    val showUseCustom = trimmedQuery.isNotEmpty() &&
        customValidationError == null &&
        options.none { it.equals(trimmedQuery, ignoreCase = true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.form_fields_picklist_title, field.displayName),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (currentValue.isNotBlank()) {
                    TextButton(
                        onClick = { onSelectValue(null) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("form_picklist_clear_button")
                    ) {
                        Text(
                            text = stringResource(R.string.filters_picker_clear),
                            color = NeumorphicTeal,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("form_picklist_dialog")
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.form_fields_picklist_search_placeholder),
                            color = NeumorphicTextSecondary,
                            fontSize = 13.sp
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = NeumorphicTeal,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    singleLine = true,
                    isError = customValidationError != null,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeumorphicTeal,
                        unfocusedBorderColor = SurfaceBorder,
                        focusedContainerColor = SurfaceCard,
                        unfocusedContainerColor = SurfaceCard
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("form_picklist_search_input")
                )
                if (customValidationError != null) {
                    Text(
                        text = customValidationError,
                        color = Color(0xFFDC2626),
                        fontSize = 12.sp
                    )
                }
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                ) {
                    if (showUseCustom) {
                        item(key = "use_custom") {
                            Surface(
                                onClick = { onSelectValue(trimmedQuery) },
                                color = NeumorphicTeal.copy(alpha = 0.08f),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, NeumorphicTeal.copy(alpha = 0.4f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("form_picklist_use_custom_option")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = null,
                                        tint = NeumorphicTeal,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.form_fields_picklist_use_custom, trimmedQuery),
                                        color = NeumorphicTeal,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                    items(filteredOptions, key = { it.lowercase() }) { option ->
                        val isSelected = option.equals(currentValue, ignoreCase = true)
                        Surface(
                            color = if (isSelected) NeumorphicTeal.copy(alpha = 0.1f) else Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { onSelectValue(option) }
                                .testTag("form_picklist_option_$option")
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = option,
                                    color = if (isSelected) NeumorphicTeal else TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        tint = NeumorphicTeal,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.filters_picker_cancel),
                    color = NeumorphicTextSecondary
                )
            }
        },
        containerColor = SurfaceCard,
        shape = RoundedCornerShape(16.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FormDateFieldPickerDialog(
    field: FormFieldDefinition,
    currentIsoValue: String,
    onSelectIsoDate: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    val initialMillis = remember(currentIsoValue) {
        WorkItemFilterDateUtils.parseIsoDateToEpochDay(currentIsoValue)
            ?.let { WorkItemFilterDateUtils.epochDayToEpochMillis(it) }
    }
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val selectedMillis = datePickerState.selectedDateMillis
                    if (selectedMillis != null) {
                        val epochDay = WorkItemFilterDateUtils.epochMillisToEpochDay(selectedMillis)
                        val iso = "${WorkItemFilterDateUtils.formatEpochDayToIso(epochDay)}T00:00:00Z"
                        onSelectIsoDate(iso)
                    } else {
                        onDismiss()
                    }
                },
                modifier = Modifier.testTag("form_date_picker_confirm_button")
            ) {
                Text(
                    text = stringResource(R.string.filters_date_select_confirm),
                    color = NeumorphicTeal,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (currentIsoValue.isNotBlank()) {
                    TextButton(
                        onClick = { onSelectIsoDate(null) },
                        modifier = Modifier.testTag("form_date_picker_clear_button")
                    ) {
                        Text(
                            text = stringResource(R.string.filters_picker_clear),
                            color = NeumorphicTeal
                        )
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(
                        text = stringResource(R.string.filters_picker_cancel),
                        color = NeumorphicTextSecondary
                    )
                }
            }
        }
    ) {
        DatePicker(state = datePickerState)
    }
}
