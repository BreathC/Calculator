package com.calc.pvt

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.calc.pvt.core.PreferencesStore
import com.calc.pvt.core.UiUtils
import com.calc.pvt.databinding.ActivityMainBinding

/**
 * Minimal entry Activity displaying the Deep Obsidian-Charcoal (#0F1012) canvas.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        UiUtils.configureObsidianSystemBars(this)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        UiUtils.applySystemBarInsets(binding.rootCanvas)
        UiUtils.applyKeepScreenOn(this, PreferencesStore.getInstance(this).keepScreenOn)
    }

    override fun onResume() {
        super.onResume()
        UiUtils.applyKeepScreenOn(this, PreferencesStore.getInstance(this).keepScreenOn)
    }
}
