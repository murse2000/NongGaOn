package com.nonggaon.app.ui.compare

import android.content.Intent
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
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nonggaon.app.data.model.CorpBreakdownEntry
import com.nonggaon.app.data.model.CorpGrade
import com.nonggaon.app.data.model.CorpGradeUnit
import com.nonggaon.app.data.model.CorpPrice
import com.nonggaon.app.data.model.DEFAULT_ITEMS
import com.nonggaon.app.ui.components.ChangeBadge
import com.nonggaon.app.ui.components.PriceChart
import com.nonggaon.app.ui.theme.LeafGreen
import com.nonggaon.app.util.formatKoreanDate
import com.nonggaon.app.util.formatPercentValue
import com.nonggaon.app.util.formatPrice
import com.nonggaon.app.util.formatQuantity
import com.nonggaon.app.util.formatSharePercent

@Composable
fun CompareScreen(viewModel: CompareViewModel, onOpenAlerts: () -> Unit = {}) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val corps = state.corps
    val gradeUnit = corps?.let { resolveGradeUnit(it, state.selectedUnit) }
    val grades = gradeUnit?.grades.orEmpty()
    val selectedGrade = grades.firstOrNull { it.gradeCode == state.selectedGrade }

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
            text = "도매법인(청과)별 품목·등급 가격 비교, 추이 및 낙찰 분석",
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
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${corps.itemName} · ${formatKoreanDate(corps.date)}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onOpenAlerts,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            horizontal = 8.dp,
                            vertical = 4.dp,
                        ),
                    ) {
                        Text("알림")
                    }
                    TextButton(
                        onClick = {
                            val unitName = gradeUnit?.unitName.orEmpty()
                            val csv = CompareCsv.build(
                                marketName = state.market.displayName,
                                corps = corps,
                                grade = selectedGrade,
                                unitName = unitName,
                            )
                            val fileName = "농가온_${state.market.displayName}_" +
                                "${corps.itemName.trim().replace(" ", "_")}_" +
                                "${selectedGrade?.gradeName ?: "전체"}_${corps.date}.csv"
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, fileName)
                                putExtra(Intent.EXTRA_TITLE, fileName)
                                putExtra(Intent.EXTRA_TEXT, csv)
                            }
                            context.startActivity(Intent.createChooser(send, "시세 공유 (CSV)"))
                        },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            horizontal = 8.dp,
                            vertical = 4.dp,
                        ),
                    ) {
                        Text("CSV 공유")
                    }
                }

                // 등급 선택: 전체(법인별 전체 평균) / 특·상·보통·하(경매결과 출하자 등급)
                if (grades.isNotEmpty()) {
                    Spacer(Modifier.height(2.dp))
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
                        grades.forEach { grade ->
                            FilterChip(
                                selected = grade.gradeCode == selectedGrade?.gradeCode,
                                onClick = { viewModel.selectGrade(grade.gradeCode) },
                                label = { Text(grade.gradeName, maxLines = 1, softWrap = false) },
                            )
                        }
                    }
                    // 거래단위 선택 (등급을 볼 때, 단위가 2개 이상일 때만)
                    if (selectedGrade != null && corps.gradeUnits.size > 1) {
                        Spacer(Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            corps.gradeUnits.forEach { unitOption ->
                                FilterChip(
                                    selected = unitOption.unitName == gradeUnit?.unitName,
                                    onClick = { viewModel.selectUnit(unitOption.unitName) },
                                    label = {
                                        Text(unitOption.unitName, maxLines = 1, softWrap = false)
                                    },
                                )
                            }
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
                        showDetails = false,
                        totalQuantity = 0.0,
                        emptyText = if (grades.isNotEmpty()) {
                            "전체 평균 데이터가 없습니다. 등급 칩에서 등급을 선택해 확인해 보세요."
                        } else {
                            "해당 기준일의 법인별 거래 데이터가 없습니다."
                        },
                    )

                    if (gradeUnit != null && grades.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        SectionHeading(
                            title = "등급 분포",
                            subtitle = "${gradeUnit.unitName} 기준 · 등급을 탭하면 등급별 상세를 볼 수 있습니다",
                        )
                        Spacer(Modifier.height(6.dp))
                        GradeDistributionCard(
                            unit = gradeUnit,
                            selectedGradeCode = null,
                            onSelectGrade = { viewModel.selectGrade(it) },
                        )
                    }
                } else {
                    // 등급별 평균 (경매결과의 출하자 부여 등급, 거래단위별 거래량 가중평균)
                    val unitName = gradeUnit?.unitName.orEmpty()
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
                        if (selectedGrade.dayRate > 0) {
                            Spacer(Modifier.size(8.dp))
                            ChangeBadge(
                                dayRate = selectedGrade.dayRate,
                                dayGap = selectedGrade.dayGap,
                                compact = true,
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = buildString {
                            if (unitName.isNotBlank()) append("$unitName 기준")
                            if (selectedGrade.prevAvgPrice > 0) {
                                if (isNotEmpty()) append(" · ")
                                append("전일 ${formatPrice(selectedGrade.prevAvgPrice)}원")
                            }
                            if (isNotEmpty()) append(" · ")
                            append("출하자 부여 등급 거래량 가중평균")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))

                    val active = selectedGrade.corporations
                        .filter { it.avgPrice > 0 }
                        .sortedByDescending { it.avgPrice }
                    CorpListCard(
                        active = active,
                        showDetails = true,
                        totalQuantity = selectedGrade.quantity,
                        emptyText = "해당 등급(${selectedGrade.gradeName})의 거래 데이터가 없습니다.",
                    )

                    if (gradeUnit != null) {
                        Spacer(Modifier.height(14.dp))
                        SectionHeading(
                            title = "등급 분포",
                            subtitle = "${gradeUnit.unitName} 기준 · 등급을 탭하면 전환",
                        )
                        Spacer(Modifier.height(6.dp))
                        GradeDistributionCard(
                            unit = gradeUnit,
                            selectedGradeCode = selectedGrade.gradeCode,
                            onSelectGrade = { viewModel.selectGrade(it) },
                        )
                    }

                    // 법인·등급·단위 가격 추이 (7일/30일) + 법인 선택
                    Spacer(Modifier.height(14.dp))
                    TrendCard(
                        state = state,
                        unitName = unitName,
                        grade = selectedGrade,
                        onSelectCorp = { viewModel.selectCorp(it) },
                        onSelectDays = { viewModel.selectTrendDays(it) },
                    )

                    // 낙찰 상세: 산지(출하지)·품종·친환경 구분 (선택 법인 기준)
                    Spacer(Modifier.height(14.dp))
                    BreakdownCard(state = state, grade = selectedGrade)
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = buildString {
                append(
                    "가락시장·강서시장 도매법인별 가격입니다. 동아청과는 거래정보시스템 공개 항목에 포함되지 않아 표시되지 않습니다.",
                )
                if (grades.isNotEmpty()) {
                    append(
                        "\n\n등급별 가격은 도매법인 경매결과의 출하자 부여 등급(특(1등)·상(2등)·보통(3등)·4등 이하)을 특·상·보통·하로 묶어, ",
                    )
                    append(
                        "거래단위별 거래량 가중평균한 값입니다. 전일 대비는 직전 거래일의 같은 단위·등급·법인 가격과 비교하며, ",
                    )
                    append("공사가 경매가격 분포로 산출하는 등급(특·상·보통·하)과는 기준이 다릅니다.")
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun SectionHeading(title: String, subtitle: String) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 등급별 평균가·전일 대비·물량 비중 요약 카드. 행을 탭하면 해당 등급으로 전환. */
@Composable
private fun GradeDistributionCard(
    unit: CorpGradeUnit,
    selectedGradeCode: String?,
    onSelectGrade: (String) -> Unit,
) {
    val totalQty = unit.grades.sumOf { it.quantity }
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            unit.grades.forEachIndexed { index, grade ->
                val selected = grade.gradeCode == selectedGradeCode
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (selected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                Color.Transparent
                            },
                        )
                        .clickable { onSelectGrade(grade.gradeCode) }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = grade.gradeName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(
                            text = grade.gradeLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.weight(1f))
                        if (grade.dayRate > 0) {
                            ChangeBadge(
                                dayRate = grade.dayRate,
                                dayGap = grade.dayGap,
                                compact = true,
                            )
                            Spacer(Modifier.size(6.dp))
                        }
                        Text(
                            text = if (grade.avgPrice > 0) "${formatPrice(grade.avgPrice)}원" else "-",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            val fraction = if (totalQty > 0) {
                                (grade.quantity / totalQty).toFloat().coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            if (fraction > 0f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(fraction)
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(LeafGreen),
                                )
                            }
                        }
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = "물량 ${formatSharePercent(grade.quantity, totalQty)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (index < unit.grades.lastIndex) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun TrendCard(
    state: CompareUiState,
    unitName: String,
    grade: CorpGrade,
    onSelectCorp: (String) -> Unit,
    onSelectDays: (Int) -> Unit,
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${grade.gradeName} 가격 추이",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (state.trendLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else if (unitName.isNotBlank()) {
                    Text(
                        text = "$unitName 기준",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 법인 선택 (시장 평균 = 해당 등급 전체 평균)
            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            ) {
                FilterChip(
                    selected = state.selectedCorp == CompareViewModel.CORP_ALL,
                    onClick = { onSelectCorp(CompareViewModel.CORP_ALL) },
                    label = { Text("시장 평균", maxLines = 1, softWrap = false) },
                )
                grade.corporations.forEach { corp ->
                    if (corp.avgPrice > 0) {
                        FilterChip(
                            selected = state.selectedCorp == corp.corpName,
                            onClick = { onSelectCorp(corp.corpName) },
                            label = {
                                Text(corp.corpName, maxLines = 1, softWrap = false)
                            },
                        )
                    }
                }
            }

            // 기간 선택 (7일/30일)
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.trendDays == CompareViewModel.TREND_DAYS_SHORT,
                    onClick = { onSelectDays(CompareViewModel.TREND_DAYS_SHORT) },
                    label = { Text("7일", maxLines = 1, softWrap = false) },
                )
                FilterChip(
                    selected = state.trendDays == CompareViewModel.TREND_DAYS_LONG,
                    onClick = { onSelectDays(CompareViewModel.TREND_DAYS_LONG) },
                    label = { Text("30일", maxLines = 1, softWrap = false) },
                )
            }

            Spacer(Modifier.height(6.dp))
            val trend = state.trend
            when {
                state.trendError != null -> {
                    Text(
                        text = "가격 추이를 불러오지 못했습니다",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = state.trendError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                trend != null && trend.points.size >= 2 -> {
                    val values = trend.points.map { it.avgPrice }
                    val volumes = trend.points.map { it.quantity }
                    val peak = volumes.max()
                    if (peak > 0) {
                        fun change(list: List<Double>): String {
                            val prev = list[list.lastIndex - 1]
                            return if (prev > 0) "%+.1f%%".format((list.last() / prev - 1) * 100) else "비교 불가"
                        }
                        Text("선 평균가 · 파란 막대 거래량 (0~${formatQuantity(peak)})",
                            style = MaterialTheme.typography.labelMedium)
                        Text("최근 거래량 ${formatQuantity(volumes.last())} · 직전 거래일 대비")
                        Text("가격 ${change(values)}   거래량 ${change(volumes)}", color = MaterialTheme.colorScheme.primary)
                    } else Text("거래량 정보 없음")
                    PriceChart(
                        values = values,
                        dates = trend.points.map { it.date },
                        volumes = volumes,
                        modifier = Modifier.fillMaxWidth(),
                        height = 180.dp,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "최근 ${formatKoreanDate(trend.points.last().date)} " +
                            "${formatPrice(values.last())}원 · 기간 최고 ${formatPrice(values.max())} · " +
                            "최저 ${formatPrice(values.min())}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                trend != null -> {
                    Text(
                        text = if (trend.points.isEmpty()) {
                            "최근 ${trend.days}일간 거래 데이터가 없습니다."
                        } else {
                            "거래 데이터가 1일뿐이라 차트를 표시할 수 없습니다."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
                else -> {
                    Box(
                        Modifier.fillMaxWidth().height(120.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
        }
    }
}

/** 낙찰 상세: 선택한 법인(또는 시장 평균)·등급·단위의 산지·품종·친환경 구분별 집계 */
@Composable
private fun BreakdownCard(state: CompareUiState, grade: CorpGrade) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "낙찰 상세",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (state.breakdownLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    val unitName = state.breakdown?.unitName.orEmpty()
                    if (unitName.isNotBlank()) {
                        Text(
                            text = "$unitName 기준",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            val breakdown = state.breakdown
            when {
                state.breakdownLoading && breakdown == null -> {
                    Box(
                        Modifier.fillMaxWidth().height(100.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
                state.breakdownError != null && breakdown == null -> {
                    Text(
                        text = "낙찰 상세를 불러오지 못했습니다",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                breakdown != null -> {
                    val corpLabel = if (breakdown.corpName == CompareViewModel.CORP_ALL) {
                        "시장 평균"
                    } else {
                        breakdown.corpName
                    }
                    Text(
                        text = "$corpLabel · ${grade.gradeLabel} · 총 물량 ${formatQuantity(breakdown.totalQuantity)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    if (breakdown.origins.isEmpty() && breakdown.breeds.isEmpty() && breakdown.eco.isEmpty()) {
                        Text(
                            text = "선택한 조건의 낙찰 상세 데이터가 없습니다.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    } else {
                        BreakdownSection("산지(출하지)", breakdown.origins)
                        BreakdownSection("품종", breakdown.breeds)
                        BreakdownSection("친환경 구분", breakdown.eco)
                    }
                }
                else -> {
                    Box(
                        Modifier.fillMaxWidth().height(80.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }
            }
        }
    }
}

@Composable
private fun BreakdownSection(title: String, entries: List<CorpBreakdownEntry>) {
    if (entries.isEmpty()) return
    Spacer(Modifier.height(10.dp))
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
    Spacer(Modifier.height(2.dp))
    entries.forEach { entry ->
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.size(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "${formatPrice(entry.avgPrice)}원",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "물량 ${formatQuantity(entry.quantity)} · ${formatPercentValue(entry.share)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CorpListCard(
    active: List<CorpPrice>,
    showDetails: Boolean,
    totalQuantity: Double,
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
                        quantity = if (showDetails) corp.quantity else 0.0,
                        totalQuantity = if (showDetails) totalQuantity else 0.0,
                        dayRate = if (showDetails) corp.dayRate else 0.0,
                        dayGap = if (showDetails) corp.dayGap else 0.0,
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
    totalQuantity: Double,
    dayRate: Double,
    dayGap: Double,
    ratio: Float,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = name,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (dayRate > 0) {
                ChangeBadge(dayRate = dayRate, dayGap = dayGap, compact = true)
                Spacer(Modifier.size(6.dp))
            }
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
                if (quantity > 0.0) {
                    append(" · 수량 ${formatQuantity(quantity)}")
                    if (totalQuantity > 0.0) {
                        append(" · 점유율 ${formatSharePercent(quantity, totalQuantity)}")
                    }
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
