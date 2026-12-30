package com.nonggaon.app.ui.compare

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nonggaon.app.data.model.*
import com.nonggaon.app.data.remote.NongGaonApi
import com.nonggaon.app.dispatch.grades
import com.nonggaon.app.util.*
import kotlinx.coroutines.*
import kotlin.math.roundToLong

internal fun money(n: Double) = "%,d원".format(n.roundToLong())
private fun market(code: String) = if (code == "GARAK") "가락" else "강서"
internal val blue = Color(0xFF3986DF)
internal val orange = Color(0xFFE47D28)

@Composable
internal fun Choices(labels: List<String>, selected: String, pick: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEach { value -> FilterChip(value == selected, { pick(value) }, { Text(value) }) }
    }
}

@Composable
internal fun Panel(title: String, body: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            body()
        }
    }
}

@Composable
fun PurchaseScreen(api: NongGaonApi, back: () -> Unit, national: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(DEFAULT_ITEMS.first().name) }
    var refresh by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = back) { Text("‹ 홈") }
            Text("매입 비교", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = national) { Text("전국 시세") }
            TextButton(onClick = { refresh++ }) { Text("갱신") }
        }
        Choices(DEFAULT_ITEMS.map { it.name }, name) { name = it }
        key(name) {
            val item = DEFAULT_ITEMS.first { it.name == name }
            var period by rememberSaveable { mutableIntStateOf(7) }
            var days by remember(refresh) { mutableStateOf(emptyList<MarketDay>()) }
            var loading by remember { mutableStateOf(true) }
            var error by remember { mutableStateOf(false) }
            var anchor by remember(refresh) { mutableStateOf("") }
            var filter by remember { mutableStateOf(BuyerFilter()) }
            var chosen by remember { mutableStateOf("") }
            val target = maxOf(37, maxOf(period, 31) + (days.indexOfFirst { it.date == chosen }.coerceAtLeast(0) / 2)).coerceAtMost(365)
            LaunchedEffect(refresh, target) {
                loading = true
                error = false
                try {
                    while (days.size / 2 < target) {
                        val offset = days.size / 2
                        val size = minOf(7, target - offset)
                        val page = withContext(Dispatchers.IO) { api.purchase(item.itemId, offset, size, anchor) }
                        ensureActive()
                        check(page.days.size == size * 2)
                        anchor = page.anchor
                        days = days + page.days
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { error = true }
                finally { loading = false }
            }
            val pool = remember(days, filter.grade) { days.flatMap { it.lots }.filter { it.grade == filter.grade } }
            val units = remember(pool) { pool.map { it.unit }.distinct() }
            val unit = filter.unit.ifBlank { units.firstOrNull { item.unitHint.startsWith(it) } ?: units.firstOrNull().orEmpty() }
            val active = filter.copy(unit = unit)
            val filtered = remember(days, active) { days.map { it.copy(lots = it.lots.filter(active::matches)) } }
            val dates = filtered.filter { it.lots.isNotEmpty() }.map { it.date }.distinct()
            val date = chosen.takeIf { it in dates } ?: dates.firstOrNull()
            if (date != null) {
                Text(listOf(formatShortDate(date), name, grades.getValue(active.grade), unit,
                    active.origin.ifBlank { "전체 산지" }, active.place, active.breed)
                    .filter { it.isNotBlank() }.joinToString(" · "),
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("가락 · 강서   /   낙찰 물량 가중평균", style = MaterialTheme.typography.labelLarge)
                if (loading) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("최근 ${days.size/2}일 수집 · 가격차 기준과 차트 준비 중", style = MaterialTheme.typography.bodySmall)
                }
                if (error) Text("조회 중단 · 서버 연결 및 매입 비교 API 지원 여부를 확인하고 갱신하세요.", color = MaterialTheme.colorScheme.error)
                val failures = days.count { it.failed }
                if (failures > 0) Text("시장별 조회 실패 ${failures}건 · 누락된 값은 비교에서 제외", color = MaterialTheme.colorScheme.error)
                Choices(grades.values.toList(), grades.getValue(filter.grade)) { value ->
                    filter = BuyerFilter(grade = grades.entries.first { it.value == value }.key)
                    chosen = ""
                }
                if (units.isNotEmpty()) Choices(units, unit) { filter = BuyerFilter(filter.grade, it); chosen = "" }
                val scoped = remember(pool, unit) { pool.filter { it.unit == unit } }
                val origins = listOf("전체 산지","국내산","수입산","미상")
                Choices(origins, filter.origin.ifBlank { origins.first() }) {
                    filter = BuyerFilter(filter.grade, unit, it.takeUnless { it == origins.first() }.orEmpty())
                    chosen = ""
                }
                val places = scoped.filter { filter.origin.isEmpty() || it.origin == filter.origin }
                val breeds = places.filter { filter.place.isEmpty() || it.place == filter.place }
                SelectOption("출하지", places.map { it.place }.distinct(), filter.place) {
                    filter = filter.copy(place = it, breed = "", unit = unit); chosen = ""
                }
                SelectOption("품종", breeds.map { it.breed }.distinct(), filter.breed) {
                    filter = filter.copy(breed = it, unit = unit); chosen = ""
                }
                if (date != null) {
                    Text("거래일 선택 · ${formatKoreanDate(date)}", style = MaterialTheme.typography.labelLarge)
                    Choices(dates.take(7).map(::formatShortDate), formatShortDate(date)) { value ->
                        chosen = dates.first { formatShortDate(it) == value }
                    }
                    Text("산지 구분은 출하지·품종 표기에서 추정합니다. 전체 선택 시 서로 다른 상품이 포함됩니다.", style = MaterialTheme.typography.bodySmall)
                    val ranks = rankings(filtered, date)
                    key(active, date) { RankPanel(ranks) }
                    val points = series(filtered).filter { it.date <= date }
                    GapPanel(points)
                    ChartPanel(points, period) { period = it }
                } else if (!loading && days.isNotEmpty()) Text("조건에 맞는 거래가 없습니다. 등급이나 산지를 바꿔 보세요.")
            }
        }
    }
}

