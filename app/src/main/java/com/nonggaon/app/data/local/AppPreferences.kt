package com.nonggaon.app.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.nonggaon.app.BuildConfig
import com.nonggaon.app.data.alert.PriceAlertRule
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 서버 주소, 글자 크기, 자동 업데이트 등 사용자 설정 저장소 */
class AppPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    /** 시세 서버 기본 주소 (crazyoh-server) */
    var serverBaseUrl: String
        get() = prefs.getString(KEY_SERVER_URL, BuildConfig.SERVER_BASE_URL) ?: BuildConfig.SERVER_BASE_URL
        set(value) = prefs.edit { putString(KEY_SERVER_URL, value.trimEnd('/')) }

    /** 글자 크기 단계: 0=보통, 1=크게, 2=아주 크게 */
    var fontScaleLevel: Int
        get() = prefs.getInt(KEY_FONT_SCALE, 0)
        set(value) {
            val clamped = value.coerceIn(0, 2)
            prefs.edit { putInt(KEY_FONT_SCALE, clamped) }
            _fontScaleLevel.value = clamped
        }

    private val _fontScaleLevel = MutableStateFlow(prefs.getInt(KEY_FONT_SCALE, 0))
    /** 글자 크기 단계 변경을 전역 UI에 즉시 반영하기 위한 흐름 */
    val fontScaleLevelFlow: StateFlow<Int> = _fontScaleLevel.asStateFlow()

    /** 앱 시작 시 자동 업데이트 확인 여부 */
    var autoUpdateCheck: Boolean
        get() = prefs.getBoolean(KEY_AUTO_UPDATE, true)
        set(value) = prefs.edit { putBoolean(KEY_AUTO_UPDATE, value) }

    var lastUpdateCheckAt: Long
        get() = prefs.getLong(KEY_LAST_UPDATE_CHECK, 0L)
        set(value) = prefs.edit { putLong(KEY_LAST_UPDATE_CHECK, value) }

    /** 마지막으로 연결에 성공한 서버 주소 (폴백 우선순위용) */
    var lastGoodServerUrl: String
        get() = prefs.getString(KEY_LAST_GOOD_URL, "") ?: ""
        set(value) = prefs.edit { putString(KEY_LAST_GOOD_URL, value.trimEnd('/')) }

    private val _visibleMarketCodes = MutableStateFlow(
        parseMarketCodes(prefs.getString(KEY_VISIBLE_MARKETS, "")),
    )
    /** 관심 시장 필터 변경을 홈 화면에 즉시 반영하기 위한 흐름 */
    val visibleMarketCodesFlow: StateFlow<Set<String>> = _visibleMarketCodes.asStateFlow()

    /** 홈 '오늘의 경매 시세'에 표시할 시장 코드 집합. 비어 있으면 전체 시장 표시 */
    var visibleMarketCodes: Set<String>
        get() = _visibleMarketCodes.value
        set(value) {
            prefs.edit { putString(KEY_VISIBLE_MARKETS, value.sorted().joinToString(",")) }
            _visibleMarketCodes.value = value
        }

    /** 서버에서 받은 시장 목록 JSON 캐시 (오프라인·첫 실행 폴백용) */
    var marketsJson: String
        get() = prefs.getString(KEY_MARKETS_JSON, "") ?: ""
        set(value) = prefs.edit { putString(KEY_MARKETS_JSON, value) }

    private val _alertRules = MutableStateFlow(readAlertRules())
    /** 가격 알림 규칙 변경을 알림 화면에 즉시 반영하기 위한 흐름 */
    val alertRulesFlow: StateFlow<List<PriceAlertRule>> = _alertRules.asStateFlow()

    /** 가격 알림 규칙 목록 (JSON 직렬화 저장) */
    var alertRules: List<PriceAlertRule>
        get() = _alertRules.value
        set(value) {
            prefs.edit { putString(KEY_ALERT_RULES, Gson().toJson(value)) }
            _alertRules.value = value
        }

    private fun readAlertRules(): List<PriceAlertRule> {
        val json = prefs.getString(KEY_ALERT_RULES, "") ?: ""
        if (json.isBlank()) return emptyList()
        return try {
            val type = object : TypeToken<List<PriceAlertRule>>() {}.type
            Gson().fromJson<List<PriceAlertRule>>(json, type) ?: emptyList()
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** 마지막 알림 발송 날짜(yyyyMMdd)와 같은 날 이미 알림한 규칙 ID 목록 */
    var alertNotifiedDay: String
        get() = prefs.getString(KEY_ALERT_NOTIFIED_DAY, "") ?: ""
        set(value) = prefs.edit { putString(KEY_ALERT_NOTIFIED_DAY, value) }

    var alertNotifiedIds: String
        get() = prefs.getString(KEY_ALERT_NOTIFIED_IDS, "") ?: ""
        set(value) = prefs.edit { putString(KEY_ALERT_NOTIFIED_IDS, value) }

    /** 사용자가 본 릴리즈 태그 (다시 묻지 않기) */
    var dismissedReleaseTag: String
        get() = prefs.getString(KEY_DISMISSED_TAG, "") ?: ""
        set(value) = prefs.edit { putString(KEY_DISMISSED_TAG, value) }

    companion object {
        private const val FILE_NAME = "nonggaon_prefs"
        private const val KEY_SERVER_URL = "server_base_url"
        private const val KEY_FONT_SCALE = "font_scale_level"
        private const val KEY_AUTO_UPDATE = "auto_update_check"
        private const val KEY_LAST_UPDATE_CHECK = "last_update_check_at"
        private const val KEY_DISMISSED_TAG = "dismissed_release_tag"
        private const val KEY_LAST_GOOD_URL = "last_good_server_url"
        private const val KEY_MARKETS_JSON = "markets_json"
        private const val KEY_VISIBLE_MARKETS = "visible_market_codes"
        private const val KEY_ALERT_RULES = "alert_rules_json"
        private const val KEY_ALERT_NOTIFIED_DAY = "alert_notified_day"
        private const val KEY_ALERT_NOTIFIED_IDS = "alert_notified_ids"

        private fun parseMarketCodes(csv: String?): Set<String> =
            csv.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()

        /** 글자 크기 단계별 배율 */
        fun fontScaleFor(level: Int): Float = when (level) {
            1 -> 1.25f
            2 -> 1.5f
            else -> 1.0f
        }
    }
}
