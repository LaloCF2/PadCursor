package com.lalocf.padcursor

import android.app.Application
import com.lalocf.padcursor.core.Prefs
import com.lalocf.padcursor.core.Report

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this); com.lalocf.padcursor.core.Profiles.init(this); com.lalocf.padcursor.core.PerPad.init(this); com.lalocf.padcursor.core.Stats.init(this); com.lalocf.padcursor.core.Songs.init(this); com.lalocf.padcursor.core.Sounds.init(this); com.lalocf.padcursor.core.Memories.init(this)
        Report.installCrashHandler(this)
        com.lalocf.padcursor.motor.Motor.init(this); com.lalocf.padcursor.gl.PadGl.init(this); com.lalocf.padcursor.gl.StickerArt.init(this)
        com.lalocf.padcursor.service.XboxLight.init(this)
    }
}
