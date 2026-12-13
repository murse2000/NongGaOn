package com.nonggaon.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.nonggaon.app.R

/** 품목별 아이콘과 배경색 매핑 */
fun itemIconRes(itemId: String): Int = when (itemId) {
    "carrot" -> R.drawable.ic_item_carrot
    "onion" -> R.drawable.ic_item_onion
    "sweet_potato" -> R.drawable.ic_item_sweetpotato
    "potato" -> R.drawable.ic_item_potato
    "cabbage" -> R.drawable.ic_item_cabbage
    "garlic" -> R.drawable.ic_item_garlic
    else -> R.drawable.ic_item_potato
}

fun itemTint(itemId: String): Color = when (itemId) {
    "carrot" -> Color(0xFFFFEDD5)
    "onion" -> Color(0xFFF3E8FF)
    "sweet_potato" -> Color(0xFFFCE7F3)
    "potato" -> Color(0xFFFEF3C7)
    "cabbage" -> Color(0xFFECFCCB)
    "garlic" -> Color(0xFFF5F5F4)
    else -> Color(0xFFE8F5E9)
}

@Composable
fun ItemVisual(
    itemId: String,
    modifier: Modifier = Modifier,
    size: Dp = 52.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(itemTint(itemId)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(itemIconRes(itemId)),
            contentDescription = null,
            modifier = Modifier.size(size * 0.72f),
        )
    }
}

/** 다크모드에서 배경이 어두운 품목 아이콘을 밝히는 래퍼 색상은 Material surface를 따른다 */
@Composable
fun itemVisualBackground(): Color = MaterialTheme.colorScheme.surfaceVariant
