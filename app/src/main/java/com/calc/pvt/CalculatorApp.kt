package com.calc.pvt

import android.app.Application
import android.content.ComponentCallbacks2
import com.calc.pvt.core.PreferencesStore
import com.calc.pvt.security.ReleaseIntegrityGuard
import com.calc.pvt.ui.NeuDrawable

/**
 * Application entry point initializing shared singletons and releasing cached UI bitmaps under memory pressure.
 */
class CalculatorApp : Application() {

    override fun onCreate() {
        super.onCreate()
        ReleaseIntegrityGuard.enforceIfRelease(this)
        PreferencesStore.init(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            NeuDrawable.clearCache()
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        NeuDrawable.clearCache()
    }
}
