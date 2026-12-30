package com.nonggaon.app.ui.compare

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.nonggaon.app.data.model.*
import com.nonggaon.app.util.*

@Composable
internal fun GapPanel(points: List<PairPrice>) {
    val now = points.last()
    Panel("시장 평균가 차이") {
        Text("가락  ${now.garak?.let(::money) ?: "자료 없음"}    강서  ${now.gangseo?.let(::money) ?: "자료 없음"}")
        if (now.gap == null) Text("같은 거래일에 두 시장의 자료가 있어야 비교할 수 있습니다.")
        else {
            val g = now.garak!!
            val s = now.gangseo!!
            val low = if (g < s) "가락" else "강서"
            Text(if (g == s) "두 시장 평균가 동일" else "$low 평균가가 ${money(now.gap)} 낮음 (%.1f%%)".format(now.gap / maxOf(g,s) * 100),
                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
        }
        val past = usualGap(points, now.date)
        if (past.isNotEmpty()) {
            val avg = past.average()
            Text("직전 30일 중 공통 거래 ${past.size}일 · 평균 차이 ${money(avg)}")
            if (now.gap != null && avg > 0 && past.size >= 2)
                Text("평소 가격차의 %.2f배".format(now.gap / avg))
        } else Text("직전 30일 공통 거래 자료 없음")
        Text("시장별 물량 가중평균의 절대 차이 · 선택일 제외", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun ChartPanel(points: List<PairPrice>, period: Int, change: (Int) -> Unit) {
    Panel("시장별 평균가격 추이") {
        Choices(listOf("7일","14일","30일","90일","365일"), "${period}일") { change(it.dropLast(1).toInt()) }
        val window = points.takeLast(period)
        val values = window.flatMap { listOfNotNull(it.garak, it.gangseo) }
        val hi = values.max()
        val lo = values.min()
        var day by remember(window.last().date, period) { mutableIntStateOf(0) }
        val idx = (window.lastIndex - day).coerceIn(0, window.lastIndex)
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Text("● 가락", color = blue)
            Text("● 강서", color = orange)
            Text("${window.size}일 조회", style = MaterialTheme.typography.labelMedium)
        }
        Text(money(hi), style = MaterialTheme.typography.labelSmall)
        val grid = MaterialTheme.colorScheme.outlineVariant
        Canvas(Modifier.fillMaxWidth().height(160.dp).padding(5.dp)) {
            fun x(i: Int) = size.width * i / maxOf(window.lastIndex, 1)
            for (i in 0..4) drawLine(grid, Offset(0f, size.height*i/4), Offset(size.width, size.height*i/4))
            drawLine(grid, Offset(x(idx),0f), Offset(x(idx),size.height), 2.dp.toPx())
            fun line(color: Color, get: (PairPrice) -> Double?) {
                var previous: Offset? = null
                window.forEachIndexed { i, point ->
                    val n = get(point)
                    if (n == null) previous = null else {
                        val y = if (lo == hi) .5f else ((hi-n)/(hi-lo)).toFloat()
                        val pos = Offset(x(i), size.height * y)
                        previous?.let { drawLine(color, it, pos, 2.dp.toPx()) }
                        drawCircle(color, (if (idx == i) 5 else if (period <= 30) 3 else 1).dp.toPx(), pos)
                        previous = pos
                    }
                }
            }
            line(blue) { it.garak }
            line(orange) { it.gangseo }
        }
        Text(money(lo), style = MaterialTheme.typography.labelSmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatShortDate(window.first().date))
            Text(formatShortDate(window.last().date))
        }
        if (window.size > 1) Slider(idx.toFloat(), { day = window.lastIndex - Math.round(it) },
            valueRange = 0f..window.lastIndex.toFloat())
        val cursor = window[idx]
        Text("${formatKoreanDate(cursor.date)}   가락 ${cursor.garak?.let(::money) ?: "—"}  강서 ${cursor.gangseo?.let(::money) ?: "—"}")
        Text("슬라이더로 날짜별 시세 확인 · 거래 자료가 없는 날은 선을 끊어 표시합니다.", style = MaterialTheme.typography.bodySmall)
    }
}
