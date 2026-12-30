package com.nonggaon.app.dispatch

import android.content.Context
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.google.gson.Gson
import com.nonggaon.app.NongGaOnApp
import com.nonggaon.app.data.model.*
import com.nonggaon.app.util.*

private fun won(amount: Double) = "%,d".format(java.util.Locale.KOREA, Math.round(amount))

fun Context.store() = getSharedPreferences("dispatch", Context.MODE_PRIVATE)
fun Context.favorites() = runCatching {
    Gson().fromJson(store().getString("favorites", "[]"), Array<Filter>::class.java).toList()
}.getOrDefault(emptyList())

fun Board.summary(): String = rows.joinToString("\n") {
    "${it.market}  ${it.unit} ${won(it.price)}원 · ${won(it.price / kilograms(it.unit)!!)}원/kg  ${formatShortDate(it.date)}"
}.ifEmpty { "조회 가능한 거래 없음" } + if (notes.isEmpty()) "" else "\n" + notes.joinToString(" · ")

@Composable
fun DispatchHome() {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf(false) }
    var selected by remember { mutableStateOf(Filter()) }
    var saved by remember { mutableStateOf(context.favorites()) }
    var refresh by remember { mutableIntStateOf(0) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = { selected = saved.firstOrNull() ?: Filter(); open = true }) {
            Text("★ 관심 시세판  ${saved.size}")
        }
        FilledTonalButton(onClick = { selected = Filter(); open = true }) { Text("kg 비교 · 출하 계산") }
    }
    if (saved.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            saved.forEach { f ->
                key(f, refresh) {
                    var text by remember { mutableStateOf(context.store().getString(f.label, "조회 중…")) }
                    LaunchedEffect(f) {
                        val board = readBoard((context.applicationContext as NongGaOnApp).container.repository, f)
                        text = board.summary()
                        context.store().edit().putString(f.label, text).apply()
                        PricesWidget.render(context)
                    }
                    Card(onClick = { selected = f; open = true }, modifier = Modifier.width(295.dp)) {
                        Column(Modifier.padding(12.dp)) {
                            Text(f.label, style = MaterialTheme.typography.titleSmall)
                            Text(text.orEmpty(), style = MaterialTheme.typography.bodySmall, maxLines = 3)
                        }
                    }
                }
            }
        }
    }
    if (open) androidx.compose.ui.window.Dialog(
        onDismissRequest = { open = false },
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(Modifier.fillMaxSize()) {
            DispatchScreen(selected, saved, { open = false }, { refresh++ }) { list ->
                saved = list
                context.store().edit().putString("favorites", Gson().toJson(list)).apply()
                PricesWidget.render(context)
            }
        }
    }
}

@Composable
private fun Chips(values: Map<String,String>, active: String, change: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        values.forEach { (id, label) -> FilterChip(id == active, { change(id) }, { Text(label) }) }
    }
}

@Composable
private fun DispatchScreen(initial: Filter, saved: List<Filter>, close: () -> Unit,
                           refresh: () -> Unit, save: (List<Filter>) -> Unit) {
    val app = LocalContext.current.applicationContext as NongGaOnApp
    var f by remember { mutableStateOf(initial) }
    var attempt by remember { mutableIntStateOf(0) }
    val board by key(f, attempt) {
        produceState<Board?>(null) { value = readBoard(app.container.repository, f) }
    }
    Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 18.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = close) { Text("‹ 시세홈") }
            TextButton(onClick = { attempt++; refresh() }) { Text("새로고침") }
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            Text("관심 시세판", style = MaterialTheme.typography.headlineSmall)
            saved.forEach { entry ->
                TextButton(onClick = { f = entry }) { Text("★  ${entry.label}") }
            }
            Text("가락 · 강서  /  최근 거래일", style = MaterialTheme.typography.labelLarge)
            Chips(DEFAULT_ITEMS.associate { it.itemId to it.name }, f.id) { f = f.copy(id = it, unit = "") }
            Chips(grades, f.grade) { f = f.copy(grade = it, unit = "") }
            Chips(listOf("국내산","수입산","미상").associateWith { it }, f.origin) { f = f.copy(origin = it) }
            Text("산지와 품종 표기로 추정합니다. 같은 등급에도 품종 차이가 있습니다.", style = MaterialTheme.typography.bodySmall)
            val b = board
            if (b == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 16.dp))
            } else {
                Chips(b.units.associateWith { it }, b.filter.unit) { f = f.copy(unit = it) }
                val target = b.filter
                val pinned = target in saved
                if (target.unit.isNotBlank()) {
                    OutlinedButton(onClick = { save(if (pinned) saved - target else listOf(target) + saved) },
                        enabled = pinned || saved.size < 6) {
                        Text(if (pinned) "★ 관심 해제 · ${target.unit}" else "☆ 관심 등록  ${saved.size}/6")
                    }
                }
                b.notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                if (b.rows.isNotEmpty()) Calculator(b)
            }
        }
    }
}

