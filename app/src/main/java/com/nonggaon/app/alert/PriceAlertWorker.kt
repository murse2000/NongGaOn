package com.nonggaon.app.alert

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.nonggaon.app.MainActivity
import com.nonggaon.app.NongGaOnApp
import com.nonggaon.app.R
import com.nonggaon.app.data.alert.AlertEvaluator
import com.nonggaon.app.data.alert.AlertHit
import com.nonggaon.app.data.alert.PriceAlertRule
import com.nonggaon.app.data.model.DEFAULT_ITEMS
import com.nonggaon.app.data.model.Market
import com.nonggaon.app.util.formatPrice
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 가격 알림 주기 작업 (WorkManager, 최소 15분 간격).
 * 저장된 규칙을 시장·품목별로 묶어 한 번만 조회하고, 조건 충족 시 하루 1회 알림을 보낸다.
 */
class PriceAlertWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? NongGaOnApp ?: return Result.success()
        val prefs = app.container.preferences
        val rules = prefs.alertRules.filter { it.itemId.isNotBlank() && it.targetPrice > 0.0 }
        if (rules.isEmpty()) return Result.success()

        val today = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
        val notified = if (prefs.alertNotifiedDay == today) {
            prefs.alertNotifiedIds.split(',').filter { it.isNotBlank() }.toMutableSet()
        } else {
            prefs.alertNotifiedDay = today
            prefs.alertNotifiedIds = ""
            mutableSetOf()
        }

        var changed = false
        rules.groupBy { it.marketCode to it.itemId }.forEach { (key, group) ->
            if (group.all { it.id in notified }) return@forEach
            val item = DEFAULT_ITEMS.firstOrNull { it.itemId == key.second } ?: return@forEach
            val market = Market.fromCode(key.first, app.container.repository.cachedMarkets())
            val corps = try {
                app.container.repository.corps(market, item).data
            } catch (e: Exception) {
                return@forEach
            }
            group.forEach { rule ->
                if (rule.id in notified) return@forEach
                val hit = AlertEvaluator.check(rule, corps) ?: return@forEach
                if (notify(rule, hit)) {
                    notified.add(rule.id)
                    changed = true
                }
            }
        }
        if (changed) prefs.alertNotifiedIds = notified.joinToString(",")
        return Result.success()
    }

    private fun notify(rule: PriceAlertRule, hit: AlertHit): Boolean {
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            applicationContext,
            rule.id.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val direction = if (rule.above) "이상" else "이하"
        val notification = NotificationCompat.Builder(applicationContext, NongGaOnApp.ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_nav_chart)
            .setContentTitle("${rule.itemName} ${hit.gradeName} ${formatPrice(rule.targetPrice)}원 $direction 도달")
            .setContentText("현재 ${formatPrice(hit.currentPrice)}원 · ${hit.unitName} 기준 · ${hit.corpLabel}")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "${rule.marketName} ${rule.itemName} ${hit.gradeName} 현재 ${formatPrice(hit.currentPrice)}원 " +
                        "(${hit.unitName} 기준 · ${hit.corpLabel}). 목표가 ${formatPrice(rule.targetPrice)}원 $direction.",
                ),
            )
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        return try {
            NotificationManagerCompat.from(applicationContext).notify(rule.id.hashCode(), notification)
            true
        } catch (e: SecurityException) {
            false
        }
    }
}
