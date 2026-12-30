package com.nonggaon.app.ui.home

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nonggaon.app.data.model.ItemDaily
import com.nonggaon.app.data.model.Market
import com.nonggaon.app.ui.components.ChangeBadge
import com.nonggaon.app.ui.components.ItemVisual
import com.nonggaon.app.ui.components.Sparkline
import com.nonggaon.app.ui.theme.DownBlue
import com.nonggaon.app.ui.theme.UpRed
import com.nonggaon.app.util.formatKoreanDate
import com.nonggaon.app.util.formatPrice
import java.util.Locale

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onItemClick: (itemId: String, market: Market) -> Unit,
    onOpenMarketCompare: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    var showDatePicker by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

    if (showDatePicker) {
        val initial = state.selectedDate?.let { com.nonggaon.app.util.parseYyyymmdd(it) }
            ?: state.latestDateLabel?.let { com.nonggaon.app.util.parseYyyymmdd(it) }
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
            .background(MaterialTheme.colorScheme.background),
    ) {
        HomeHeader(
            latestDateLabel = state.latestDateLabel,
            fromCache = state.fromCache,
            onRefresh = viewModel::refresh,
            onOpenMarketCompare = onOpenMarketCompare,
        )

        com.nonggaon.app.dispatch.DispatchHome()
        MarketSegmentedControl(
            markets = state.markets,
            selected = state.market,
            onSelect = viewModel::selectMarket,
        )

        DateSelectionRow(
            selectedDate = state.selectedDate,
            onPickDate = { showDatePicker = true },
            onResetToLatest = { viewModel.selectDate(null) },
        )

        Box(modifier = Modifier.weight(1f)) {
            when {
                state.loading -> HomeSkeleton()
                state.error != null && state.items.isEmpty() -> ErrorState(
                    message = state.error ?: "데이터를 불러오지 못했습니다",
                    onRetry = viewModel::refresh,
                )
                else -> ItemList(
                    items = state.items,
                    refreshing = state.refreshing,
                    onRefresh = viewModel::refresh,
                    onItemClick = onItemClick,
                )
            }
        }

        if (state.error != null && state.items.isNotEmpty()) {
            Surface(color = MaterialTheme.colorScheme.errorContainer) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Filled.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "새로고침 실패: 이전 데이터를 표시 중입니다",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeHeader(
    latestDateLabel: String?,
    fromCache: Boolean,
    onRefresh: () -> Unit,
    onOpenMarketCompare: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "오늘의 경매 시세",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (latestDateLabel != null) {
                        "${formatKoreanDate(latestDateLabel)} 기준"
                    } else {
                        "가락 · 강서 도매시장"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (fromCache) {
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = "캐시",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.tertiaryContainer)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
        androidx.compose.material3.TextButton(onClick = onOpenMarketCompare) {
            Text("매입 비교")
        }
        IconButton(onClick = onRefresh) {
            Icon(
                Icons.Filled.Refresh,
                contentDescription = "새로고침",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun DateSelectionRow(
    selectedDate: String?,
    onPickDate: () -> Unit,
    onResetToLatest: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (selectedDate != null) {
                "${formatKoreanDate(selectedDate)} 시세"
            } else {
                "최신 거래일 시세"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        androidx.compose.material3.TextButton(onClick = onPickDate) {
            Text("날짜 선택")
        }
        if (selectedDate != null) {
            androidx.compose.material3.TextButton(onClick = onResetToLatest) {
                Text("최신으로")
            }
        }
    }
}

@Composable
private fun MarketSegmentedControl(
    markets: List<Market>,
    selected: Market,
    onSelect: (Market) -> Unit,
) {
    // 시장 선택 칩 (서버 시장 목록 기준, 가로 스크롤)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .horizontalScroll(androidx.compose.foundation.rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        markets.forEach { market ->
            androidx.compose.material3.FilterChip(
                selected = market.code == selected.code,
                onClick = { onSelect(market) },
                label = {
                    Text(
                        text = market.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        softWrap = false,
                    )
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ItemList(
    items: List<ItemDaily>,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onItemClick: (itemId: String, market: Market) -> Unit,
) {
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                start = 20.dp, end = 20.dp, top = 6.dp, bottom = 20.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { WeeklyReportCard(items) }
            items(items, key = { it.item.itemId }) { daily ->
                ItemCard(daily = daily, onClick = { onItemClick(daily.item.itemId, daily.market) })
            }
            item {
                Text(
                    text = "가격은 전일까지 거래 완료 기준이며 품목·단위별 대표 거래단위 평균가입니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun ItemCard(daily: ItemDaily, onClick: () -> Unit) {
    val point = daily.point
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ItemVisual(itemId = daily.item.itemId, size = 54.dp)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp),
                ) {
                    Text(
                        text = daily.item.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = point.unitName.ifBlank { daily.item.unitHint },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ChangeBadge(dayRate = point.dayRate, dayGap = point.dayGap)
            }

            Spacer(Modifier.height(12.dp))

            Row(
                verticalAlignment = Alignment.Bottom,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "평균 낙찰가",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = formatPrice(point.avgPrice),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "원",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 2.dp, bottom = 3.dp),
                        )
                    }
                    Text(
                        text = "최고 ${formatPrice(point.maxPrice)} · 최저 ${formatPrice(point.lowPrice)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    val weekly = com.nonggaon.app.util.formatDayChange(point.weekRate, point.weekGap)
                    if (weekly != null) {
                        Text(
                            text = "전주 대비 ${weekly.first}",
                            style = MaterialTheme.typography.bodySmall,
                            color = when (weekly.second) {
                                1 -> UpRed
                                -1 -> DownBlue
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                    // 사이즈(거래단위)별 가격: 단위가 2개 이상 거래된 경우만 한 줄에 나열
                    if (point.units.size > 1) {
                        Spacer(Modifier.height(6.dp))
                        Column {
                            Text(
                                text = "단위별 평균가",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(2.dp))
                            val shown = point.units.take(4)
                            shown.forEach { unit ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = unit.unitName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = "${formatPrice(unit.avgPrice)}원",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                            if (point.units.size > shown.size) {
                                Text(
                                    text = "외 ${point.units.size - shown.size}개 단위 더보기 (탭하여 상세 확인)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                if (daily.sparkline.size >= 2) {
                    Sparkline(
                        values = daily.sparkline,
                        modifier = Modifier.size(width = 96.dp, height = 40.dp),
                    )
                }
            }
        }
    }
}

/** 이번 주(7일) 상승·하락 상위 품목 요약 (주간 리포트) */
@Composable
private fun WeeklyReportCard(items: List<ItemDaily>) {
    val withWeek = items.filter { it.point.weekRate > 0.0 }
    if (withWeek.size < 2) return
    val sorted = withWeek.sortedByDescending { it.point.weekRate }
    val ups = sorted.filter { it.point.weekRate >= 100.05 }.take(2)
    val downs = sorted.reversed().filter { it.point.weekRate <= 99.95 }.take(2)
    if (ups.isEmpty() && downs.isEmpty()) return
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(
                text = "이번 주 등락",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "최근 7일 대비 · ${sorted.first().market.displayName}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            ups.forEach { daily -> WeeklyRow(daily, up = true) }
            downs.forEach { daily -> WeeklyRow(daily, up = false) }
        }
    }
}

@Composable
private fun WeeklyRow(daily: ItemDaily, up: Boolean) {
    val pct = daily.point.weekRate - 100.0
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ItemVisual(itemId = daily.item.itemId, size = 26.dp)
        Spacer(Modifier.size(8.dp))
        Text(
            text = daily.item.name,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "${formatPrice(daily.point.avgPrice)}원",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.size(8.dp))
        Text(
            text = String.format(Locale.KOREA, "%+.1f%%", pct),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = if (up) UpRed else DownBlue,
        )
    }
}

@Composable
private fun HomeSkeleton() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        repeat(4) {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth().height(118.dp),
            ) {}
        }
        Text(
            text = "시세 데이터를 불러오는 중입니다…",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ErrorState(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Filled.Warning,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(44.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "시세를 불러오지 못했습니다",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        androidx.compose.material3.Button(onClick = onRetry) {
            Text("다시 시도")
        }
    }
}
