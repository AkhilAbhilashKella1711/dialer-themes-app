package app.dialerthemes.system

import android.content.Intent
import android.net.Uri
import android.provider.Settings

/** The GitHub build asks Android directly to stop battery saver from limiting the app. */
internal fun batteryIntent(pkg: String): Intent =
    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$pkg"))
