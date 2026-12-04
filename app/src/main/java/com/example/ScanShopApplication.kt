package com.example

import android.app.Application
import com.example.worker.PriceCheckWorker
import com.example.worker.PriceDropNotifier

class ScanShopApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        PriceDropNotifier.ensureChannel(this)
        PriceCheckWorker.schedulePeriodicCheck(this)
    }
}
