package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.domain.WorkItemFilterDateUtils
import com.example.domain.WorkItemFilterModels.DateFilterPreset
import com.example.domain.WorkItemFilterModels.FieldFilterValue
import com.example.domain.WorkItemFilterModels.FilterFieldDefinition
import com.example.domain.WorkItemFilterPolicy
import com.example.ui.screens.AccentPurple
import com.example.ui.screens.CardBorderColor
import com.example.ui.screens.TextDark
import com.example.ui.screens.TextMuted

/**
 * Number filter dialog supporting Min–Max range and Exact value modes plus Not Set.
 */
@Composable
internal fun NumberFilterPickerDialog(
    field: FilterFieldDefinition,
    currentFilter: FieldFilterValue.NumberFilter?,
    onApply: (FieldFilterValue.NumberFilter?) -> Unit,
    onDismiss: () -> Unit
) {
    var isExactMode by remember(field.referenceName, currentFilter) {
        mutableStateOf(currentFilter?.exactValue != null)
    }
    var exactText by remember(field.referenceName, currentFilter) {
        mutableStateOf(currentFilter?.exactValue?.let { WorkItemFilterPolicy.formatCleanNumber(it) }.orEmpty())
    }
    var minText by remember(field.referenceName, currentFilter) {
        mutableStateOf(currentFilter?.minValue?.let { WorkItemFilterPolicy.formatCleanNumber(it) }.orEmpty())
    }
    var maxText by remember(field.referenceName, currentFilter) {
        mutableStateOf(currentFilter?.maxValue?.let { WorkItemFilterPolicy.formatCleanNumber(it) }.orEmpty())
    }
    var includeNotSet by remember(field.referenceName, currentFilter) {
        mutableStateOf(currentFilter?.includeNotSet == true)
    }

    val exactParsed = exactText.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()?.takeIf { it.isFinite() }
    val minParsed = minText.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()?.takeIf { it.isFinite() }
    val maxParsed = maxText.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()?.takeIf { it.isFinite() }

    val hasInvalidInput = if (isExactMode) {
        exactText.trim().isNotEmpty() && exactParsed == null
    } else {
        (minText.trim().isNotEmpty() && minParsed == null) ||
            (maxText.trim().isNotEmpty() && maxParsed == null)
    }

    val hasAnyDraft = exactText.isNotBlank() || minText.isNotBlank() || maxText.isNotBlank() || includeNotSet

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
                if (hasAnyDraft) {
                    TextButton(
                        onClick = {
                            exactText = ""
                            minText = ""
                            maxText = ""
                            includeNotSet = false
                        },
                        modifier = Modifier.testTag("number_filter_clear_button")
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
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("number_filter_dialog")
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SegmentedChoiceButton(
                        label = stringResource(R.string.filters_number_mode_range),
                        isSelected = !isExactMode,
                        onClick = { isExactMode = false },
                        testTagName = "number_filter_mode_range",
                        modifier = Modifier.weight(1f)
                    )
                    SegmentedChoiceButton(
                        label = stringResource(R.string.filters_number_mode_exact),
                        isSelected = isExactMode,
                        onClick = { isExactMode = true },
                        testTagName = "number_filter_mode_exact",
                        modifier = Modifier.weight(1f)
                    )
                }

                if (isExactMode) {
                    NumericInputField(
                        value = exactText,
                        onValueChange = { exactText = it },
                        label = stringResource(R.string.filters_number_exact_label),
                        isError = exactText.trim().isNotEmpty() && exactParsed == null,
                        testTagName = "number_filter_exact_input",
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        NumericInputField(
                            value = minText,
                            onValueChange = { minText = it },
                            label = stringResource(R.string.filters_number_min_label),
                            isError = minText.trim().isNotEmpty() && minParsed == null,
                            testTagName = "number_filter_min_input",
                            modifier = Modifier.weight(1f)
                        )
                        NumericInputField(
                            value = maxText,
                            onValueChange = { maxText = it },
                            label = stringResource(R.string.filters_number_max_label),
                            isError = maxText.trim().isNotEmpty() && maxParsed == null,
                            testTagName = "number_filter_max_input",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (hasInvalidInput) {
                    Text(
                        text = stringResource(R.string.filters_number_invalid_hint),
                        color = Color(0xFFE11D48),
                        fontSize = 12.sp,
                        modifier = Modifier.testTag("number_filter_error_text")
                    )
                }

                MultiSelectOptionRow(
                    label = stringResource(R.string.filters_include_not_set),
                    isSelected = includeNotSet,
                    isMutedLabel = true,
                    onClick = { includeNotSet = !includeNotSet },
                    testTagName = "number_filter_not_set_toggle"
                )
            }
        },
        confirmButton = {
            Button(
                enabled = !hasInvalidInput,
                onClick = {
                    val result = if (isExactMode) {
                        FieldFilterValue.NumberFilter(
                            exactValue = exactParsed,
                            includeNotSet = includeNotSet
                        )
                    } else {
                        FieldFilterValue.NumberFilter(
                            minValue = minParsed,
                            maxValue = maxParsed,
                            includeNotSet = includeNotSet
                        )
                    }
                    onApply(result.takeIf { it.isActive })
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentPurple,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("number_filter_apply_button")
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
                    .testTag("number_filter_cancel_button")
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

/**
 * Date/Time filter dialog with quick presets (Today, Last 7d, Last 30d, This month),
 * custom From–To date pickers, and Not Set toggle.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun DateFilterPickerDialog(
    field: FilterFieldDefinition,
    currentFilter: FieldFilterValue.DateFilter?,
    onApply: (FieldFilterValue.DateFilter?) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedPreset by remember(field.referenceName, currentFilter) {
        mutableStateOf(currentFilter?.preset)
    }
    var startEpochDay by remember(field.referenceName, currentFilter) {
        mutableStateOf(currentFilter?.startEpochDay)
    }
    var endEpochDay by remember(field.referenceName, currentFilter) {
        mutableStateOf(currentFilter?.endEpochDay)
    }
    var includeNotSet by remember(field.referenceName, currentFilter) {
        mutableStateOf(currentFilter?.includeNotSet == true)
    }
    var pickingBound by remember { mutableStateOf<String?>(null) }

    val presets = listOf(
        Triple(DateFilterPreset.TODAY, stringResource(R.string.filters_date_preset_today), "date_filter_preset_today"),
        Triple(DateFilterPreset.LAST_7_DAYS, stringResource(R.string.filters_date_preset_last_7), "date_filter_preset_last_7"),
        Triple(DateFilterPreset.LAST_30_DAYS, stringResource(R.string.filters_date_preset_last_30), "date_filter_preset_last_30"),
        Triple(DateFilterPreset.THIS_MONTH, stringResource(R.string.filters_date_preset_this_month), "date_filter_preset_this_month")
    )

    val hasAnyDraft = selectedPreset != null || startEpochDay != null || endEpochDay != null || includeNotSet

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
                if (hasAnyDraft) {
                    TextButton(
                        onClick = {
                            selectedPreset = null
                            startEpochDay = null
                            endEpochDay = null
                            includeNotSet = false
                        },
                        modifier = Modifier.testTag("date_filter_clear_button")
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
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("date_filter_dialog")
            ) {
                Text(
                    text = stringResource(R.string.filters_date_presets_header),
                    color = TextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    presets.forEach { (preset, label, tag) ->
                        val isSelected = selectedPreset == preset
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) AccentPurple.copy(alpha = 0.12f) else Color.White,
                            border = BorderStroke(1.dp, if (isSelected) AccentPurple else CardBorderColor),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clickable {
                                    if (isSelected) {
                                        selectedPreset = null
                                    } else {
                                        selectedPreset = preset
                                        startEpochDay = null
                                        endEpochDay = null
                                    }
                                }
                                .testTag(tag)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = label,
                                    color = if (isSelected) AccentPurple else TextDark,
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                Text(
                    text = stringResource(R.string.filters_date_custom_range_header),
                    color = TextMuted,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )

                DateBoundButtonRow(
                    label = stringResource(R.string.filters_date_from_label),
                    epochDay = startEpochDay,
                    onClick = { pickingBound = "from" },
                    onClear = { startEpochDay = null },
                    testTagName = "date_filter_from_button"
                )
                DateBoundButtonRow(
                    label = stringResource(R.string.filters_date_to_label),
                    epochDay = endEpochDay,
                    onClick = { pickingBound = "to" },
                    onClear = { endEpochDay = null },
                    testTagName = "date_filter_to_button"
                )

                MultiSelectOptionRow(
                    label = stringResource(R.string.filters_include_not_set),
                    isSelected = includeNotSet,
                    isMutedLabel = true,
                    onClick = { includeNotSet = !includeNotSet },
                    testTagName = "date_filter_not_set_toggle"
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val result = FieldFilterValue.DateFilter(
                        preset = selectedPreset,
                        startEpochDay = if (selectedPreset == null) startEpochDay else null,
                        endEpochDay = if (selectedPreset == null) endEpochDay else null,
                        includeNotSet = includeNotSet
                    )
                    onApply(result.takeIf { it.isActive })
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentPurple,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("date_filter_apply_button")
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
                    .testTag("date_filter_cancel_button")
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

    val activeBound = pickingBound
    if (activeBound != null) {
        val initialDay = if (activeBound == "from") startEpochDay else endEpochDay
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialDay?.let { WorkItemFilterDateUtils.epochDayToEpochMillis(it) }
        )
        DatePickerDialog(
            onDismissRequest = { pickingBound = null },
            confirmButton = {
                TextButton(
                    onClick = {
                        val chosenMillis = pickerState.selectedDateMillis
                        if (chosenMillis != null) {
                            val chosenDay = WorkItemFilterDateUtils.epochMillisToEpochDay(chosenMillis)
                            selectedPreset = null
                            if (activeBound == "from") {
                                startEpochDay = chosenDay
                            } else {
                                endEpochDay = chosenDay
                            }
                        }
                        pickingBound = null
                    }
                ) {
                    Text(stringResource(R.string.filters_date_select_confirm), color = AccentPurple)
                }
            },
            dismissButton = {
                TextButton(onClick = { pickingBound = null }) {
                    Text(stringResource(R.string.filters_picker_cancel), color = TextMuted)
                }
            }
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@Composable
private fun SegmentedChoiceButton(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    testTagName: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (isSelected) AccentPurple.copy(alpha = 0.12f) else Color.White,
        border = BorderStroke(1.dp, if (isSelected) AccentPurple else CardBorderColor),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick)
            .testTag(testTagName)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                text = label,
                color = if (isSelected) AccentPurple else TextDark,
                fontSize = 13.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
            )
        }
    }
}

@Composable
private fun NumericInputField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    isError: Boolean,
    testTagName: String,
    modifier: Modifier = Modifier
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 12.sp) },
        isError = isError,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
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
        modifier = modifier.testTag(testTagName)
    )
}

@Composable
private fun DateBoundButtonRow(
    label: String,
    epochDay: Long?,
    onClick: () -> Unit,
    onClear: () -> Unit,
    testTagName: String
) {
    val formattedDate = remember(epochDay) {
        epochDay?.let { WorkItemFilterDateUtils.formatEpochDayToIso(it) }
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (epochDay != null) AccentPurple.copy(alpha = 0.06f) else Color.White,
        border = BorderStroke(1.dp, if (epochDay != null) AccentPurple else CardBorderColor),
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
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.DateRange,
                contentDescription = null,
                tint = if (epochDay != null) AccentPurple else TextMuted,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "$label:",
                color = TextMuted,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = formattedDate ?: stringResource(R.string.filters_date_any),
                color = if (epochDay != null) AccentPurple else TextMuted,
                fontSize = 13.sp,
                fontWeight = if (epochDay != null) FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.weight(1f)
            )
            if (epochDay != null) {
                IconButton(onClick = onClear) {
                    Icon(
                        imageVector = Icons.Default.Clear,
                        contentDescription = stringResource(R.string.filters_picker_clear),
                        tint = TextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}
