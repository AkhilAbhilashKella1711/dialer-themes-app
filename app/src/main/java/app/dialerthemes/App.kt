package app.dialerthemes

import android.app.Application
import app.dialerthemes.data.Prefs
import app.dialerthemes.system.Notifier

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        Notifier.createChannels(this)
    }
}
