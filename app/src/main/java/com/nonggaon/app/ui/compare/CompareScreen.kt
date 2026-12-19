package com.nonggaon.app.ui.compare

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nonggaon.app.data.model.CorpPrice
import com.nonggaon.app.data.model.DEFAULT_ITEMS
import com.nonggaon.app.ui.components.ChangeBadge
import com.nonggaon.app.ui.theme.LeafGreen
import com.nonggaon.app.util.formatKoreanDate
import com.nonggaon.app.util.formatPrice
import com.nonggaon.app.util.formatQuantity

@Composable
fun CompareScreen(viewModel: CompareViewModel) {
    val state by viewModel.state.collectAsState()
    val corps = state.corps

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        Text(
            text = "법인별 낙찰가",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = "도매법인(청과)별 기준일 품목·등급 가격 비교",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )

        // 시장 선택 (법인별 비교 제공 시장만: 가락·강서)
        Spacer(Modifier.height(8.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            state.markets.forEach { market ->
                FilterChip(
                    selected = state.market.code == market.code,
                    onClick = { viewModel.selectMarket(market) },
                    label = { Text(market.displayName, maxLines = 1, softWrap = false) },
                )
            }
        }

        // 품목 선택
        Spacer(Modifier.height(4.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            DEFAULT_ITEMS.forEach { item ->
                FilterChip(
                    selected = state.selectedItem.itemId == item.itemId,
                    onClick = { viewModel.selectItem(item) },
                    label = { Text(item.name, maxLines = 1, softWrap = false) },
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        when {
            state.loading -> {
                Box(
                    Modifier.fillMaxWidth().height(140.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator()
                }
            }
            state.error != null -> {
                Column(
                    modifier = Modifier.padding(vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        Icons.Filled.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(36.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "법인별 시세를 불러오지 못했습니다",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = state.error ?: "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            corps != null -> {
                val selectedGrade = corps.grades.firstOrNull { it.gradeCode == state.selectedGrade }
                Text(
                    text = "${corps.itemName} · ${formatKoreanDate(corps.date)}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                // 등급 선택: 전체(법인별 전체 평균) / 특·상·보통·하(경매결과 출하자 등급)
                if (corps.grades.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        FilterChip(
                            selected = selectedGrade == null,
                            onClick = { viewModel.selectGrade(CompareViewModel.GRADE_ALL) },
                            label = { Text("전체", maxLines = 1, softWrap = false) },
                        )
                        corps.grades.forEach { grade ->
                            FilterChip(
                                selected = grade.gradeCode == selectedGrade?.gradeCode,
                                onClick = { viewModel.selectGrade(grade.gradeCode) },
                                label = { Text(grade.gradeName, maxLines = 1, softWrap = false) },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                if (selectedGrade == null) {
                    // 전체 평균 (BIX 법인별가격: 공사 산출 전체 평균)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "전체 평균 ",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = if (corps.todayAvg > 0) "${formatPrice(corps.todayAvg)}원" else "-",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.size(8.dp))
                        ChangeBadge(dayRate = corps.dayRate, dayGap = 0.0, compact = true)
                    }
                    Spacer(Modifier.height(8.dp))

                    val active = corps.corporations
                        .filter { it.avgPrice > 0 }
                        .sortedByDescending { it.avgPrice }
                    CorpListCard(
                        active = active,
                        showQuantity = false,
                        emptyText = if (corps.grades.isNotEmpty()) {
                            "전체 평균 데이터가 없습니다. 등급 칩에서 등급을 선택해 확인해 보세요."
                        } else {
                            "해당 기준일의 법인별 거래 데이터가 없습니다."
                        },
                    )
                } else {
                    // 등급별 평균 (경매결과의 출하자 부여 등급, 대표 단위 거래량 가중평균)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${selectedGrade.gradeLabel} 평균 ",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = if (selectedGrade.avgPrice > 0) {
                                "${formatPrice(selectedGrade.avgPrice)}원"
                            } else {
                                "-"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (corps.gradeUnit.isNotBlank()) {
                            Spacer(Modifier.size(8.dp))
                            Text(
                                text = "${corps.gradeUnit} 기준",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "출하자 부여 등급 · 거래량 가중평균",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))

                    val active = selectedGrade.corporations
                        .filter { it.avgPrice > 0 }
                        .sortedByDescending { it.avgPrice }
                    CorpListCard(
                        active = active,
                        showQuantity = true,
                        emptyText = "해당 등급(${selectedGrade.gradeName})의 거래 데이터가 없습니다.",
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = buildString {
                append(
                    "가락시장·강서시장 도매법인별 가격입니다. 동아청과는 거래정보시스템 공개 항목에 포함되지 않아 표시되지 않습니다. ",
                )
                if (corps?.grades?.isNotEmpty() == true) {
                    append(
                        "\n\n등급별 가격은 도매법인 경매결과의 출하자 부여 등급(특(1등)·상(2등)·보통(3등)·4등 이하)을 특·상·보통·하로 묶어, ",
                    )
                    append("대표 거래단위")
                    val unit = corps.gradeUnit
                    if (unit.isNotBlank()) append("($unit)")
                    append(
                        " 기준 거래량 가중평균한 값입니다. 공사가 경매가격 분포로 산출하는 등급(특·상·보통·하)과는 기준이 다릅니다.",
                    )
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun CorpListCard(
    active: List<CorpPrice>,
    showQuantity: Boolean,
    emptyText: String,
) {
    val maxAvg = active.maxOfOrNull { it.avgPrice } ?: 1.0
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            if (active.isEmpty()) {
                Text(
                    text = emptyText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                active.forEachIndexed { index, corp ->
                    CorpRow(
                        name = corp.corpName,
                        avg = corp.avgPrice,
                        maxPrice = corp.maxPrice,
                        lowPrice = corp.lowPrice,
                        quantity = if (showQuantity) corp.quantity else 0.0,
                        ratio = (corp.avgPrice / maxAvg).toFloat().coerceIn(0f, 1f),
                    )
                    if (index < active.lastIndex) {
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun CorpRow(
    name: String,
    avg: Double,
    maxPrice: Double,
    lowPrice: Double,
    quantity: Double,
    ratio: Float,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${formatPrice(avg)}원",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            if (ratio > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(ratio)
                        .height(8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(LeafGreen),
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = buildString {
                append("최고 ${formatPrice(maxPrice)} · 최저 ${formatPrice(lowPrice)}")
                if (quantity > 0.0) append(" · 수량 ${formatQuantity(quantity)}")
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
