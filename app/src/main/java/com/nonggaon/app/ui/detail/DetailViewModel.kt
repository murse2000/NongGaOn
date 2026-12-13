package com.nonggaon.app.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nonggaon.app.data.model.AuctionsResponse
import com.nonggaon.app.data.model.CorpsResponse
import com.nonggaon.app.data.model.DEFAULT_ITEMS
import com.nonggaon.app.data.model.GradesResponse
import com.nonggaon.app.data.model.Market
import com.nonggaon.app.data.model.PricePoint
import com.nonggaon.app.data.repository.PriceRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DetailUiState(
    val itemName: String = "",
    val loading: Boolean = true,
    val days: Int = 30,
    val points: List<PricePoint> = emptyList(),       // 선택 단위 적용 후 시계열
    val allPoints: List<PricePoint> = emptyList(),    // 단위 선택용 원본
    val units: List<String> = emptyList(),
    val selectedUnit: String? = null,
    val grades: GradesResponse? = null,
    val corps: CorpsResponse? = null,
    val auctions: AuctionsResponse? = null,
    val error: String? = null,
    val fromCache: Boolean = false,
    /** 선택한 조회 일자 (null = 최신 거래일) */
    val selectedDate: String? = null,
) {
    /** 선택 일자의 행 우선, 없으면 시계열 마지막 행 */
    val latest: PricePoint?
        get() {
            if (selectedDate != null) {
                points.lastOrNull { it.date == selectedDate }?.let { return it }
            }
            return points.lastOrNull()
        }
}

class DetailViewModel(
    private val repository: PriceRepository,
    private val market: Market,
    private val itemId: String,
) : ViewModel() {

    private val item = DEFAULT_ITEMS.first { it.itemId == itemId }

    private val _state = MutableStateFlow(DetailUiState(itemName = item.name))
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    init {
        load(days = 30)
    }

    fun selectDays(days: Int) {
        if (days == _state.value.days) return
        load(days)
    }

    fun selectUnit(unit: String) {
        applyUnit(unit)
    }

    /** 일자 선택: 등급별·법인별·낙찰 내역을 해당 날짜로 다시 조회한다 */
    fun selectDate(date: String?) {
        if (date == _state.value.selectedDate) return
        _state.value = _state.value.copy(selectedDate = date, grades = null, corps = null, auctions = null)
        viewModelScope.launch { loadAux(date) }
    }

    private fun load(days: Int) {
        viewModelScope.launch {
            _state.value = _state.value.copy(loading = true, days = days, error = null)
            try {
                val seriesResult = repository.series(market, item, days, "ALL")
                val all = seriesResult.data
                val units = all.map { it.unitName }.distinct()
                val repUnit = representativeUnit(all)
                _state.value = _state.value.copy(
                    loading = false,
                    allPoints = all,
                    units = units,
                    fromCache = seriesResult.fromCache,
                )
                applyUnit(repUnit)
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    loading = false,
                    error = e.message ?: "시세 데이터를 불러오지 못했습니다",
                )
                return@launch
            }

            loadAux(null)
        }
    }

    private suspend fun loadAux(date: String?) {
        // 등급별·법인별·낙찰 내역은 보조 데이터라 실패해도 차트를 막지 않는다
        runCatching { repository.grades(market, item, date) }
            .onSuccess { _state.value = _state.value.copy(grades = it.data) }
        runCatching { repository.corps(market, item, date) }
            .onSuccess { _state.value = _state.value.copy(corps = it.data) }
        runCatching { repository.auctions(market, item, date) }
            .onSuccess { _state.value = _state.value.copy(auctions = it.data) }
    }

    private fun applyUnit(unit: String?) {
        val current = _state.value
        if (unit == null) {
            _state.value = current.copy(points = current.allPoints, selectedUnit = null)
            return
        }
        _state.value = current.copy(
            points = current.allPoints.filter { it.unitName == unit },
            selectedUnit = unit,
        )
    }

    /** 최신 일자에서 수량이 가장 큰 단위를 대표 단위로 */
    private fun representativeUnit(points: List<PricePoint>): String? {
        val latestDate = points.maxOfOrNull { it.date } ?: return null
        return points.filter { it.date == latestDate }
            .maxByOrNull { it.unitQty }?.unitName
    }
}
