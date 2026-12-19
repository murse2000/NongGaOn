package com.nonggaon.app.ui.compare

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nonggaon.app.data.model.CorpsResponse
import com.nonggaon.app.data.model.DEFAULT_ITEMS
import com.nonggaon.app.data.model.ItemMaster
import com.nonggaon.app.data.model.Market
import com.nonggaon.app.data.repository.PriceRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class CompareUiState(
    /** 법인별 비교를 제공하는 시장만 (가락·강서) */
    val markets: List<Market> = Market.FALLBACK,
    val market: Market = Market.GARAK,
    val selectedItem: ItemMaster = DEFAULT_ITEMS.first(),
    /** 선택한 등급 코드. [GRADE_ALL]이면 기존 전체 평균(법인별가격)을 표시한다 */
    val selectedGrade: String = CompareViewModel.GRADE_ALL,
    val loading: Boolean = true,
    val corps: CorpsResponse? = null,
    val error: String? = null,
)

class CompareViewModel(private val repository: PriceRepository) : ViewModel() {

    companion object {
        const val GRADE_ALL = "ALL"
    }

    private val _state = MutableStateFlow(
        CompareUiState(markets = corporationMarkets(repository.cachedMarkets())),
    )
    val state: StateFlow<CompareUiState> = _state.asStateFlow()

    /** 진행 중인 로드 작업. 시장/품목을 빠르게 바꿔도 마지막 선택만 반영되도록 취소한다. */
    private var loadJob: Job? = null

    init {
        load()
        loadMarkets()
    }

    private fun corporationMarkets(all: List<Market>): List<Market> =
        all.filter { it.hasCorporations }.ifEmpty { Market.FALLBACK }

    private fun loadMarkets() {
        viewModelScope.launch {
            val markets = corporationMarkets(repository.markets())
            val current = _state.value
            val selected = markets.firstOrNull { it.code == current.market.code }
                ?: markets.firstOrNull() ?: Market.GARAK
            _state.value = current.copy(markets = markets, market = selected)
        }
    }

    fun selectMarket(market: Market) {
        if (market.code == _state.value.market.code) return
        _state.value = _state.value.copy(market = market)
        load()
    }

    fun selectItem(item: ItemMaster) {
        if (item.itemId == _state.value.selectedItem.itemId) return
        _state.value = _state.value.copy(selectedItem = item)
        load()
    }

    /** 등급 칩 선택. 서버가 모든 등급을 한 번에 내려주므로 재호출 없이 표시만 바꾼다. */
    fun selectGrade(gradeCode: String) {
        if (gradeCode == _state.value.selectedGrade) return
        _state.value = _state.value.copy(selectedGrade = gradeCode)
    }

    fun refresh() = load()

    private fun load() {
        val current = _state.value
        loadJob?.cancel()
        _state.value = current.copy(
            loading = true,
            error = null,
            selectedGrade = GRADE_ALL,
        )
        loadJob = viewModelScope.launch {
            try {
                val result = repository.corps(current.market, current.selectedItem)
                _state.value = _state.value.copy(loading = false, corps = result.data)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    loading = false,
                    error = e.message ?: "법인별 시세를 불러오지 못했습니다",
                )
            }
        }
    }
}
