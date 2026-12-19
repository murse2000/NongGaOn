package com.nonggaon.app.di

import android.content.Context
import androidx.room.Room
import com.nonggaon.app.data.local.AppPreferences
import com.nonggaon.app.data.local.PriceDatabase
import com.nonggaon.app.data.remote.NongGaonApi
import com.nonggaon.app.data.repository.PriceRepository
import com.nonggaon.app.update.AppUpdater
import com.nonggaon.app.update.UpdateCoordinator

/** 수동 DI 컨테이너 (Application 스코프 단일 인스턴스) */
class AppContainer(context: Context) {

    private val appContext = context.applicationContext

    val preferences: AppPreferences = AppPreferences(appContext)

    val api: NongGaonApi = NongGaonApi(preferences)

    private val database: PriceDatabase = Room.databaseBuilder(
        appContext,
        PriceDatabase::class.java,
        "nonggaon_prices.db",
    ).fallbackToDestructiveMigration().build()

    val repository: PriceRepository = PriceRepository(api, database.pricePointDao(), preferences)

    val updater: AppUpdater = AppUpdater(appContext, preferences, api)

    val updateCoordinator: UpdateCoordinator = UpdateCoordinator(updater, preferences)
}
