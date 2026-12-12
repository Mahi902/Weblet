package com.mahi902.weblet

import android.app.Application

class WebletApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Symbols.init(this)
        Fonts.init(this)
        Updater.schedule(this)
        scheduleWidgetUpdates(this)
    }
}
