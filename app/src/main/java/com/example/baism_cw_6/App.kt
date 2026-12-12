package com.example.baism_cw_6

import android.app.Application
import dev.lokksmith.SingletonLokksmithProvider
import dev.lokksmith.createLokksmith

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        SingletonLokksmithProvider.set(createLokksmith(this))
    }
}