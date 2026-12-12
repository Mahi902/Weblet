package com.mahi902.weblet

import android.app.Application
import com.google.android.material.color.DynamicColors

class WebletApp : Application() {
    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(this)
    }
}
