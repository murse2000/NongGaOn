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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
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

    /** 진행 중인 시계열 로드. 새 로드 시작 시 취소해 낡은 응답이 화면을 덮지 않게 한다. */
    private var loadJob: Job? = null

    /** 등급·법인·낙찰 내역 보조 로드. 날짜/기간이 바뀌면 토큰을 올려 이전 응답을 무시한다. */
    private var auxJob: Job? = null
    private var auxToken = 0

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
        _state.value = _state.value.copy(
            selectedDate = date,
            grades = null,
            corps = null,
            auctions = null,
        )
        launchAux(date)
    }

    private fun load(days: Int) {
        loadJob?.cancel()
        cancelAux()
        loadJob = viewModelScope.launch {
            _state.value = _state.value.copy(
                loading = true,
                days = days,
                error = null,
                selectedDate = null,
                grades = null,
                corps = null,
                auctions = null,
            )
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    loading = false,
                    error = e.message ?: "시세 데이터를 불러오지 못했습니다",
                )
                return@launch
            }
            launchAux(null)
        }
    }

    private fun cancelAux() {
        auxJob?.cancel()
        auxJob = null
        auxToken++
    }

    private fun launchAux(date: String?) {
        auxJob?.cancel()
        val token = ++auxToken
        auxJob = viewModelScope.launch {
            // 등급별·법인별·낙찰 내역은 보조 데이터라 실패해도 차트를 막지 않는다.
            // 응답 적용 직전에 토큰을 확인해 늦게 끝난 이전 요청이 새 상태를 덮지 않게 한다.
            val grades = runCatching { repository.grades(market, item, date) }.getOrNull()
            if (token != auxToken) return@launch
            _state.value = _state.value.copy(grades = grades?.data)

            val corps = runCatching { repository.corps(market, item, date) }.getOrNull()
            if (token != auxToken) return@launch
            _state.value = _state.value.copy(corps = corps?.data)

            val auctions = runCatching { repository.auctions(market, item, date) }.getOrNull()
            if (token != auxToken) return@launch
            _state.value = _state.value.copy(auctions = auctions?.data)
        }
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
