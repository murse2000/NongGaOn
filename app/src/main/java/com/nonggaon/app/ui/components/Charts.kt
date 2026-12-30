package com.nonggaon.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nonggaon.app.ui.theme.UpRed

/** normalize()의 위아래 여백: 데이터 범위 대비 24% (축 라벨 위치 계산과 공유) */
private const val PADDING_FRACTION = 0.24

/** 범위 내 값들을 캔버스 좌표(0..1)로 정규화한다 */
private fun normalize(values: List<Double>): List<Double> {
    if (values.isEmpty()) return emptyList()
    val min = values.min()
    val max = values.max()
    val range = (max - min).takeIf { it > 0 } ?: 1.0
    val padded = range * PADDING_FRACTION
    val lo = min - padded
    val hi = max + padded
    return values.map { (it - lo) / (hi - lo) }
}

/** 스파크라인 (최근 추이 미니 차트) */
@Composable
fun Sparkline(
    values: List<Double>,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
    lineColor: androidx.compose.ui.graphics.Color = UpRed,
) {
    if (values.size < 2) {
        Box(modifier.height(height))
        return
    }
    val fill = lineColor.copy(alpha = 0.15f)
    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        val normalized = normalize(values)
        val stepX = size.width / (normalized.size - 1)
        val path = Path()
        normalized.forEachIndexed { index, v ->
            val x = index * stepX
            val y = size.height - (v.toFloat() * size.height)
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        // 영역 채움
        val area = Path().apply {
            addPath(path)
            lineTo(size.width, size.height)
            lineTo(0f, size.height)
            close()
        }
        drawPath(area, fill)
        drawPath(
            path,
            lineColor,
            style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        // 마지막 점
        val last = normalized.last()
        drawCircle(
            color = lineColor,
            radius = 3.dp.toPx(),
            center = Offset(size.width, size.height - last.toFloat() * size.height),
        )
    }
}

/** 기간 가격 차트 (라인 + 그라데이션 영역 + 그리드 + 날짜/가격 축 라벨) */
@Composable
fun PriceChart(
    values: List<Double>,
    modifier: Modifier = Modifier,
    height: Dp = 220.dp,
    lineColor: androidx.compose.ui.graphics.Color = UpRed,
    dates: List<String> = emptyList(),
    volumes: List<Double> = emptyList(),
) {
    Box(modifier = modifier.fillMaxWidth().height(height)) {
        if (values.size < 2) {
            Text(
                text = "차트를 표시할 데이터가 부족합니다",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center),
            )
            return@Box
        }
        val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
        val fillBrush = Brush.verticalGradient(
            colors = listOf(lineColor.copy(alpha = 0.28f), lineColor.copy(alpha = 0.02f)),
        )
        // 가격축 라벨 (최고/중간/최저) — normalize()와 같은 좌표계로 실제 커브의 y 위치에 맞춘다.
        // normalize: (v - lo) / (hi - lo), lo = min - p*range, hi = max + p*range
        // → 최고/최저의 정규화 값은 각각 1/(1+2p), p/(1+2p) (중간은 0.5)
        val minV = values.min()
        val maxV = values.max()
        val midV = (minV + maxV) / 2.0
        val spanFactor = 1.0 + 2 * PADDING_FRACTION
        val yFractionsFromTop = listOf(
            1.0 - 1.0 / spanFactor, // 최고
            0.5,                     // 중간
            1.0 - PADDING_FRACTION / spanFactor, // 최저
        )
        androidx.compose.ui.layout.Layout(
            content = {
                listOf(maxV, midV, minV).forEach { v ->
                    Text(
                        text = com.nonggaon.app.util.formatPrice(v),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxSize()
                .padding(top = 8.dp, bottom = 22.dp, end = 2.dp),
        ) { measurables, constraints ->
            val placeables = measurables.map {
                it.measure(constraints.copy(minWidth = 0, minHeight = 0))
            }
            val height = constraints.maxHeight
            layout(constraints.maxWidth, height) {
                placeables.forEachIndexed { index, placeable ->
                    val centerY = (height * yFractionsFromTop[index]).toInt()
                    val y = (centerY - placeable.height / 2)
                        .coerceIn(0, (height - placeable.height).coerceAtLeast(0))
                    placeable.placeRelative(x = constraints.maxWidth - placeable.width, y = y)
                }
            }
        }
        // 날짜축 라벨 (시작/중간/마지막 거래일)
        if (dates.size >= 2) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 60.dp, bottom = 2.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
            ) {
                Text(
                    text = com.nonggaon.app.util.formatShortDate(dates.first()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = com.nonggaon.app.util.formatShortDate(dates[dates.size / 2]),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = com.nonggaon.app.util.formatShortDate(dates.last()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 4.dp, end = 56.dp, top = 8.dp, bottom = 22.dp),
        ) {
            val normalized = normalize(values)
            val stepX = size.width / (normalized.size - 1)
            val peak = volumes.maxOrNull() ?: 0.0
            if (volumes.size == values.size && peak > 0) {
                val half = minOf(stepX * .32f, 10.dp.toPx())
                volumes.forEachIndexed { index, qty ->
                    val x = index * stepX
                    val h = (qty / peak).toFloat() * size.height
                    val left = (x - half).coerceAtLeast(0f)
                    drawRect(androidx.compose.ui.graphics.Color(0x55418BCC),
                        Offset(left, size.height - h),
                        androidx.compose.ui.geometry.Size(minOf(size.width, x + half) - left, h))
                }
            }
            // 가로 그리드 3선
            for (i in 0..3) {
                val y = size.height * i / 3f
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            val path = Path()
            normalized.forEachIndexed { index, v ->
                val x = index * stepX
                val y = size.height - (v.toFloat() * size.height)
                if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            val area = Path().apply {
                addPath(path)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(area, fillBrush)
            drawPath(
                path,
                lineColor,
                style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            // 마지막 포인트 강조
            val lastV = normalized.last()
            val lastX = size.width
            val lastY = size.height - lastV.toFloat() * size.height
            drawCircle(color = lineColor, radius = 5.dp.toPx(), center = Offset(lastX, lastY))
            drawCircle(
                color = androidx.compose.ui.graphics.Color.White,
                radius = 2.4.dp.toPx(),
                center = Offset(lastX, lastY),
            )
        }
    }
}
