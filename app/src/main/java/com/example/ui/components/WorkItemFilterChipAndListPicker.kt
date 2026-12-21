package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Numbers
import androidx.compose.material.icons.filled.PersonOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ToggleOn
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.WorkItemFilterModels.BooleanFilterOption
import com.example.domain.WorkItemFilterModels.ChipFormatLabels
import com.example.domain.WorkItemFilterModels.FieldFilterValue
import com.example.domain.WorkItemFilterModels.FilterFieldDefinition
import com.example.domain.WorkItemFilterModels.FilterFieldKind
import com.example.domain.WorkItemFilterModels.FilterFieldValueOptions
import com.example.domain.WorkItemFilterPolicy
import com.example.ui.screens.AccentPurple
import com.example.ui.screens.CardBorderColor
import com.example.ui.screens.TextDark
import com.example.ui.screens.TextMuted

internal fun iconForFilterField(field: FilterFieldDefinition): ImageVector {
    if (field.referenceName.equals(WorkItemFilterPolicy.FIELD_PRIORITY, ignoreCase = true)) {
        return Icons.Default.Flag
    }
    return when (field.kind) {
        FilterFieldKind.IDENTITY -> Icons.Default.PersonOutline
        FilterFieldKind.TAGS -> Icons.Default.LocalOffer
        FilterFieldKind.BOOLEAN -> Icons.Default.ToggleOn
        FilterFieldKind.NUMBER -> Icons.Default.Numbers
        FilterFieldKind.DATE_TIME -> Icons.Default.DateRange
        FilterFieldKind.PICKLIST,
        FilterFieldKind.AREA_PATH,
        FilterFieldKind.ITERATION_PATH -> Icons.Default.Tune
    }
}

@Composable
internal fun HomeTypedFilterChip(
    field: FilterFieldDefinition,
    activeValue: FieldFilterValue?,
    options: FilterFieldValueOptions,
    onApplyValue: (FieldFilterValue?) -> Unit,
    modifier: Modifier = Modifier
) {
    var showPickerDialog by remember { mutableStateOf(false) }

    val chipLabels = ChipFormatLabels(
        notSet = stringResource(R.string.filters_picker_not_set),
        unassigned = stringResource(R.string.filters_picker_unassigned),
        yes = stringResource(R.string.filters_boolean_yes_short),
        no = stringResource(R.string.filters_boolean_no_short),
        today = stringResource(R.string.filters_date_preset_today),
        last7Days = stringResource(R.string.filters_date_preset_last_7_short),
        last30Days = stringResource(R.string.filters_date_preset_last_30_short),
        thisMonth = stringResource(R.string.filters_date_preset_this_month),
        fromPrefix = stringResource(R.string.filters_date_from_label),
        untilPrefix = stringResource(R.string.filters_date_until_prefix)
    )

    val isFilterActive = activeValue?.isActive == true
    val displayLabel = remember(field, activeValue, chipLabels) {
        WorkItemFilterPolicy.formatTypedFilterChipLabel(
            field = field,
            filterValue = activeValue,
            labels = chipLabels
        )
    }

    Box(modifier = modifier) {
        Surface(
            onClick = { showPickerDialog = true },
            shape = RoundedCornerShape(10.dp),
            color = if (isFilterActive) AccentPurple.copy(alpha = 0.08f) else Color.White,
            border = BorderStroke(
                1.dp,
                if (isFilterActive) AccentPurple.copy(alpha = 0.55f) else CardBorderColor
            ),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .height(34.dp)
                .widthIn(min = 90.dp, max = 220.dp)
                .testTag("home_filter_button_${field.referenceName}")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = iconForFilterField(field),
                    contentDescription = null,
                    tint = if (isFilterActive) AccentPurple else TextMuted,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = displayLabel,
                    color = if (isFilterActive) AccentPurple else TextDark,
                    fontSize = 12.sp,
                    fontWeight = if (isFilterActive) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = stringResource(R.string.filters_picker_title, field.displayName),
                    tint = if (isFilterActive) AccentPurple else TextDark,
                    modifier = Modifier.size(16.dp)
                )
            }
        }

        if (showPickerDialog) {
            when (field.kind) {
                FilterFieldKind.IDENTITY,
                FilterFieldKind.PICKLIST,
                FilterFieldKind.TAGS -> {
                    val currentSelected = (activeValue as? FieldFilterValue.MultiSelect)?.selectedValues.orEmpty()
                    MultiSelectFilterPickerDialog(
                        field = field,
                        selectedValues = currentSelected,
                        options = options,
                        onApply = { nextValues ->
                            showPickerDialog = false
                            onApplyValue(
                                if (nextValues.isEmpty()) null else FieldFilterValue.MultiSelect(nextValues)
                            )
                        },
                        onDismiss = { showPickerDialog = false }
                    )
                }
                FilterFieldKind.BOOLEAN -> {
                    val currentOption = (activeValue as? FieldFilterValue.BooleanChoice)?.option
                    BooleanFilterPickerDialog(
                        field = field,
                        selectedOption = currentOption,
                        onSelect = { chosen ->
                            showPickerDialog = false
                            onApplyValue(chosen?.let { FieldFilterValue.BooleanChoice(it) })
                        },
                        onDismiss = { showPickerDialog = false }
                    )
                }
                FilterFieldKind.NUMBER -> {
                    NumberFilterPickerDialog(
                        field = field,
                        currentFilter = activeValue as? FieldFilterValue.NumberFilter,
                        onApply = { nextFilter ->
                            showPickerDialog = false
                            onApplyValue(nextFilter)
                        },
                        onDismiss = { showPickerDialog = false }
                    )
                }
                FilterFieldKind.DATE_TIME -> {
                    DateFilterPickerDialog(
                        field = field,
                        currentFilter = activeValue as? FieldFilterValue.DateFilter,
                        onApply = { nextFilter ->
                            showPickerDialog = false
                            onApplyValue(nextFilter)
                        },
                        onDismiss = { showPickerDialog = false }
                    )
                }
                FilterFieldKind.AREA_PATH,
                FilterFieldKind.ITERATION_PATH -> {
                    showPickerDialog = false
                }
            }
        }
    }
}

