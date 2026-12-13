package com.nonggaon.app.ui.detail

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nonggaon.app.data.model.Market
import com.nonggaon.app.data.model.PricePoint
import com.nonggaon.app.ui.components.ChangeBadge
import com.nonggaon.app.ui.components.ItemVisual
import com.nonggaon.app.ui.components.PriceChart
import com.nonggaon.app.util.formatDayChange
import com.nonggaon.app.util.formatKoreanDate
import com.nonggaon.app.util.formatPrice

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    viewModel: DetailViewModel,
    market: Market,
    itemId: String,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val latest = state.latest
    var showDatePicker by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

    if (showDatePicker) {
        val initial = state.selectedDate?.let { com.nonggaon.app.util.parseYyyymmdd(it) }
            ?: latest?.let { com.nonggaon.app.util.parseYyyymmdd(it.date) }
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("${state.itemName} 시세") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "뒤로 가기")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (state.loading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        if (state.error != null && state.points.isEmpty()) {
            Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "시세를 불러오지 못했습니다",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = state.error ?: "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            // 헤더 정보
            Row(verticalAlignment = Alignment.CenterVertically) {
                ItemVisual(itemId = itemId, size = 64.dp)
                Column(Modifier.padding(start = 14.dp)) {
                    Text(
                        text = state.itemName,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = buildString {
                            append(market.displayName)
                            latest?.let {
                                append(" · ")
                                append(formatKoreanDate(it.date))
                                if (it.unitName.isNotBlank()) append(" · ${it.unitName}")
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    latest?.source?.takeIf { it.isNotBlank() }?.let { source ->
                        Text(
                            text = "출처: $source",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // 일자 선택
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (state.selectedDate != null) {
                        "${com.nonggaon.app.util.formatKoreanDate(state.selectedDate!!)} 시세"
                    } else {
                        "최신 거래일 시세"
                    },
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

            Spacer(Modifier.height(6.dp))

           // 핵심 가격
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "평균 낙찰가",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(verticalAlignment = Alignment.Bottom) {
                                Text(
                                    text = formatPrice(latest?.avgPrice ?: 0.0),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "원",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 2.dp, bottom = 4.dp),
                                )
                            }
                        }
                        if (latest != null) {
                            ChangeBadge(dayRate = latest.dayRate, dayGap = latest.dayGap)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    // 차트 날짜 범위 안내
                    val chartRange = state.points.firstOrNull()?.date?.let { start ->
                        state.points.lastOrNull()?.date?.let { end ->
                            "${com.nonggaon.app.util.formatKoreanDate(start)} ~ ${com.nonggaon.app.util.formatKoreanDate(end)}"
                        }
                    }
                    if (chartRange != null) {
                        Text(
                            text = chartRange,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    PriceChart(
                        values = state.points.map { it.avgPrice },
                        dates = state.points.map { it.date },
                    )

                    Spacer(Modifier.height(10.dp))
                    // 기간 선택
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(7 to "7일", 30 to "30일", 90 to "90일").forEach { (days, label) ->
                            FilterChip(
                                selected = state.days == days,
                                onClick = { viewModel.selectDays(days) },
                                label = { Text(label) },
                            )
                        }
                    }

                    // 단위 선택 (복수 행이 있을 때만)
                    if (state.units.size > 1) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "거래 단위",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(bottom = 2.dp),
                        ) {
                            state.units.take(6).forEach { unit ->
                                AssistChip(
                                    onClick = { viewModel.selectUnit(unit) },
                                    label = { Text(unit) },
                                    colors = if (unit == state.selectedUnit) {
                                        AssistChipDefaults.assistChipColors(
                                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                                        )
                                    } else {
                                        AssistChipDefaults.assistChipColors()
                                    },
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // 기준일 통계
            if (latest != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    StatCard(Modifier.weight(1f), "평균", formatPrice(latest.avgPrice))
                    StatCard(Modifier.weight(1f), "최고", formatPrice(latest.maxPrice))
                    StatCard(Modifier.weight(1f), "최저", formatPrice(latest.lowPrice))
                }
                Spacer(Modifier.height(10.dp))
                CompareRowCard(latest)
            }

            // 단위별 가격 (기준일 전체 거래단위)
            val unitDate = state.selectedDate ?: state.allPoints.maxOfOrNull { it.date }
            val unitRows = if (unitDate != null) {
                state.allPoints.filter { it.date == unitDate }
                    .groupBy { it.unitName }
                    .values
                    .mapNotNull { rows -> rows.firstOrNull() }
                    .sortedByDescending { it.unitQty }
            } else {
                emptyList()
            }
            if (unitRows.size > 1) {
                Spacer(Modifier.height(16.dp))
                Text("단위별 가격", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${formatKoreanDate(unitDate!!)} 기준 거래단위별 평균가",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        unitRows.forEachIndexed { index, row ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = row.unitName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${formatPrice(row.avgPrice)}원",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                            Text(
                                text = "최고 ${formatPrice(row.maxPrice)} · 최저 ${formatPrice(row.lowPrice)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (index < unitRows.lastIndex) {
                                Spacer(Modifier.height(4.dp))
                                Box(
                                    Modifier.fillMaxWidth().height(1.dp)
                                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                                )
                                Spacer(Modifier.height(4.dp))
                            }
                        }
                    }
                }
            }

            // 등급별 가격
            val grades = state.grades?.grades.orEmpty()
            if (grades.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text("등급별 가격", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        grades.forEachIndexed { index, grade ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = grade.gradeName.ifBlank { grade.gradeCode },
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = "${formatPrice(grade.avgPrice)}원",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            if (index < grades.lastIndex) {
                                Box(
                                    Modifier.fillMaxWidth().height(1.dp)
                                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                                )
                            }
                        }
                        Text(
                            text = "등급은 거래가격 분포 기준(특·상·보통·하)으로 산출됩니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }

            // 법인별 상위 비교
            val corps = state.corps
            if (corps != null && corps.corporations.any { it.avgPrice > 0 }) {
                Spacer(Modifier.height(16.dp))
                Text("도매법인 평균가", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        corps.corporations.filter { it.avgPrice > 0 }
                            .sortedByDescending { it.avgPrice }
                            .take(4)
                            .forEach { corp ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = corp.corpName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = "${formatPrice(corp.avgPrice)}원",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                    }
                }
            }

            // 일자별 개별 낙찰 내역 (행 단위 경락가)
            val auctions = state.auctions
            if (auctions != null && auctions.rows.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text(
                    "일자별 낙찰 내역",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${formatKoreanDate(auctions.date)} · ${auctions.source} 기준 경락가 높은 순",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                AuctionListCard(auctions)
            }

            if (state.fromCache) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "서버 연결이 어려워 저장된 캐시 데이터를 표시하고 있습니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

/** 일자별 개별 낙찰 내역 카드 (경락가 높은 순, 상위 8개 + 전체 보기) */
@Composable
private fun AuctionListCard(auctions: com.nonggaon.app.data.model.AuctionsResponse) {
    var expanded by androidx.compose.runtime.remember(auctions.date, auctions.itemId) {
        androidx.compose.runtime.mutableStateOf(false)
    }
    val sorted = auctions.rows.sortedByDescending { it.price }
    val visible = if (expanded) sorted else sorted.take(8)

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            visible.forEachIndexed { index, row ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = row.breedName.ifBlank { row.itemName },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = listOf(row.spec, row.grade.takeIf { it.isNotBlank() }?.let { "$it 등급" }, "수량 ${formatQty(row.quantity)}")
                                .filterNotNull()
                                .joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "${formatPrice(row.price)}원",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (index < visible.lastIndex) {
                    Box(
                        Modifier.fillMaxWidth().height(1.dp)
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                    )
                }
            }
            if (sorted.size > 8) {
                Spacer(Modifier.height(6.dp))
                androidx.compose.material3.TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text(if (expanded) "접기" else "전체 ${sorted.size}건 보기")
                }
            }
        }
    }
}

private fun formatQty(quantity: Double): String =
    if (quantity == quantity.toLong().toDouble()) quantity.toLong().toString() else quantity.toString()

@Composable
private fun StatCard(modifier: Modifier, label: String, value: String) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(
            Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "원",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CompareRowCard(point: PricePoint) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CompareRow("전일 대비", point.dayRate, point.dayGap)
            CompareRow("7일 전 대비", point.weekRate, point.weekGap)
            CompareRow("전년 대비", point.yearRate, point.yearGap)
        }
    }
}

@Composable
private fun CompareRow(label: String, rate: Double, gap: Double) {
    val formatted = formatDayChange(rate, gap)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (formatted != null) {
            ChangeBadge(dayRate = rate, dayGap = gap)
        } else {
            Text(
                text = "-",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
