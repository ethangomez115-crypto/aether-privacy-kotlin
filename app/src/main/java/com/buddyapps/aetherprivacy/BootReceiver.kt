package com.buddyapps.aetherprivacy

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Settings

/** Restores the shield after a reboot, but only if the user asked for it. */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }
        val prefs = Prefs(context)
        if (!prefs.resumeOnBoot) return
        if (!Settings.canDrawOverlays(context)) return
        try {
            ShieldService.start(context)
        } catch (_: Throwable) {
            // Android may refuse a camera-type foreground service from the background.
            // The user can start it again from the dashboard.
        }
    }
}