@Composable
internal fun MultiSelectFilterPickerDialog(
    field: FilterFieldDefinition,
    selectedValues: Set<String>,
    options: FilterFieldValueOptions,
    onApply: (Set<String>) -> Unit,
    onDismiss: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var draftSelection by remember(field.referenceName, selectedValues) {
        mutableStateOf(selectedValues)
    }

    val unsetLabel = if (field.kind == FilterFieldKind.IDENTITY) {
        stringResource(R.string.filters_picker_unassigned)
    } else {
        stringResource(R.string.filters_picker_not_set)
    }
    val trimmedQuery = searchQuery.trim()
    val isQueryRtl = remember(trimmedQuery) { isAlmostPersian(trimmedQuery) }

    val allOptionValues = remember(options.values, selectedValues) {
        val extras = selectedValues.filter { sel ->
            sel != WorkItemFilterPolicy.VALUE_NOT_SET &&
                options.values.none { it.equals(sel, ignoreCase = true) }
        }
        (options.values + extras).distinctBy { it.lowercase() }
    }

    val matchingValues = remember(allOptionValues, trimmedQuery) {
        if (trimmedQuery.isEmpty()) {
            allOptionValues
        } else {
            allOptionValues.filter { it.contains(trimmedQuery, ignoreCase = true) }
        }
    }

    val showNotSetRow = (options.hasUnsetItems ||
        field.kind == FilterFieldKind.IDENTITY ||
        WorkItemFilterPolicy.VALUE_NOT_SET in draftSelection) &&
        (trimmedQuery.isEmpty() || unsetLabel.contains(trimmedQuery, ignoreCase = true))

    fun toggleDraftValue(value: String) {
        val existingMatch = draftSelection.firstOrNull { it.equals(value, ignoreCase = true) }
        draftSelection = if (existingMatch != null) {
            draftSelection - existingMatch
        } else {
            draftSelection + value
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.filters_picker_title, field.displayName),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextDark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (draftSelection.isNotEmpty()) {
                    TextButton(
                        onClick = { draftSelection = emptySet() },
                        modifier = Modifier.testTag("multi_filter_clear_button")
                    ) {
                        Text(
                            text = stringResource(R.string.filters_picker_clear),
                            color = AccentPurple,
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
                modifier = Modifier.fillMaxWidth()
            ) {
                CompositionLocalProvider(
                    LocalLayoutDirection provides if (isQueryRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = {
                            Text(
                                text = stringResource(R.string.filters_picker_search_placeholder),
                                color = TextMuted,
                                fontSize = 13.sp,
                                textAlign = if (isQueryRtl) TextAlign.Right else TextAlign.Left,
                                modifier = Modifier.fillMaxWidth()
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                tint = AccentPurple,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        trailingIcon = if (searchQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(
                                        imageVector = Icons.Default.Clear,
                                        contentDescription = stringResource(R.string.filters_picker_clear),
                                        tint = TextMuted,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        } else null,
                        textStyle = TextStyle(
                            color = TextDark,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = if (isQueryRtl) TextAlign.Right else TextAlign.Left,
                            textDirection = if (isQueryRtl) TextDirection.Rtl else TextDirection.Ltr
                        ),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextDark,
                            unfocusedTextColor = TextDark,
                            cursorColor = AccentPurple,
                            focusedBorderColor = AccentPurple,
                            unfocusedBorderColor = CardBorderColor,
                            focusedContainerColor = Color.White,
                            unfocusedContainerColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("multi_filter_search_input")
                    )
                }

                if (!showNotSetRow && matchingValues.isEmpty()) {
                    Text(
                        text = if (trimmedQuery.isEmpty()) {
                            stringResource(R.string.filters_picker_no_values)
                        } else {
                            stringResource(R.string.filters_picker_no_matches)
                        },
                        color = TextMuted,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                            .testTag("multi_filter_empty_state")
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp)
                            .testTag("multi_filter_options_list")
                    ) {
                        if (showNotSetRow) {
                            item(key = WorkItemFilterPolicy.VALUE_NOT_SET) {
                                val isChecked = WorkItemFilterPolicy.VALUE_NOT_SET in draftSelection
                                MultiSelectOptionRow(
                                    label = unsetLabel,
                                    isSelected = isChecked,
                                    isMutedLabel = true,
                                    onClick = { toggleDraftValue(WorkItemFilterPolicy.VALUE_NOT_SET) },
                                    testTagName = "multi_filter_option_not_set"
                                )
                            }
                        }

                        items(matchingValues, key = { it.lowercase() }) { value ->
                            val isChecked = draftSelection.any { it.equals(value, ignoreCase = true) }
                            MultiSelectOptionRow(
                                label = value,
                                isSelected = isChecked,
                                isMutedLabel = false,
                                onClick = { toggleDraftValue(value) },
                                testTagName = "multi_filter_option_${value}"
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onApply(draftSelection) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentPurple,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("multi_filter_apply_button")
            ) {
                Text(
                    text = stringResource(R.string.filters_picker_apply),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("multi_filter_cancel_button")
            ) {
                Text(
                    text = stringResource(R.string.filters_picker_cancel),
                    color = TextMuted
                )
            }
        },
        containerColor = Color.White,
        shape = RoundedCornerShape(16.dp)
    )
}

@Composable
internal fun MultiSelectOptionRow(
    label: String,
    isSelected: Boolean,
    isMutedLabel: Boolean,
    onClick: () -> Unit,
    testTagName: String
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (isSelected) AccentPurple.copy(alpha = 0.08f) else Color.White,
        border = BorderStroke(
            1.dp,
            if (isSelected) AccentPurple else CardBorderColor
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .testTag(testTagName)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Checkbox(
                checked = isSelected,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(
                    checkedColor = AccentPurple,
                    uncheckedColor = TextMuted
                )
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                color = when {
                    isSelected -> AccentPurple
                    isMutedLabel -> TextMuted
                    else -> TextDark
                },
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                fontSize = 13.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/** Single-select Yes/No/Not Set/All dialog obeying Hick's Law (one tap applies immediately). */
@Composable
internal fun BooleanFilterPickerDialog(
    field: FilterFieldDefinition,
    selectedOption: BooleanFilterOption?,
    onSelect: (BooleanFilterOption?) -> Unit,
    onDismiss: () -> Unit
) {
    val choices: List<Triple<BooleanFilterOption?, String, String>> = listOf(
        Triple(null, stringResource(R.string.filters_picker_all), "boolean_filter_option_all"),
        Triple(BooleanFilterOption.YES, stringResource(R.string.filters_boolean_yes), "boolean_filter_option_yes"),
        Triple(BooleanFilterOption.NO, stringResource(R.string.filters_boolean_no), "boolean_filter_option_no"),
        Triple(BooleanFilterOption.NOT_SET, stringResource(R.string.filters_picker_not_set), "boolean_filter_option_not_set")
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.filters_picker_title, field.displayName),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = TextDark,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("boolean_filter_dialog")
            ) {
                choices.forEach { (option, label, tag) ->
                    val isSelected = selectedOption == option
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) AccentPurple.copy(alpha = 0.08f) else Color.White,
                        border = BorderStroke(1.dp, if (isSelected) AccentPurple else CardBorderColor),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onSelect(option) }
                            .testTag(tag)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) AccentPurple else TextDark,
                                fontSize = 14.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                            )
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = AccentPurple,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("boolean_filter_close_button")
            ) {
                Text(
                    text = stringResource(R.string.filters_close),
                    color = TextMuted
                )
            }
        },
        containerColor = Color.White,
        shape = RoundedCornerShape(16.dp)
    )
}
