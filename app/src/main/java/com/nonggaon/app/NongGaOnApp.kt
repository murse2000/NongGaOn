package com.nonggaon.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.nonggaon.app.alert.PriceAlertScheduler
import com.nonggaon.app.di.AppContainer

class NongGaOnApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        createAlertChannel()
        PriceAlertScheduler.sync(this, container.preferences.alertRules.isNotEmpty())
    }

    private fun createAlertChannel() {
        val channel = NotificationChannel(
            ALERT_CHANNEL_ID,
            "가격 알림",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "관심 품목·등급 목표가 도달 알림"
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        const val ALERT_CHANNEL_ID = "price_alerts"
    }
}
