package com.nonggaon.app.data.alert

import com.nonggaon.app.data.model.CorpsResponse

/** 가격 알림 규칙: 시장·품목·등급·단위·법인(ALL=시장 평균)의 평균가가 목표가 이상/이하일 때 알림 */
data class PriceAlertRule(
    val id: String = "",
    val marketCode: String = "GARAK",
    val marketName: String = "가락시장",
    val itemId: String = "",
    val itemName: String = "",
    val gradeCode: String = "0",
    val gradeName: String = "특",
    val unitName: String = "",
    val corpName: String = "ALL",
    val above: Boolean = false,
    val targetPrice: Double = 0.0,
)

data class AlertHit(
    val rule: PriceAlertRule,
    val currentPrice: Double,
    val unitName: String,
    val gradeName: String,
    val corpLabel: String,
)

/** 알림 규칙 조건 판정 (순수 함수) */
object AlertEvaluator {
    fun check(rule: PriceAlertRule, corps: CorpsResponse): AlertHit? {
        if (rule.targetPrice <= 0.0) return null
        val unit = if (corps.gradeUnits.isNotEmpty()) {
            corps.gradeUnits.firstOrNull { it.unitName == rule.unitName }
                ?: corps.gradeUnits.first()
        } else {
            null
        }
        val grades = unit?.grades ?: corps.grades
        val grade = grades.firstOrNull { it.gradeCode == rule.gradeCode } ?: return null
        val resolvedUnit = unit?.unitName ?: corps.gradeUnit
        val corpLabel = if (rule.corpName == "ALL") "시장 평균" else rule.corpName
        val price = if (rule.corpName == "ALL") {
            grade.avgPrice
        } else {
            grade.corporations.firstOrNull { it.corpName == rule.corpName }?.avgPrice ?: 0.0
        }
        if (price <= 0.0) return null
        val matched = if (rule.above) price >= rule.targetPrice else price <= rule.targetPrice
        return if (matched) AlertHit(rule, price, resolvedUnit, grade.gradeName, corpLabel) else null
    }
}
