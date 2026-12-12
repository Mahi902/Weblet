package com.mahi902.weblet

import android.app.Application

class WebletApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Updater.schedule(this)
        scheduleWidgetUpdates(this)
    }
}