@Composable
private fun number(v: String, label: String, modifier: Modifier, decimal: Boolean = false, update: (String) -> Unit) {
    OutlinedTextField(v, { input ->
        if (input.length <= 9 && (if (decimal) Regex("[0-9]{0,3}(\\.[0-9]{0,3})?") else Regex("[0-9]*")).matches(input)) {
            update(input.replaceFirst(Regex("^0+(?=[0-9])"), ""))
        }
    }, modifier, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number))
}

@Composable
private fun Calculator(board: Board) {
    val kg = kilograms(board.filter.unit) ?: return
    val prefs = LocalContext.current.store()
    var fields by remember { mutableStateOf(prefs.all.filterValues { it is String }.mapValues { it.value.toString() }) }
    fun field(key: String) = fields[key] ?: if (key == "count") "1" else "0"
    fun update(key: String, value: String) {
        fields = fields + (key to value)
        prefs.edit().putString(key, value).apply()
    }
    val count = field("count").toIntOrNull()?.takeIf { it > 0 }
    val totals = board.rows.mapNotNull { row ->
        val m = row.market
        val rate = field("$m-rate").toDoubleOrNull()?.takeIf { it in 0.0..100.0 } ?: return@mapNotNull null
        val freight = field("$m-truck").toLongOrNull() ?: return@mapNotNull null
        val handling = field("$m-load").toLongOrNull() ?: return@mapNotNull null
        val equivalent = row.price / kilograms(row.unit)!! * kg
        m to Cost(freight, handling, rate).net(equivalent, count ?: return@mapNotNull null)
    }.toMap()
    Spacer(Modifier.height(14.dp))
    Text("출하 실수령액", style = MaterialTheme.typography.titleLarge)
    Text("운송·하역비는 출하 전체 금액입니다. 입력값은 자동 저장됩니다.", style = MaterialTheme.typography.bodySmall)
    number(field("count"), "출하 수량 (${board.filter.unit} 포장 수)", Modifier.fillMaxWidth()) { update("count", it) }
    board.rows.forEach { row ->
        val m = row.market
        val perKg = row.price / kilograms(row.unit)!!
        val equivalent = perKg * kg
        Spacer(Modifier.height(12.dp))
        Card {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("$m   ${formatKoreanDate(row.date)}", style = MaterialTheme.typography.titleMedium)
                Text("${won(perKg)}원/kg", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
                Text("평균 ${won(row.price)}원 / ${row.unit} · 거래량 ${formatQuantity(row.quantity)}")
                if (row.unit != board.filter.unit) Text("같은 총중량 기준 추정 · 포장 차액 미반영")
                number(field("$m-rate"), "수수료 (%)", Modifier.fillMaxWidth(), true) { update("$m-rate", it) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    number(field("$m-truck"), "운송비 (원)", Modifier.weight(1f)) { update("$m-truck", it) }
                    number(field("$m-load"), "하역비 (원)", Modifier.weight(1f)) { update("$m-load", it) }
                }
                val net = totals[m]
                if (net == null) Text("수량 1 이상, 비용 0 이상, 수수료 0~100%를 입력하세요.")
                else {
                    Text("예상 매출 ${won(equivalent * count!!)}원")
                    Text("실수령 %,d원".format(net), style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
    if (board.rows.map { it.unit }.distinct().size > 1) Text("포장 중량이 달라 kg당 단가만 비교하세요.")
    else if (board.rows.map { it.date }.distinct().size > 1) Text("거래일이 달라 우열을 표시하지 않습니다.")
    else if (totals.size == 2) {
        val winner = totals.maxBy { it.value }
        val diff = winner.value - totals.values.min()
        Text(if (diff == 0L) "실수령액 동일" else "${winner.key} 출하 시 %,d원 유리".format(diff),
            Modifier.padding(vertical = 16.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
    }
}
