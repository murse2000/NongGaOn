package com.nonggaon.app.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nonggaon.app.BuildConfig
import com.nonggaon.app.data.local.AppPreferences
import com.nonggaon.app.data.model.Market
import com.nonggaon.app.data.remote.NongGaonApi
import com.nonggaon.app.data.repository.PriceRepository
import com.nonggaon.app.update.UpdateUiState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    prefs: AppPreferences,
    api: NongGaonApi,
    repository: PriceRepository,
    updateState: StateFlow<UpdateUiState>,
    onCheckUpdate: () -> Unit,
    onServerChanged: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val fontLevel by prefs.fontScaleLevelFlow.collectAsState()
    val currentUpdate by updateState.collectAsState()

    var serverUrl by remember(prefs.serverBaseUrl) { mutableStateOf(prefs.serverBaseUrl) }
    var serverSaved by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    var cacheCount by remember { mutableStateOf<Int?>(null) }
    var cacheCleared by remember { mutableStateOf(false) }
    var autoUpdate by remember { mutableStateOf(prefs.autoUpdateCheck) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(16.dp))
        Text(
            text = "설정",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )

        Spacer(Modifier.height(20.dp))

        // ── 글자 크기 모드 ──
        SectionTitle("글자 크기")
        Text(
            text = "앱 전체 글자가 커집니다. 선택 즉시 적용됩니다.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 10.dp),
        )
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(14.dp)) {
                listOf(
                    0 to ("보통" to "기본 글자 크기"),
                    1 to ("크게" to "1.25배 확대"),
                    2 to ("아주 크게" to "1.5배 확대"),
                ).forEach { (level, labelPair) ->
                    val (label, desc) = labelPair
                    val selected = fontLevel == level
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .then(
                                if (selected) Modifier.border(
                                    2.dp,
                                    MaterialTheme.colorScheme.primary,
                                    RoundedCornerShape(12.dp),
                                ) else Modifier,
                            )
                            .clickable { prefs.fontScaleLevel = level }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = desc,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (selected) {
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = "선택됨",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "미리보기: 당근 평균 낙찰가 46,205원 (전일 대비 -2.1%)",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }

        Spacer(Modifier.height(24.dp))

        // ── 관심 시장 ──
        MarketFilterSection(prefs = prefs, repository = repository)

        Spacer(Modifier.height(24.dp))

        // ── 시세 서버 ──
        SectionTitle("시세 서버")
        Text(
            text = "가락·강서 시세를 수집하는 서버 주소입니다.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 10.dp),
        )
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = {
                        serverUrl = it
                        serverSaved = false
                        testResult = null
                    },
                    label = { Text("서버 주소") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            prefs.serverBaseUrl = serverUrl.trim()
                            serverSaved = true
                            onServerChanged()
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("저장") }
                    OutlinedButton(
                        onClick = {
                            testing = true
                            testResult = null
                            scope.launch {
                                testResult = runCatching {
                                    val meta = api.meta()
                                    "연결 성공 (서버 버전 ${meta.version})"
                                }.fold(
                                    onSuccess = { it },
                                    onFailure = { "연결 실패: ${it.message}" },
                                )
                                testing = false
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        if (testing) {
                            CircularProgressIndicator(Modifier.padding(end = 6.dp))
                        }
                        Text("연결 테스트")
                    }
                }
                if (serverSaved) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "저장됐습니다. 시세를 다시 불러옵니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                testResult?.let { msg ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (msg.startsWith("연결 성공")) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.error
                        },
                    )
                }
            }
        }

        Spacer(Modifier.height(24.dp))

        // ── 자동 업데이트 ──
        SectionTitle("앱 자동 업데이트")
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "앱 열 때 새 버전 확인",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "앱을 열거나 다시 돌아올 때마다 확인해 새 버전이 있으면 바로 알려드립니다",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = autoUpdate,
                        onCheckedChange = {
                            autoUpdate = it
                            prefs.autoUpdateCheck = it
                        },
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "현재 버전 ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(onClick = onCheckUpdate) { Text("지금 확인") }
                }
                when (val st = currentUpdate) {
                    is UpdateUiState.Checking -> {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "새 버전을 확인하는 중입니다…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    is UpdateUiState.UpToDate -> {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "최신 버전을 사용 중입니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    is UpdateUiState.Failed -> {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            st.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    else -> Unit
                }
            }
        }

        Spacer(Modifier.height(24.dp))

        // ── 캐시 관리 ──
        SectionTitle("저장된 시세 캐시")
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                val countState = produceState<Int?>(initialValue = null) {
                    value = runCatching { repository.cacheCount() }.getOrNull()
                }
                cacheCount = countState.value
                Text(
                    text = when {
                        cacheCleared -> "캐시를 비웠습니다."
                        cacheCount != null -> "서버 장애 시 보여줄 오프라인 캐시 ${cacheCount}건이 저장돼 있습니다."
                        else -> "오프라인 캐시를 확인하는 중입니다…"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        scope.launch {
                            runCatching { repository.clearCache() }
                            cacheCleared = true
                            cacheCount = 0
                        }
                    },
                ) { Text("캐시 지우기") }
            }
        }

        Spacer(Modifier.height(24.dp))

        // ── 데이터 출처 ──
        SectionTitle("데이터 출처")
        val sourcesState = produceState<List<Pair<String, String>>?>(initialValue = null) {
            value = runCatching {
                val res = api.sources()
                res.sources.map { it.name to it.url } +
                    res.corporations.map { it.name to (it.homepageUrl ?: "") }
            }.getOrNull()
        }
        Card(
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(8.dp)) {
                val sources = sourcesState.value
                if (sources == null) {
                    Text(
                        text = "출처 정보를 불러오는 중입니다…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                } else if (sources.isEmpty()) {
                    Text(
                        text = "출처 정보를 불러오지 못했습니다. 서버를 확인해주세요.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                } else {
                    sources.forEach { (name, url) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = url.isNotBlank()) {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(url)),
                                        )
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = name,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            if (url.isNotBlank()) {
                                Icon(
                                    painter = androidx.compose.ui.res.painterResource(
                                        com.nonggaon.app.R.drawable.ic_open_in_new,
                                    ),
                                    contentDescription = "외부 사이트 열기",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = "본 앱의 시세는 각 도매시장·법인의 공개 자료를 수집한 참고 정보입니다. " +
                "실제 계약·납품의 기준 자료나 손해배상 등 증빙 자료로 사용할 수 없습니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(32.dp))
    }
}

/**
 * 관심 시장 설정: 홈 '오늘의 경매 시세'에 표시할 시장만 선택한다.
 * 아무것도 선택하지 않으면 전체 시장을 표시한다.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MarketFilterSection(prefs: AppPreferences, repository: PriceRepository) {
    val selected by prefs.visibleMarketCodesFlow.collectAsState()
    val marketsState = produceState<List<Market>>(initialValue = repository.cachedMarkets()) {
        value = repository.markets()
    }
    val markets = marketsState.value

    SectionTitle("관심 시장")
    Text(
        text = "‘오늘의 경매 시세’에 표시할 시장을 선택하세요. 선택하지 않으면 전체 시장이 표시됩니다.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 10.dp),
    )
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            if (markets.isEmpty()) {
                Text(
                    text = "시장 목록을 불러오는 중입니다…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    markets.forEach { market ->
                        val isSelected = market.code in selected
                        FilterChip(
                            selected = isSelected,
                            onClick = {
                                prefs.visibleMarketCodes = if (isSelected) {
                                    selected - market.code
                                } else {
                                    selected + market.code
                                }
                            },
                            label = { Text(market.displayName, maxLines = 1, softWrap = false) },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val visibleCount = if (selected.isEmpty()) markets.size else markets.count { it.code in selected }
                    Text(
                        text = if (selected.isEmpty()) {
                            "전체 시장 표시 중 (${markets.size}개)"
                        } else {
                            "선택한 ${visibleCount}개 시장만 표시합니다"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    if (selected.isNotEmpty()) {
                        TextButton(onClick = { prefs.visibleMarketCodes = emptySet() }) {
                            Text("전체 보기")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(bottom = 6.dp),
    )
}
