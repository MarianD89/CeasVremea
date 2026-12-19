package ro.ceasvremea.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Opens the clock when the tablet starts (if enabled in settings). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        if (!Prefs(context).startOnBoot) return
        runCatching {
            context.startActivity(
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
