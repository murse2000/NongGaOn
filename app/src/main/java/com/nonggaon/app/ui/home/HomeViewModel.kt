package com.nonggaon.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nonggaon.app.data.model.DEFAULT_ITEMS
import com.nonggaon.app.data.model.ItemDaily
import com.nonggaon.app.data.model.Market
import com.nonggaon.app.data.repository.PriceRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class HomeUiState(
    /** 시장 선택지 (서버 /api/v1/markets 기준, 캐시 사용) */
    val markets: List<Market> = Market.FALLBACK,
    val market: Market = Market.GARAK,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val items: List<ItemDaily> = emptyList(),
    val fromCache: Boolean = false,
    val error: String? = null,
    val latestDateLabel: String? = null,
    /** 선택한 조회 일자 (null = 최신 거래일) */
    val selectedDate: String? = null,
)

class HomeViewModel(private val repository: PriceRepository) : ViewModel() {

    private val _state = MutableStateFlow(
        HomeUiState(markets = repository.cachedMarkets()),
    )
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    /** 진행 중인 로드 작업. 새 로드 시작 시 취소해 낡은 응답이 화면을 덮지 않게 한다. */
    private var loadJob: Job? = null

    init {
        loadMarkets()
        load(Market.GARAK)
    }

    /** 시장 목록을 서버에서 갱신해 캐시한다 (추가된 시장은 앱 업데이트 없이 노출). */
    private fun loadMarkets() {
        viewModelScope.launch {
            val markets = repository.markets()
            if (markets.isEmpty()) return@launch
            val current = _state.value
            val selected = markets.firstOrNull { it.code == current.market.code }
                ?: markets.firstOrNull() ?: Market.GARAK
            _state.value = current.copy(markets = markets, market = selected)
        }
    }

    fun selectMarket(market: Market) {
        if (_state.value.market.code == market.code && _state.value.items.isNotEmpty()) return
        load(market, date = _state.value.selectedDate)
    }

    /** 일자 선택(null이면 최신 거래일) */
    fun selectDate(date: String?) {
        if (date == _state.value.selectedDate) return
        load(_state.value.market, date = date)
    }

    fun refresh() {
        load(_state.value.market, date = _state.value.selectedDate, refreshing = true)
    }

    private fun load(market: Market, date: String? = null, refreshing: Boolean = false) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.value = _state.value.copy(
                market = market,
                selectedDate = date,
                loading = _state.value.items.isEmpty(),
                refreshing = refreshing,
                error = null,
            )
            try {
                // 1단계: 요약만으로 화면을 즉시 갱신한다 (시장/날짜 전환이 바로 반영됨)
                val result = repository.dailySummaries(DEFAULT_ITEMS, market, date)
                val dateLabel = result.data.firstOrNull()?.point?.date
                _state.value = _state.value.copy(
                    loading = false,
                    refreshing = false,
                    items = result.data,
                    fromCache = result.fromCache,
                    latestDateLabel = dateLabel,
                    error = null,
                )

                // 2단계: 스파크라인 후속 로드 (취소되면 여기서 중단되어 낡은 데이터가 화면을 덮지 않음)
                if (!result.fromCache) {
                    val sparks = repository.sparklines(DEFAULT_ITEMS, market)
                    val current = _state.value
                    if (current.market.code == market.code && current.selectedDate == date) {
                        _state.value = current.copy(
                            items = current.items.map { daily ->
                                daily.copy(sparkline = sparks[daily.item.itemId] ?: daily.sparkline)
                            },
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    loading = false,
                    refreshing = false,
                    error = e.message ?: "시세 데이터를 불러오지 못했습니다",
                )
            }
        }
    }
}
