package app.dialerthemes.system

import android.content.Intent
import android.provider.Settings

/** Play does not allow this app to ask directly, so the Play build opens Android's battery list instead. */
@Suppress("UNUSED_PARAMETER")
internal fun batteryIntent(pkg: String): Intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
