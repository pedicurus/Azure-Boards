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
import com.example.domain.WorkItemFormFieldPolicy.FormFieldDefinition
import com.example.domain.WorkItemFormFieldPolicy.FormFieldKind
import com.example.ui.theme.NeumorphicTeal
import com.example.ui.theme.NeumorphicTextSecondary
import com.example.ui.theme.SurfaceBorder
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.TextPrimary

@StringRes
internal fun formFieldTypeLabelRes(kind: FormFieldKind): Int {
    return when (kind) {
        FormFieldKind.PICKLIST -> R.string.filter_type_picklist
        FormFieldKind.IDENTITY -> R.string.filter_type_person
        FormFieldKind.BOOLEAN -> R.string.filter_type_boolean
        FormFieldKind.NUMBER -> R.string.filter_type_number
        FormFieldKind.DATE_TIME -> R.string.filter_type_date
        FormFieldKind.TEXT -> R.string.form_fields_type_text
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CustomizeFormFieldsBottomSheet(
    projectName: String?,
    availableFields: List<FormFieldDefinition>,
    pinnedFieldRefs: List<String>,
    fieldsWithValues: Set<String>,
    onToggleField: (String) -> Unit,
    onClearAllPinned: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }
    val trimmedQuery = searchQuery.trim()
    val isQueryRtl = remember(trimmedQuery) { isAlmostPersian(trimmedQuery) }

    val typeLabels = mapOf(
        FormFieldKind.PICKLIST to stringResource(R.string.filter_type_picklist),
        FormFieldKind.IDENTITY to stringResource(R.string.filter_type_person),
        FormFieldKind.BOOLEAN to stringResource(R.string.filter_type_boolean),
        FormFieldKind.NUMBER to stringResource(R.string.filter_type_number),
        FormFieldKind.DATE_TIME to stringResource(R.string.filter_type_date),
        FormFieldKind.TEXT to stringResource(R.string.form_fields_type_text)
    )

    val pinnedLowerSet = remember(pinnedFieldRefs) {
        pinnedFieldRefs.map { it.lowercase() }.toSet()
    }
    val populatedLowerSet = remember(fieldsWithValues) {
        fieldsWithValues.map { it.lowercase() }.toSet()
    }

    fun matchesSearch(field: FormFieldDefinition): Boolean {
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
        containerColor = SurfaceCard,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
                .testTag("customize_form_fields_sheet")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.form_fields_customize_title),
                        color = TextPrimary,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (!projectName.isNullOrBlank()) {
                        Text(
                            text = stringResource(R.string.form_fields_customize_subtitle, projectName),
                            color = NeumorphicTextSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (pinnedLowerSet.isNotEmpty()) {
                    TextButton(
                        onClick = onClearAllPinned,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("customize_form_fields_clear_all_button")
                    ) {
                        Text(
                            text = stringResource(R.string.form_fields_customize_clear_all),
                            color = NeumorphicTeal,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("customize_form_fields_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.filters_close),
                        tint = NeumorphicTextSecondary,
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
                            color = NeumorphicTextSecondary,
                            fontSize = 13.sp,
                            textAlign = if (isQueryRtl) TextAlign.Right else TextAlign.Left,
                            modifier = Modifier.fillMaxWidth()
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
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Default.Clear,
                                    contentDescription = stringResource(R.string.filters_picker_clear),
                                    tint = NeumorphicTextSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    } else null,
                    textStyle = TextStyle(
                        color = TextPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = if (isQueryRtl) TextAlign.Right else TextAlign.Left,
                        textDirection = if (isQueryRtl) TextDirection.Rtl else TextDirection.Ltr
                    ),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        cursorColor = NeumorphicTeal,
                        focusedBorderColor = NeumorphicTeal,
                        unfocusedBorderColor = SurfaceBorder,
                        focusedContainerColor = SurfaceCard,
                        unfocusedContainerColor = SurfaceCard
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("customize_form_fields_search_input")
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .testTag("customize_form_fields_list")
            ) {
                if (trimmedQuery.isNotEmpty() && filteredBuiltIn.isEmpty() && filteredCustom.isEmpty()) {
                    item(key = "no_matches") {
                        Text(
                            text = stringResource(R.string.filters_customize_no_matches),
                            color = NeumorphicTextSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 16.dp)
                        )
                    }
                } else {
                    if (filteredBuiltIn.isNotEmpty()) {
                        item(key = "header_built_in") {
                            FormFieldGroupHeader(
                                title = stringResource(R.string.filters_customize_built_in_section),
                                count = filteredBuiltIn.size
                            )
                        }
                        items(filteredBuiltIn, key = { "bi_${it.referenceName.lowercase()}" }) { field ->
                            val refLower = field.referenceName.lowercase()
                            CustomizeFormFieldRow(
                                field = field,
                                typeLabel = typeLabels[field.kind].orEmpty(),
                                isPinned = refLower in pinnedLowerSet,
                                hasValue = refLower in populatedLowerSet,
                                onToggle = { onToggleField(field.referenceName) }
                            )
                        }
                    }

                    item(key = "divider_custom") {
                        HorizontalDivider(
                            color = SurfaceBorder,
                            thickness = 1.dp,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    }

                    item(key = "header_custom") {
                        FormFieldGroupHeader(
                            title = stringResource(R.string.filters_customize_custom_section),
                            count = filteredCustom.size
                        )
                    }

                    if (filteredCustom.isEmpty()) {
                        item(key = "empty_custom") {
                            Text(
                                text = stringResource(R.string.filters_customize_no_custom_fields),
                                color = NeumorphicTextSecondary,
                                fontSize = 12.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                                    .testTag("customize_form_fields_empty_custom")
                            )
                        }
                    } else {
                        items(filteredCustom, key = { "cu_${it.referenceName.lowercase()}" }) { field ->
                            val refLower = field.referenceName.lowercase()
                            CustomizeFormFieldRow(
                                field = field,
                                typeLabel = typeLabels[field.kind].orEmpty(),
                                isPinned = refLower in pinnedLowerSet,
                                hasValue = refLower in populatedLowerSet,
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
                    containerColor = NeumorphicTeal,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("customize_form_fields_done_button")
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
private fun FormFieldGroupHeader(
    title: String,
    count: Int
) {
    Text(
        text = "$title ($count)",
        color = NeumorphicTextSecondary,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
    )
}

@Composable
private fun CustomizeFormFieldRow(
    field: FormFieldDefinition,
    typeLabel: String,
    isPinned: Boolean,
    hasValue: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isPinned) NeumorphicTeal.copy(alpha = 0.08f) else SurfaceCard,
        border = BorderStroke(
            1.dp,
            if (isPinned) NeumorphicTeal.copy(alpha = 0.45f) else SurfaceBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onToggle)
            .testTag("customize_form_field_row_${field.referenceName}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Checkbox(
                checked = isPinned,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(
                    checkedColor = NeumorphicTeal,
                    uncheckedColor = NeumorphicTextSecondary
                )
            )
            Spacer(modifier = Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = field.displayName,
                    color = if (isPinned) NeumorphicTeal else TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = if (isPinned) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (field.isCustom) {
                    Text(
                        text = stringResource(R.string.filters_customize_custom_field_subtitle),
                        color = NeumorphicTextSecondary,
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
                    modifier = Modifier.testTag("customize_form_field_type_badge_${field.referenceName}")
                ) {
                    Text(
                        text = typeLabel,
                        color = NeumorphicTextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
            if (hasValue) {
                Spacer(modifier = Modifier.width(6.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = NeumorphicTeal.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = stringResource(R.string.form_fields_customize_set_badge),
                        color = NeumorphicTeal,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}
