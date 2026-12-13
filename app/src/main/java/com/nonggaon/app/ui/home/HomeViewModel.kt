package com.nonggaon.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nonggaon.app.data.model.DEFAULT_ITEMS
import com.nonggaon.app.data.model.ItemDaily
import com.nonggaon.app.data.model.Market
import com.nonggaon.app.data.repository.PriceRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class HomeUiState(
    val market: Market = Market.GARAK,
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val items: List<ItemDaily> = emptyList(),
    val fromCache: Boolean = false,
    val error: String? = null,
    val latestDateLabel: String? = null,
)

class HomeViewModel(private val repository: PriceRepository) : ViewModel() {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    init {
        load(Market.GARAK)
    }

    fun selectMarket(market: Market) {
        if (_state.value.market == market && _state.value.items.isNotEmpty()) return
        load(market)
    }

    fun refresh() {
        load(_state.value.market, refreshing = true)
    }

    private fun load(market: Market, refreshing: Boolean = false) {
        viewModelScope.launch {
            _state.value = _state.value.copy(
                market = market,
                loading = _state.value.items.isEmpty(),
                refreshing = refreshing,
                error = null,
            )
            try {
                val result = repository.dailySummaries(DEFAULT_ITEMS, market)
                val dateLabel = result.data.firstOrNull()?.point?.date
                _state.value = _state.value.copy(
                    loading = false,
                    refreshing = false,
                    items = result.data,
                    fromCache = result.fromCache,
                    latestDateLabel = dateLabel,
                    error = null,
                )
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