@Composable
private fun SelectOption(label: String, values: List<String>, selected: String, change: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }, Modifier.fillMaxWidth()) {
            Text("$label   ·   ${selected.ifBlank { "전체" }}   ▾")
        }
        DropdownMenu(open, { open = false }, modifier = Modifier.heightIn(max = 320.dp)) {
            (listOf("") + values.sorted()).forEach { option ->
                DropdownMenuItem(text = { Text(option.ifBlank { "전체" }) }, onClick = { change(option); open = false })
            }
        }
    }
}

@Composable
private fun RankPanel(ranks: List<Rank>) {
    var order by remember { mutableStateOf("평균가 낮은순") }
    var selected by remember { mutableStateOf("") }
    val prefs = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("buyer", 0)
    var pins by remember { mutableStateOf(prefs.getStringSet("pins", emptySet()).orEmpty().toSet()) }
    val sorted = when (order) {
        "물량순" -> ranks.sortedByDescending { it.volume }
        "하락률순" -> ranks.sortedBy { it.change ?: Double.MAX_VALUE }
        "최저 낙찰순" -> ranks.sortedBy { r -> r.lots.minOf { it.price } }
        else -> ranks
    }
    val ordered = sorted.sortedByDescending { it.key in pins }
    val total = ranks.sumOf { it.volume }
    Panel("시장·법인 통합 순위") {
        Choices(listOf("평균가 낮은순","최저 낙찰순","물량순","하락률순"), order) { order = it }
        Text("★ 상단 고정 · 법인 선택 시 분포 표시. 변동은 시장별 직전 조건 거래일 기준입니다.", style = MaterialTheme.typography.bodySmall)
        ordered.forEach { r ->
            val i = sorted.indexOf(r)
            Surface(onClick = { selected = if (selected == r.key) "" else r.key },
                color = if (selected == r.key) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val pinned = r.key in pins
                        IconButton(onClick = {
                            pins = if (pinned) pins - r.key else pins + r.key
                            prefs.edit().putStringSet("pins", pins).apply()
                        }) { Text(if (pinned) "★" else "☆", style = MaterialTheme.typography.titleLarge) }
                        Text("${i+1}  ${market(r.market)} · ${r.corp}", Modifier.weight(1f))
                        Text(money(r.avg), fontWeight = FontWeight.Bold)
                    }
                    val delta = r.change?.let { "%+.1f%%".format(it) } ?: "비교 없음"
                    Text("최저 ${money(r.lots.minOf { it.price })}  ·  물량 ${formatQuantity(r.volume)}  ·  $delta", style = MaterialTheme.typography.bodySmall)
                    if (r.volume < total * .05) Text("소량 거래 · 전체의 5% 미만", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
                }
            }
            HorizontalDivider()
        }
        if (ranks.size > 1) Text("법인 평균가 차이  ${money(ranks.last().avg - ranks.first().avg)}")
    }
    val focus = ranks.find { it.key == selected }
    val lots = focus?.lots ?: ranks.flatMap { it.lots }
    val dist = distribution(lots)
    Panel("낙찰가 분포 · " + (focus?.let { market(it.market) + " " + it.corp } ?: "전체 법인")) {
        if (focus != null) TextButton({ selected = "" }) { Text("전체 분포로 돌아가기") }
        Text("평균 ${money(lots.mean())}   중앙값 ${money(dist.median)}")
        Text("최저 ${money(lots.minOf { it.price })}   최고 ${money(lots.maxOf { it.price })}")
        val volume = lots.sumOf { it.qty }
        val peak = dist.bins.maxOf { it.volume }
        dist.bins.forEach { b ->
            val share = (b.volume / volume).toFloat()
            val color = if (b.volume == peak) MaterialTheme.colorScheme.primary else blue
            Row {
                Text("${formatPrice(b.low)} ~ ${formatPrice(b.high)}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Text("${formatQuantity(b.volume)} · %.1f%%".format(share * 100), style = MaterialTheme.typography.bodySmall)
            }
            LinearProgressIndicator(progress = { share }, modifier = Modifier.fillMaxWidth(), color = color)
        }
        Text("주요 거래대  " + dist.bins.filter { it.volume == peak }.joinToString { "${formatPrice(it.low)}~${money(it.high)}" })
        Text("하한 포함 · 상한 미포함 / 거래 수량 기준", style = MaterialTheme.typography.bodySmall)
    }
}
