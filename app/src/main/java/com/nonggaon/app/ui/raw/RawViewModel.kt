package com.nonggaon.app.ui.raw

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nonggaon.app.data.model.DEFAULT_ITEMS
import com.nonggaon.app.data.model.ItemMaster
import com.nonggaon.app.data.model.Market
import com.nonggaon.app.data.model.RawResponse
import com.nonggaon.app.data.repository.PriceRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class RawUiState(
    val market: Market = Market.GARAK,
    val selectedItem: ItemMaster = DEFAULT_ITEMS.first(),
    val selectedDate: String? = null,
    val loading: Boolean = true,
    val data: RawResponse? = null,
    val rawJson: String? = null,
    val error: String? = null,
)

class RawViewModel(private val repository: PriceRepository) : ViewModel() {

    private val _state = MutableStateFlow(RawUiState())
    val state: StateFlow<RawUiState> = _state.asStateFlow()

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

    fun selectDate(date: String?) {
        if (date == _state.value.selectedDate) return
        _state.value = _state.value.copy(selectedDate = date)
        load()
    }

    fun refresh() = load()

    private fun load() {
        val current = _state.value
        viewModelScope.launch {
            _state.value = current.copy(loading = true, error = null)
            try {
                val raw = repository.raw(current.market, current.selectedItem, current.selectedDate)
                val json = runCatching {
                    repository.rawJson(current.market, current.selectedItem, current.selectedDate)
                }.getOrNull()
                _state.value = _state.value.copy(loading = false, data = raw, rawJson = json)
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    loading = false,
                    error = e.message ?: "원본 데이터를 불러오지 못했습니다",
                )
            }
        }
    }
}
