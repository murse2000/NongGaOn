package com.nonggaon.app.ui.components

import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import java.time.LocalDate
import java.time.ZoneOffset

/** yyyyMMdd 문자열을 DatePicker용 UTC 자정 밀리로 변환 */
fun localDateToMillis(date: LocalDate): Long =
    date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

/** UTC 자정 밀리를 LocalDate로 변환 */
fun millisToLocalDate(millis: Long): LocalDate =
    LocalDate.ofEpochDay(millis / 86_400_000L)

/** 미래 날짜는 선택할 수 없게 제한하는 SelectableDates */
@OptIn(ExperimentalMaterial3Api::class)
private object NoFutureDates : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long): Boolean {
        val todayMillis = localDateToMillis(LocalDate.now())
        return utcTimeMillis <= todayMillis
    }

    override fun isSelectableYear(year: Int): Boolean = year <= LocalDate.now().year
}

/** 시세 조회용 날짜 선택 다이얼로그 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NongGaOnDatePickerDialog(
    initialDate: LocalDate?,
    onDismiss: () -> Unit,
    onSelect: (LocalDate) -> Unit,
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initialDate?.let { localDateToMillis(it) }
            ?: localDateToMillis(LocalDate.now()),
        selectableDates = NoFutureDates,
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val selected = state.selectedDateMillis?.let { millisToLocalDate(it) }
                    if (selected != null) onSelect(selected)
                    else onDismiss()
                },
            ) { Text("선택") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("취소") }
        },
    ) {
        DatePicker(state = state, showModeToggle = false)
    }
}
