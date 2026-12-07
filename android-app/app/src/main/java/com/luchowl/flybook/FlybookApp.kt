package com.luchowl.flybook

import android.app.Application
import com.luchowl.flybook.util.Online
import com.luchowl.flybook.util.Units

class FlybookApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Units.load(this)
        Online.load(this)
    }
}
