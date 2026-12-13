package com.nonggaon.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nonggaon.app.ui.theme.DownBlue
import com.nonggaon.app.ui.theme.DownBlueLight
import com.nonggaon.app.ui.theme.FlatGray
import com.nonggaon.app.ui.theme.UpRed
import com.nonggaon.app.ui.theme.UpRedLight
import com.nonggaon.app.util.formatDayChange

/** 전일대비 등락 배지 (dayRate: 100=전일 동일) */
@Composable
fun ChangeBadge(
    dayRate: Double,
    dayGap: Double,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val formatted = formatDayChange(dayRate, dayGap)
    if (formatted == null) {
        FlatBadge(modifier)
        return
    }
    val (text, arrow) = formatted
    val container = when (arrow) {
        1 -> UpRedLight
        -1 -> DownBlueLight
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val content = when (arrow) {
        1 -> UpRed
        -1 -> DownBlue
        else -> FlatGray
    }
    val displayText = if (compact) text.substringBefore(" (") else text
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(container)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = androidx.compose.ui.res.painterResource(
                when (arrow) {
                    1 -> com.nonggaon.app.R.drawable.ic_arrow_up
                    -1 -> com.nonggaon.app.R.drawable.ic_arrow_down
                    else -> com.nonggaon.app.R.drawable.ic_minus
                },
            ),
            contentDescription = null,
            tint = content,
            modifier = Modifier.padding(end = 1.dp),
        )
        Text(
            text = displayText,
            style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = content,
        )
    }
}

@Composable
private fun FlatBadge(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "전일 데이터 없음",
            style = MaterialTheme.typography.labelMedium,
            color = Color(0xFF757575),
        )
    }
}
