package com.nonggaon.app.ui.compare

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nonggaon.app.data.model.DEFAULT_ITEMS
import com.nonggaon.app.data.model.ItemMaster
import com.nonggaon.app.data.model.MarketCompareItem
import com.nonggaon.app.data.repository.PriceRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class MarketCompareUiState(
    val items: List<ItemMaster> = DEFAULT_ITEMS,
    val selectedItem: ItemMaster = DEFAULT_ITEMS.first(),
    val markets: List<MarketCompareItem> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
)

class MarketCompareViewModel(private val repository: PriceRepository) : ViewModel() {

    private val _state = MutableStateFlow(MarketCompareUiState())
    val state: StateFlow<MarketCompareUiState> = _state.asStateFlow()

    private var loadJob: Job? = null

    init {
        load()
    }

    fun selectItem(item: ItemMaster) {
        if (item.itemId == _state.value.selectedItem.itemId) return
        _state.value = _state.value.copy(selectedItem = item)
        load()
    }

    fun refresh() = load()

    private fun load() {
        val item = _state.value.selectedItem
        loadJob?.cancel()
        _state.value = _state.value.copy(loading = true, error = null)
        loadJob = viewModelScope.launch {
            try {
                val result = repository.marketCompare(item)
                _state.value = _state.value.copy(
                    loading = false,
                    markets = result.data.markets,
                    error = null,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    loading = false,
                    markets = emptyList(),
                    error = e.message ?: "시장 비교 데이터를 불러오지 못했습니다",
                )
            }
        }
    }
}
