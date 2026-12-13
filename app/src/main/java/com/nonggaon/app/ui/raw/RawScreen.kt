package com.nonggaon.app.ui.raw

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nonggaon.app.data.model.DEFAULT_ITEMS
import com.nonggaon.app.data.model.Market
import com.nonggaon.app.data.model.RawSource
import com.nonggaon.app.util.formatKoreanDate

/**
 * Raw 데이터 탭: 정규화 전 원본 응답을 소스별로 그대로 보여준다.
 */
@Composable
fun RawScreen(viewModel: RawViewModel) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    var showDatePicker by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    if (showDatePicker) {
        val initial = state.selectedDate?.let { com.nonggaon.app.util.parseYyyymmdd(it) }
            ?: state.data?.let { com.nonggaon.app.util.parseYyyymmdd(it.date) }
            ?: java.time.LocalDate.now()
        com.nonggaon.app.ui.components.NongGaOnDatePickerDialog(
            initialDate = initial,
            onDismiss = { showDatePicker = false },
            onSelect = { picked ->
                showDatePicker = false
                viewModel.selectDate(com.nonggaon.app.data.repository.yyyymmdd(picked))
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Raw 데이터",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = "정규화 전 원본 응답 그대로",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = viewModel::refresh) {
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = "새로고침",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        // 시장 선택
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Market.entries.forEach { market ->
                FilterChip(
                    selected = state.market == market,
                    onClick = { viewModel.selectMarket(market) },
                    label = { Text(market.displayName) },
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // 품목 선택
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState()),
        ) {
            DEFAULT_ITEMS.forEach { item ->
                FilterChip(
                    selected = state.selectedItem.itemId == item.itemId,
                    onClick = { viewModel.selectItem(item) },
                    label = { Text(item.name) },
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // 날짜 선택 + JSON 복사
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = state.data?.let { formatKoreanDate(it.date) }
                    ?: state.selectedDate?.let { formatKoreanDate(it) }
                    ?: "최신 거래일",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            androidx.compose.material3.TextButton(onClick = { showDatePicker = true }) {
                Text("날짜 선택")
            }
            if (state.selectedDate != null) {
                androidx.compose.material3.TextButton(onClick = { viewModel.selectDate(null) }) {
                    Text("최신으로")
                }
            }
        }

        val json = state.rawJson
        if (json != null) {
            OutlinedButton(
                onClick = {
                    copyToClipboard(context, "원본 JSON", json)
                    copied = true
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (copied) "JSON이 복사됐습니다" else "원본 JSON 복사")
            }
            Spacer(Modifier.height(12.dp))
        }

        when {
            state.loading -> {
                Box(
                    Modifier.fillMaxWidth().height(240.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "원본 데이터를 불러오는 중입니다…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            state.error != null -> {
                Column(
                    modifier = Modifier.padding(vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "원본 데이터를 불러오지 못했습니다",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = state.error ?: "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = viewModel::refresh) { Text("다시 시도") }
                }
            }
            else -> {
                val data = state.data
                if (data != null) {
                    data.sources.forEach { source ->
                        SourceSection(source)
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun SourceSection(source: RawSource) {
    var expanded by remember(source.name) { mutableStateOf(false) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = source.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${source.rows.size}건",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (source.rows.isNotEmpty()) {
                    IconButton(onClick = { expanded = !expanded }) {
                        Icon(
                            if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                            contentDescription = if (expanded) "접기" else "펼치기",
                        )
                    }
                }
            }

            if (expanded) {
                Spacer(Modifier.height(8.dp))
                source.rows.forEachIndexed { index, row ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = "행 ${index + 1}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        row.forEach { (key, value) ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                            ) {
                                Text(
                                    text = key,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = formatRawValue(value),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                    if (index < source.rows.lastIndex) {
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
    }
}

private fun formatRawValue(value: Any?): String = when (value) {
    null -> "-"
    is Double -> if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
    else -> value.toString()
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
