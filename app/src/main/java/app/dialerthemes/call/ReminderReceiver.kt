package app.dialerthemes.call

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.dialerthemes.system.Notifier

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val name = intent.getStringExtra(EXTRA_NAME) ?: "your caller"
        val number = intent.getStringExtra(EXTRA_NUMBER)
        Notifier.callBackReminder(context, name, number)
    }

    companion object {
        const val EXTRA_NAME = "name"
        const val EXTRA_NUMBER = "number"
    }
}
