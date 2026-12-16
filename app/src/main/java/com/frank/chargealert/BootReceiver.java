package com.frank.chargealert;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restarts the watcher after a reboot or an app update. */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (c.getSharedPreferences(Battery.PREFS, Context.MODE_PRIVATE).getBoolean(Battery.KEY_ENABLED, true)) {
            try { ChargeService.start(c); } catch (Exception ignored) { }
        }
    }
}
