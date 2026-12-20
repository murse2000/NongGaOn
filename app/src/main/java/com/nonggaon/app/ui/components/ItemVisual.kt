package com.nonggaon.app.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import com.nonggaon.app.R

/** 품목별 아이콘(기존 품목은 드로어블, 확장 품목은 이모지) */
fun itemIconRes(itemId: String): Int = when (itemId) {
    "carrot" -> R.drawable.ic_item_carrot
    "onion" -> R.drawable.ic_item_onion
    "sweet_potato" -> R.drawable.ic_item_sweetpotato
    "potato" -> R.drawable.ic_item_potato
    "cabbage" -> R.drawable.ic_item_cabbage
    "garlic" -> R.drawable.ic_item_garlic
    else -> R.drawable.ic_item_potato
}

/** 확장 품목 아이콘(이모지). 해당 없으면 null이면 드로어블 사용 */
fun itemEmoji(itemId: String): String? = when (itemId) {
    "strawberry" -> "🍓"
    "mandarin" -> "🍊"
    "cucumber" -> "🥒"
    "perilla_leaf" -> "🍃"
    "spinach" -> "🥬"
    "tomato" -> "🍅"
    "green_onion" -> "🌿"
    "apple" -> "🍎"
    else -> null
}

fun itemTint(itemId: String): Color = when (itemId) {
    "carrot" -> Color(0xFFFFEDD5)
    "onion" -> Color(0xFFF3E8FF)
    "sweet_potato" -> Color(0xFFFCE7F3)
    "potato" -> Color(0xFFFEF3C7)
    "cabbage" -> Color(0xFFECFCCB)
    "garlic" -> Color(0xFFF5F5F4)
    "strawberry" -> Color(0xFFFFE4E6)
    "mandarin" -> Color(0xFFFFEDD5)
    "cucumber" -> Color(0xFFDCFCE7)
    "perilla_leaf" -> Color(0xFFD1FAE5)
    "spinach" -> Color(0xFFE0F2FE)
    "tomato" -> Color(0xFFFEE2E2)
    "green_onion" -> Color(0xFFECFCCB)
    "apple" -> Color(0xFFFFE4E6)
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
        val emoji = itemEmoji(itemId)
        if (emoji != null) {
            Text(
                text = emoji,
                fontSize = (size.value * 0.46f).sp,
                fontWeight = FontWeight.Normal,
            )
        } else {
            Image(
                painter = painterResource(itemIconRes(itemId)),
                contentDescription = null,
                modifier = Modifier.size(size * 0.72f),
            )
        }
    }
}
