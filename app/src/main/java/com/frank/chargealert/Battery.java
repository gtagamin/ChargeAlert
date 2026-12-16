package com.frank.chargealert;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;

/** Reads battery numbers and decides whether the phone is really charging. */
public final class Battery {
    public static final String PREFS = "charge_prefs";
    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_VIB_CONNECT = "vib_connect";
    public static final String KEY_VIB_DISCONNECT = "vib_disconnect";
    public static final String KEY_INVERT = "invert_current";

    public int level;           // %
    public int voltageMv;       // mV
    public float tempC;         // °C
    public int currentMa;       // mA, positive = going into the battery
    public int plugged;         // 0 = system sees no charger
    public int status;          // BatteryManager.BATTERY_STATUS_*
    public boolean charging;    // our final decision

    private Battery() { }

    public static Battery read(Context ctx) {
        Battery b = new Battery();
        Intent i = ctx.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (i != null) {
            int lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            b.level = lvl >= 0 && scale > 0 ? Math.round(lvl * 100f / scale) : -1;
            b.voltageMv = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            if (b.voltageMv > 0 && b.voltageMv < 100) b.voltageMv *= 1000; // some phones report volts
            b.tempC = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f;
            b.plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            b.status = i.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
        }
        BatteryManager bm = (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
        long raw = bm.getLongProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        if (raw == Long.MIN_VALUE) raw = 0;
        // Most phones report microamps; some report milliamps.
        long ma = Math.abs(raw) > 20000 ? raw / 1000 : raw;
        SharedPreferences p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (p.getBoolean(KEY_INVERT, false)) ma = -ma;
        b.currentMa = (int) ma;

        boolean sysCharging = b.plugged != 0
                || b.status == BatteryManager.BATTERY_STATUS_CHARGING
                || b.status == BatteryManager.BATTERY_STATUS_FULL;
        // Backup check for phones whose charger detection is broken:
        // a clear current flowing INTO the battery means a charger is connected.
        boolean currentCharging = b.currentMa > 80;
        b.charging = sysCharging || currentCharging;
        return b;
    }

    public float watts() { return voltageMv / 1000f * Math.abs(currentMa) / 1000f; }

    public String plugName() {
        switch (plugged) {
            case BatteryManager.BATTERY_PLUGGED_AC: return "AC চার্জার";
            case BatteryManager.BATTERY_PLUGGED_USB: return "USB";
            case BatteryManager.BATTERY_PLUGGED_WIRELESS: return "ওয়্যারলেস";
            default: return charging ? "কারেন্ট দেখে ধরা হয়েছে" : "নেই";
        }
    }

    public String summary() {
        return String.format(java.util.Locale.US, "%d mA • %.2f V • %.1f W • %d%% • %.1f°C",
                currentMa, voltageMv / 1000f, watts(), level, tempC);
    }
}
