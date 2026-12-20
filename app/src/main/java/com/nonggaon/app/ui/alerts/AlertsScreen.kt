package com.nonggaon.app.ui.alerts

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.nonggaon.app.data.model.DEFAULT_ITEMS
import com.nonggaon.app.ui.compare.resolveGradeUnit
import com.nonggaon.app.util.formatPrice

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlertsScreen(viewModel: AlertsViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted || Build.VERSION.SDK_INT < 33
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("가격 알림") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "뒤로 가기")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            if (!hasPermission && Build.VERSION.SDK_INT >= 33) {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "알림을 받으려면 알림 권한이 필요합니다",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                            Text("권한 허용")
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            state.message?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }

            Text(
                text = "알림 규칙 (${state.rules.size})",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (state.rules.isEmpty()) {
                Text(
                    text = "아직 설정한 알림이 없습니다. 아래에서 목표가를 추가해 보세요.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                state.rules.forEach { rule ->
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "${rule.marketName} ${rule.itemName} ${rule.gradeName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = buildString {
                                        append(if (rule.above) "이상 " else "이하 ")
                                        append("${formatPrice(rule.targetPrice)}원")
                                        if (rule.unitName.isNotBlank()) append(" · ${rule.unitName}")
                                        append(" · ${if (rule.corpName == "ALL") "시장 평균" else rule.corpName}")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { viewModel.removeRule(rule.id) }) {
                                Text("삭제")
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = "새 알림 추가",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(6.dp))

            // 시장 선택
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            ) {
                state.markets.forEach { market ->
                    FilterChip(
                        selected = state.market.code == market.code,
                        onClick = { viewModel.selectMarket(market) },
                        label = { Text(market.displayName, maxLines = 1, softWrap = false) },
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            // 품목 선택
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            ) {
                DEFAULT_ITEMS.forEach { item ->
                    FilterChip(
                        selected = state.item.itemId == item.itemId,
                        onClick = { viewModel.selectItem(item) },
                        label = { Text(item.name, maxLines = 1, softWrap = false) },
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
            val corps = state.corps
            val unit = corps?.let { resolveGradeUnit(it, state.selectedUnit) }
            val selectedGrade = unit?.grades?.firstOrNull { it.gradeCode == state.selectedGrade }
            when {
                state.loadingPreview -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = "현재 시세를 불러오는 중입니다…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                state.error != null -> {
                    Text(
                        text = "현재 시세를 불러오지 못했습니다: ${state.error}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                unit != null -> {
                    // 등급 선택
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        unit.grades.forEach { grade ->
                            FilterChip(
                                selected = grade.gradeCode == state.selectedGrade,
                                onClick = { viewModel.selectGrade(grade.gradeCode) },
                                label = { Text(grade.gradeName, maxLines = 1, softWrap = false) },
                            )
                        }
                    }
                    // 단위 선택 (2개 이상일 때)
                    if ((corps?.gradeUnits?.size ?: 0) > 1) {
                        Spacer(Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        ) {
                            corps?.gradeUnits?.forEach { option ->
                                FilterChip(
                                    selected = option.unitName == unit.unitName,
                                    onClick = { viewModel.selectUnit(option.unitName) },
                                    label = { Text(option.unitName, maxLines = 1, softWrap = false) },
                                )
                            }
                        }
                    }
                    if (selectedGrade != null) {
                        // 법인 선택
                        Spacer(Modifier.height(4.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        ) {
                            FilterChip(
                                selected = state.selectedCorp == "ALL",
                                onClick = { viewModel.selectCorp("ALL") },
                                label = { Text("시장 평균", maxLines = 1, softWrap = false) },
                            )
                            selectedGrade.corporations.filter { it.avgPrice > 0 }.forEach { corp ->
                                FilterChip(
                                    selected = state.selectedCorp == corp.corpName,
                                    onClick = { viewModel.selectCorp(corp.corpName) },
                                    label = { Text(corp.corpName, maxLines = 1, softWrap = false) },
                                )
                            }
                        }
                        val currentPrice = if (state.selectedCorp == "ALL") {
                            selectedGrade.avgPrice
                        } else {
                            selectedGrade.corporations.firstOrNull { it.corpName == state.selectedCorp }?.avgPrice ?: 0.0
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "현재 ${selectedGrade.gradeLabel} " +
                                "${if (state.selectedCorp == "ALL") "시장 평균" else state.selectedCorp} " +
                                "${formatPrice(currentPrice)}원 · ${unit.unitName} 기준",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !state.above,
                                onClick = { viewModel.setAbove(false) },
                                label = { Text("이하일 때", maxLines = 1, softWrap = false) },
                            )
                            FilterChip(
                                selected = state.above,
                                onClick = { viewModel.setAbove(true) },
                                label = { Text("이상일 때", maxLines = 1, softWrap = false) },
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = state.targetText,
                            onValueChange = viewModel::setTarget,
                            label = { Text("목표가(원)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = viewModel::addRule,
                            enabled = state.targetText.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("알림 추가", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                else -> {
                    Text(
                        text = "이 품목은 알림에 필요한 등급별 데이터가 없습니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                text = "15분마다 서버에서 시세를 확인하며, 조건을 충족하면 하루 1회 알림을 보냅니다. " +
                    "배터리 절약 설정에 따라 알림이 지연될 수 있습니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
