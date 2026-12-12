package com.example.ui.components

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.example.data.OpsDateTime
import com.example.ui.theme.OpsCyan
import com.example.ui.theme.OpsObsidian
import com.example.ui.theme.OpsSlate
import com.example.ui.theme.OpsSteel
import com.example.ui.theme.OpsWhite
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpsCalendarDatePickerDialog(
    currentDateInput: String,
    titleText: String = "Select Date",
    onDismiss: () -> Unit,
    onDateSelected: (String) -> Unit
) {
    val initialUtcMillis = remember(currentDateInput) {
        parseFormDateToUtcMillis(currentDateInput)
            ?: parseFormDateToUtcMillis(OpsDateTime.todayIso())
    }
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialUtcMillis)

    DatePickerDialog(
        onDismissRequest = onDismiss,
        colors = DatePickerDefaults.colors(containerColor = OpsSlate),
        confirmButton = {
            TextButton(
                onClick = {
                    val selected = datePickerState.selectedDateMillis
                    if (selected != null) {
                        onDateSelected(formatUtcMillisAsDisplayDate(selected))
                    }
                    onDismiss()
                }
            ) {
                Text("Select", color = OpsCyan)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = OpsSteel)
            }
        }
    ) {
        DatePicker(
            state = datePickerState,
            title = { Text(titleText, color = OpsWhite) },
            colors = DatePickerDefaults.colors(
                containerColor = OpsSlate,
                titleContentColor = OpsWhite,
                headlineContentColor = OpsWhite,
                weekdayContentColor = OpsSteel,
                subheadContentColor = OpsSteel,
                navigationContentColor = OpsWhite,
                yearContentColor = OpsWhite,
                currentYearContentColor = OpsCyan,
                selectedYearContentColor = OpsObsidian,
                selectedYearContainerColor = OpsCyan,
                dayContentColor = OpsWhite,
                todayContentColor = OpsCyan,
                todayDateBorderColor = OpsCyan,
                selectedDayContentColor = OpsObsidian,
                selectedDayContainerColor = OpsCyan
            )
        )
    }
}

private fun parseFormDateToUtcMillis(raw: String): Long? {
    val parsed = OpsDateTime.parseFormDateToIso(raw)
    if (!parsed.isIso) return null
    return try {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
            isLenient = false
        }.parse(parsed.value)?.time
    } catch (_: Exception) {
        null
    }
}

private fun formatUtcMillisAsDisplayDate(utcMillis: Long): String =
    SimpleDateFormat("dd/MM/yyyy", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date(utcMillis))
