package com.example.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.example.domain.WorkItemFilterModels.FilterFieldDefinition
import com.example.domain.WorkItemFilterModels.FilterFieldKind
import com.example.ui.screens.AccentPurple
import com.example.ui.screens.CardBorderColor
import com.example.ui.screens.TextDark
import com.example.ui.screens.TextMuted

@StringRes
internal fun filterTypeLabelRes(kind: FilterFieldKind): Int {
    return when (kind) {
        FilterFieldKind.IDENTITY -> R.string.filter_type_person
        FilterFieldKind.PICKLIST -> R.string.filter_type_picklist
        FilterFieldKind.TAGS -> R.string.filter_type_tags
        FilterFieldKind.AREA_PATH,
        FilterFieldKind.ITERATION_PATH -> R.string.filter_type_tree
        FilterFieldKind.BOOLEAN -> R.string.filter_type_boolean
        FilterFieldKind.NUMBER -> R.string.filter_type_number
        FilterFieldKind.DATE_TIME -> R.string.filter_type_date
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CustomizeFiltersBottomSheet(
    projectName: String?,
    availableFields: List<FilterFieldDefinition>,
    activeFieldRefs: Set<String>,
    fieldsWithActiveValues: Set<String>,
    onToggleField: (String) -> Unit,
    onResetToDefaults: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }
    val trimmedQuery = searchQuery.trim()
    val isQueryRtl = remember(trimmedQuery) { isAlmostPersian(trimmedQuery) }

    val typeLabels = mapOf(
        FilterFieldKind.IDENTITY to stringResource(R.string.filter_type_person),
        FilterFieldKind.PICKLIST to stringResource(R.string.filter_type_picklist),
        FilterFieldKind.TAGS to stringResource(R.string.filter_type_tags),
        FilterFieldKind.AREA_PATH to stringResource(R.string.filter_type_tree),
        FilterFieldKind.ITERATION_PATH to stringResource(R.string.filter_type_tree),
        FilterFieldKind.BOOLEAN to stringResource(R.string.filter_type_boolean),
        FilterFieldKind.NUMBER to stringResource(R.string.filter_type_number),
        FilterFieldKind.DATE_TIME to stringResource(R.string.filter_type_date)
    )

    val activeLowerSet = remember(activeFieldRefs) {
        activeFieldRefs.map { it.lowercase() }.toSet()
    }
    val filteredValueLowerSet = remember(fieldsWithActiveValues) {
        fieldsWithActiveValues.map { it.lowercase() }.toSet()
    }

    fun matchesSearch(field: FilterFieldDefinition): Boolean {
        if (trimmedQuery.isEmpty()) return true
        val typeText = typeLabels[field.kind].orEmpty()
        return field.displayName.contains(trimmedQuery, ignoreCase = true) ||
            field.referenceName.contains(trimmedQuery, ignoreCase = true) ||
            typeText.contains(trimmedQuery, ignoreCase = true)
    }

    val filteredBuiltIn = remember(availableFields, trimmedQuery, typeLabels) {
        availableFields.filter { !it.isCustom && matchesSearch(it) }
    }
    val filteredCustom = remember(availableFields, trimmedQuery, typeLabels) {
        availableFields.filter { it.isCustom && matchesSearch(it) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.White,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
                .testTag("customize_filters_sheet")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.filters_customize_title),
                        color = TextDark,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (!projectName.isNullOrBlank()) {
                        Text(
                            text = stringResource(R.string.filters_customize_subtitle, projectName),
                            color = TextMuted,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                TextButton(
                    onClick = onResetToDefaults,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("customize_filters_defaults_button")
                ) {
                    Text(
                        text = stringResource(R.string.filters_customize_defaults),
                        color = AccentPurple,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("customize_filters_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.filters_close),
                        tint = TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            CompositionLocalProvider(
                LocalLayoutDirection provides if (isQueryRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.filters_customize_search_placeholder),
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
                        .testTag("customize_filters_search_input")
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .testTag("customize_filters_list")
            ) {
                if (trimmedQuery.isNotEmpty() && filteredBuiltIn.isEmpty() && filteredCustom.isEmpty()) {
                    item(key = "no_matches") {
                        Text(
                            text = stringResource(R.string.filters_customize_no_matches),
                            color = TextMuted,
                            fontSize = 13.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 16.dp)
                        )
                    }
                } else {
                    if (filteredBuiltIn.isNotEmpty()) {
                        item(key = "header_built_in") {
                            FilterGroupHeader(
                                title = stringResource(R.string.filters_customize_built_in_section),
                                count = filteredBuiltIn.size
                            )
                        }
                        items(filteredBuiltIn, key = { "bi_${it.referenceName.lowercase()}" }) { field ->
                            val refLower = field.referenceName.lowercase()
                            CustomizeFilterRow(
                                field = field,
                                typeLabel = typeLabels[field.kind].orEmpty(),
                                isEnabled = refLower in activeLowerSet,
                                hasActiveValue = refLower in filteredValueLowerSet,
                                onToggle = { onToggleField(field.referenceName) }
                            )
                        }
                    }

                    item(key = "divider_custom") {
                        HorizontalDivider(
                            color = CardBorderColor,
                            thickness = 1.dp,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }

                    item(key = "header_custom") {
                        FilterGroupHeader(
                            title = stringResource(R.string.filters_customize_custom_section),
                            count = filteredCustom.size
                        )
                    }

                    if (filteredCustom.isEmpty()) {
                        item(key = "empty_custom") {
                            Text(
                                text = stringResource(R.string.filters_customize_no_custom_fields),
                                color = TextMuted,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                                    .testTag("customize_filters_empty_custom")
                            )
                        }
                    } else {
                        items(filteredCustom, key = { "cu_${it.referenceName.lowercase()}" }) { field ->
                            val refLower = field.referenceName.lowercase()
                            CustomizeFilterRow(
                                field = field,
                                typeLabel = typeLabels[field.kind].orEmpty(),
                                isEnabled = refLower in activeLowerSet,
                                hasActiveValue = refLower in filteredValueLowerSet,
                                onToggle = { onToggleField(field.referenceName) }
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AccentPurple,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("customize_filters_done_button")
            ) {
                Text(
                    text = stringResource(R.string.filters_customize_done),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun FilterGroupHeader(
    title: String,
    count: Int
) {
    Text(
        text = "$title ($count)",
        color = TextMuted,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
    )
}

@Composable
private fun CustomizeFilterRow(
    field: FilterFieldDefinition,
    typeLabel: String,
    isEnabled: Boolean,
    hasActiveValue: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isEnabled) AccentPurple.copy(alpha = 0.07f) else Color.White,
        border = BorderStroke(
            1.dp,
            if (isEnabled) AccentPurple.copy(alpha = 0.45f) else CardBorderColor
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onToggle)
            .testTag("customize_filter_row_${field.referenceName}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Checkbox(
                checked = isEnabled,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(
                    checkedColor = AccentPurple,
                    uncheckedColor = TextMuted
                )
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = field.displayName,
                    color = if (isEnabled) AccentPurple else TextDark,
                    fontSize = 14.sp,
                    fontWeight = if (isEnabled) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (field.isCustom) {
                    Text(
                        text = stringResource(R.string.filters_customize_custom_field_subtitle),
                        color = TextMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (typeLabel.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFFF3F5FA),
                    modifier = Modifier.testTag("customize_filter_type_badge_${field.referenceName}")
                ) {
                    Text(
                        text = typeLabel,
                        color = TextMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            if (hasActiveValue) {
                Spacer(modifier = Modifier.width(6.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = AccentPurple.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = stringResource(R.string.filters_customize_active_badge),
                        color = AccentPurple,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}
