package com.nonggaon.app.alert

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/** 가격 알림 규칙 유무에 따라 주기 작업(15분)을 등록/해제한다. */
object PriceAlertScheduler {
    private const val UNIQUE_WORK = "price_alert_work"

    fun sync(context: Context, hasRules: Boolean) {
        val workManager = WorkManager.getInstance(context)
        if (!hasRules) {
            workManager.cancelUniqueWork(UNIQUE_WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<PriceAlertWorker>(15, TimeUnit.MINUTES)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()
        workManager.enqueueUniquePeriodicWork(UNIQUE_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}
