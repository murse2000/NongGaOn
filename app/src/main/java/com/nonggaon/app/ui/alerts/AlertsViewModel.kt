package com.nonggaon.app.ui.alerts

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nonggaon.app.alert.PriceAlertScheduler
import com.nonggaon.app.data.alert.PriceAlertRule
import com.nonggaon.app.data.local.AppPreferences
import com.nonggaon.app.data.model.CorpGradeUnit
import com.nonggaon.app.data.model.CorpsResponse
import com.nonggaon.app.data.model.DEFAULT_ITEMS
import com.nonggaon.app.data.model.ItemMaster
import com.nonggaon.app.data.model.Market
import com.nonggaon.app.data.repository.PriceRepository
import com.nonggaon.app.ui.compare.resolveGradeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

data class AlertsUiState(
    val markets: List<Market> = listOf(Market.GARAK, Market.GANGSEO),
    val market: Market = Market.GARAK,
    val item: ItemMaster = DEFAULT_ITEMS.first(),
    val corps: CorpsResponse? = null,
    val loadingPreview: Boolean = true,
    val selectedGrade: String = "0",
    val selectedUnit: String = "",
    val selectedCorp: String = "ALL",
    val above: Boolean = false,
    val targetText: String = "",
    val rules: List<PriceAlertRule> = emptyList(),
    val message: String? = null,
    val error: String? = null,
)

class AlertsViewModel(
    application: Application,
    private val repository: PriceRepository,
    private val prefs: AppPreferences,
) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(AlertsUiState(rules = prefs.alertRules))
    val state: StateFlow<AlertsUiState> = _state.asStateFlow()

    private var previewJob: Job? = null

    init {
        viewModelScope.launch {
            prefs.alertRulesFlow.collect { rules ->
                _state.value = _state.value.copy(rules = rules)
            }
        }
        loadPreview()
    }

    fun selectMarket(market: Market) {
        if (market.code == _state.value.market.code) return
        _state.value = _state.value.copy(
            market = market,
            selectedGrade = "0",
            selectedUnit = "",
            selectedCorp = "ALL",
            corps = null,
            error = null,
            message = null,
        )
        loadPreview()
    }

    fun selectItem(item: ItemMaster) {
        if (item.itemId == _state.value.item.itemId) return
        _state.value = _state.value.copy(
            item = item,
            selectedGrade = "0",
            selectedUnit = "",
            selectedCorp = "ALL",
            corps = null,
            error = null,
            message = null,
        )
        loadPreview()
    }

    fun selectGrade(code: String) {
        _state.value = _state.value.copy(selectedGrade = code, selectedCorp = "ALL", message = null)
    }

    fun selectUnit(unitName: String) {
        _state.value = _state.value.copy(selectedUnit = unitName, selectedCorp = "ALL", message = null)
    }

    fun selectCorp(name: String) {
        _state.value = _state.value.copy(selectedCorp = name, message = null)
    }

    fun setAbove(above: Boolean) {
        _state.value = _state.value.copy(above = above, message = null)
    }

    fun setTarget(text: String) {
        _state.value = _state.value.copy(
            targetText = text.filter { it.isDigit() }.take(9),
            message = null,
        )
    }

    fun resolveUnit(corps: CorpsResponse, selectedUnit: String): CorpGradeUnit? =
        resolveGradeUnit(corps, selectedUnit)

    private fun loadPreview() {
        val current = _state.value
        previewJob?.cancel()
        _state.value = current.copy(loadingPreview = true, error = null)
        previewJob = viewModelScope.launch {
            try {
                val result = repository.corps(current.market, current.item)
                _state.value = _state.value.copy(
                    loadingPreview = false,
                    corps = result.data,
                    error = null,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    loadingPreview = false,
                    corps = null,
                    error = e.message ?: "현재 시세를 불러오지 못했습니다",
                )
            }
        }
    }

    fun addRule() {
        val current = _state.value
        val target = current.targetText.toDoubleOrNull()
        if (target == null || target <= 0.0) {
            _state.value = current.copy(message = "목표가를 숫자로 입력해 주세요")
            return
        }
        val corps = current.corps
        if (corps == null) {
            _state.value = current.copy(message = "시세를 불러온 뒤 다시 시도해 주세요")
            return
        }
        val unit = resolveGradeUnit(corps, current.selectedUnit)
        val grade = unit?.grades?.firstOrNull { it.gradeCode == current.selectedGrade }
            ?: corps.grades.firstOrNull { it.gradeCode == current.selectedGrade }
        val rule = PriceAlertRule(
            id = UUID.randomUUID().toString(),
            marketCode = current.market.code,
            marketName = current.market.displayName,
            itemId = current.item.itemId,
            itemName = current.item.name,
            gradeCode = current.selectedGrade,
            gradeName = grade?.gradeName ?: current.selectedGrade,
            unitName = unit?.unitName ?: corps.gradeUnit,
            corpName = current.selectedCorp,
            above = current.above,
            targetPrice = target,
        )
        prefs.alertRules = prefs.alertRules + rule
        PriceAlertScheduler.sync(getApplication(), true)
        _state.value = _state.value.copy(
            targetText = "",
            message = "알림 규칙을 추가했습니다 (15분마다 확인)",
        )
    }

    fun removeRule(id: String) {
        val remaining = prefs.alertRules.filterNot { it.id == id }
        prefs.alertRules = remaining
        PriceAlertScheduler.sync(getApplication(), remaining.isNotEmpty())
        _state.value = _state.value.copy(message = "알림 규칙을 삭제했습니다")
    }
}
