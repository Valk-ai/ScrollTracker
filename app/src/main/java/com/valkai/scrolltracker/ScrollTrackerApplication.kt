package com.valkai.scrolltracker

import android.app.Application
import com.valkai.scrolltracker.di.AppContainer

class ScrollTrackerApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
