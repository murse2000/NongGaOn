package com.nonggaon.app.ui.compare

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nonggaon.app.data.model.CorpsResponse
import com.nonggaon.app.data.model.DEFAULT_ITEMS
import com.nonggaon.app.data.model.ItemMaster
import com.nonggaon.app.data.model.Market
import com.nonggaon.app.data.repository.PriceRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class CompareUiState(
    val market: Market = Market.GARAK,
    val selectedItem: ItemMaster = DEFAULT_ITEMS.first(),
    val loading: Boolean = true,
    val corps: CorpsResponse? = null,
    val error: String? = null,
)

class CompareViewModel(private val repository: PriceRepository) : ViewModel() {

    private val _state = MutableStateFlow(CompareUiState())
    val state: StateFlow<CompareUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun selectMarket(market: Market) {
        if (market == _state.value.market) return
        _state.value = _state.value.copy(market = market)
        load()
    }

    fun selectItem(item: ItemMaster) {
        if (item.itemId == _state.value.selectedItem.itemId) return
        _state.value = _state.value.copy(selectedItem = item)
        load()
    }

    fun refresh() = load()

    private fun load() {
        val current = _state.value
        viewModelScope.launch {
            _state.value = current.copy(loading = true, error = null)
            try {
                val result = repository.corps(current.market, current.selectedItem)
                _state.value = _state.value.copy(loading = false, corps = result.data)
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    loading = false,
                    error = e.message ?: "법인별 시세를 불러오지 못했습니다",
                )
            }
        }
    }
}
