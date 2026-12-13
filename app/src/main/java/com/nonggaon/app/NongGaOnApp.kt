package com.nonggaon.app

import android.app.Application
import com.nonggaon.app.di.AppContainer

class NongGaOnApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
