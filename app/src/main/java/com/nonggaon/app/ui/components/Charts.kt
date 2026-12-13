package com.nonggaon.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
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

/** 범위 내 값들을 캔버스 좌표로 정규화한다 */
private fun normalize(values: List<Double>): List<Double> {
    if (values.isEmpty()) return emptyList()
    val min = values.min()
    val max = values.max()
    val range = (max - min).takeIf { it > 0 } ?: 1.0
    // 위아래 여백 12%
    val padded = range * 0.24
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

/** 기간 가격 차트 (라인 + 그라데이션 영역 + 그리드) */
@Composable
fun PriceChart(
    values: List<Double>,
    modifier: Modifier = Modifier,
    height: Dp = 220.dp,
    lineColor: androidx.compose.ui.graphics.Color = UpRed,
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
        Canvas(modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 8.dp)) {
            val normalized = normalize(values)
            val stepX = size.width / (normalized.size - 1)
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
