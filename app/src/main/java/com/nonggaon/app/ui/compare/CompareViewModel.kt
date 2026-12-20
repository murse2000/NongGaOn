package com.nonggaon.app.ui.compare

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nonggaon.app.data.model.CorpGradeUnit
import com.nonggaon.app.data.model.CorpTrendResponse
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
    /** 선택한 등급 코드. [CompareViewModel.GRADE_ALL]이면 기존 전체 평균(법인별가격)을 표시한다 */
    val selectedGrade: String = CompareViewModel.GRADE_ALL,
    /** 선택한 거래단위. 빈 값이면 응답의 대표(첫) 단위 */
    val selectedUnit: String = "",
    /** 가격 추이를 볼 법인. [CompareViewModel.CORP_ALL]이면 등급 전체 평균(시장 평균) */
    val selectedCorp: String = CompareViewModel.CORP_ALL,
    val trendDays: Int = CompareViewModel.TREND_DAYS_SHORT,
    val loading: Boolean = true,
    val corps: CorpsResponse? = null,
    val trend: CorpTrendResponse? = null,
    val trendLoading: Boolean = false,
    val trendError: String? = null,
    val error: String? = null,
)

class CompareViewModel(private val repository: PriceRepository) : ViewModel() {

    companion object {
        const val GRADE_ALL = "ALL"
        const val CORP_ALL = "ALL"
        const val TREND_DAYS_SHORT = 7
        const val TREND_DAYS_LONG = 30
    }

    private val _state = MutableStateFlow(
        CompareUiState(markets = corporationMarkets(repository.cachedMarkets())),
    )
    val state: StateFlow<CompareUiState> = _state.asStateFlow()

    /** 진행 중인 로드 작업. 시장/품목을 빠르게 바꿔도 마지막 선택만 반영되도록 취소한다. */
    private var loadJob: Job? = null

    /** 가격 추이 로드. 등급/단위/법인/기간이 바뀌면 취소하고 토큰으로 늦은 응답을 무시한다. */
    private var trendJob: Job? = null
    private var trendToken = 0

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

    /** 등급 칩 선택. 전체가 아니면 해당 등급의 가격 추이를 불러온다. */
    fun selectGrade(gradeCode: String) {
        if (gradeCode == _state.value.selectedGrade) return
        _state.value = _state.value.copy(
            selectedGrade = gradeCode,
            selectedUnit = "",
            selectedCorp = CORP_ALL,
            trend = null,
            trendLoading = false,
            trendError = null,
        )
        if (gradeCode == GRADE_ALL) {
            cancelTrend()
        } else {
            loadTrend()
        }
    }

    /** 거래단위 칩 선택. 등급을 보고 있으면 그 단위 기준 추이를 다시 불러온다. */
    fun selectUnit(unitName: String) {
        if (unitName == _state.value.selectedUnit) return
        _state.value = _state.value.copy(
            selectedUnit = unitName,
            trend = null,
            trendLoading = false,
            trendError = null,
        )
        if (_state.value.selectedGrade != GRADE_ALL) loadTrend()
    }

    /** 추이 차트 법인 선택 (CORP_ALL = 시장 평균). */
    fun selectCorp(corpName: String) {
        if (corpName == _state.value.selectedCorp) return
        _state.value = _state.value.copy(
            selectedCorp = corpName,
            trend = null,
            trendLoading = false,
            trendError = null,
        )
        if (_state.value.selectedGrade != GRADE_ALL) loadTrend()
    }

    /** 추이 기간 선택 (7일/30일). */
    fun selectTrendDays(days: Int) {
        if (days == _state.value.trendDays) return
        _state.value = _state.value.copy(
            trendDays = days,
            trend = null,
            trendLoading = false,
            trendError = null,
        )
        if (_state.value.selectedGrade != GRADE_ALL) loadTrend()
    }

    fun refresh() = load()

    private fun load() {
        val current = _state.value
        loadJob?.cancel()
        cancelTrend()
        _state.value = current.copy(
            loading = true,
            error = null,
            selectedGrade = GRADE_ALL,
            selectedUnit = "",
            selectedCorp = CORP_ALL,
            trend = null,
            trendLoading = false,
            trendError = null,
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

    private fun cancelTrend() {
        trendJob?.cancel()
        trendJob = null
        trendToken++
    }

    private fun loadTrend() {
        val current = _state.value
        val corps = current.corps
        val gradeCode = current.selectedGrade
        if (gradeCode == GRADE_ALL || corps == null) {
            cancelTrend()
            _state.value = _state.value.copy(trendLoading = false)
            return
        }
        val unit = resolveGradeUnit(corps, current.selectedUnit)?.unitName.orEmpty()
        val corp = current.selectedCorp
        val days = current.trendDays
        val market = current.market
        val item = current.selectedItem
        trendJob?.cancel()
        val token = ++trendToken
        _state.value = current.copy(trendLoading = true, trendError = null)
        trendJob = viewModelScope.launch {
            try {
                val result = repository.corpTrend(market, item, corp, gradeCode, unit, days)
                if (token != trendToken) return@launch
                _state.value = _state.value.copy(
                    trendLoading = false,
                    trend = result.data,
                    trendError = null,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (token != trendToken) return@launch
                _state.value = _state.value.copy(
                    trendLoading = false,
                    trend = null,
                    trendError = e.message ?: "가격 추이를 불러오지 못했습니다",
                )
            }
        }
    }
}

/**
 * 응답에서 선택한 거래단위(없으면 대표 단위 첫 번째)의 등급 목록을 꺼낸다.
 * 서버가 gradeUnits를 내려주기 전 구버전 응답(grades/gradeUnit)도 지원한다.
 */
fun resolveGradeUnit(corps: CorpsResponse, selectedUnit: String): CorpGradeUnit? {
    if (corps.gradeUnits.isNotEmpty()) {
        return corps.gradeUnits.firstOrNull { it.unitName == selectedUnit }
            ?: corps.gradeUnits.first()
    }
    if (corps.grades.isNotEmpty()) {
        return CorpGradeUnit(corps.gradeUnit, corps.grades)
    }
    return null
}
