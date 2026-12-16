package com.frank.chargealert;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;

public class ChargeService extends Service {
    static final String CH_LIVE = "live";
    static final String CH_ALERT = "charge_alert_v1";
    static final int ID_LIVE = 1, ID_ALERT = 2;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private PowerManager.WakeLock wakeLock;
    private Boolean wasCharging = null;
    private int chargingVotes = 0, notChargingVotes = 0;

    private final BroadcastReceiver powerReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { tick(true); }
    };

    private final Runnable loop = new Runnable() {
        @Override public void run() {
            tick(false);
            handler.postDelayed(this, 2000);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences(Battery.PREFS, MODE_PRIVATE);
        createChannels(this);
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_POWER_CONNECTED);
        f.addAction(Intent.ACTION_POWER_DISCONNECTED);
        f.addAction(Intent.ACTION_BATTERY_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(powerReceiver, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(powerReceiver, f);

        // Keep checking every 2 s even with the screen off.
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ChargeAlert::watch");
        wakeLock.acquire();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        Notification n = liveNotification(Battery.read(this));
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID_LIVE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(ID_LIVE, n);
        handler.removeCallbacks(loop);
        handler.post(loop);
        return START_STICKY;
    }

    private void tick(boolean fromBroadcast) {
        Battery b = Battery.read(this);
        // Require 2 readings in a row before changing state, so a brief blip doesn't alert.
        if (b.charging) { chargingVotes++; notChargingVotes = 0; }
        else { notChargingVotes++; chargingVotes = 0; }
        boolean nowCharging = wasCharging == null ? b.charging
                : (b.charging && (chargingVotes >= 2 || (fromBroadcast && b.plugged != 0))) ? true
                : (!b.charging && (notChargingVotes >= 2 || (fromBroadcast && b.plugged == 0 && b.currentMa <= 80))) ? false
                : wasCharging;

        if (wasCharging != null && nowCharging != wasCharging) {
            alert(this, nowCharging, b);
        }
        wasCharging = nowCharging;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.notify(ID_LIVE, liveNotification(b));
    }

    private Notification liveNotification(Battery b) {
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH_LIVE) : new Notification.Builder(this);
        boolean ch = wasCharging != null ? wasCharging : b.charging;
        return nb.setSmallIcon(android.R.drawable.ic_lock_idle_charging)
                .setContentTitle(ch ? "⚡ চার্জ হচ্ছে — " + b.currentMa + " mA" : "চার্জার লাগানো নেই")
                .setContentText(b.summary())
                .setContentIntent(openApp(this))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    static PendingIntent openApp(Context c) {
        return PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    static void createChannels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        NotificationChannel live = new NotificationChannel(CH_LIVE, "লাইভ চার্জিং তথ্য", NotificationManager.IMPORTANCE_LOW);
        live.setShowBadge(false);
        nm.createNotificationChannel(live);
        NotificationChannel alert = new NotificationChannel(CH_ALERT, "চার্জার লাগানো/খোলার এলার্ট", NotificationManager.IMPORTANCE_HIGH);
        alert.enableVibration(true);
        alert.setVibrationPattern(new long[]{0, 700, 250, 700, 250, 700});
        alert.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        alert.setBypassDnd(true);
        nm.createNotificationChannel(alert);
    }

    /** Heads-up notification + strong vibration. */
    static void alert(Context c, boolean connected, Battery b) {
        SharedPreferences p = c.getSharedPreferences(Battery.PREFS, MODE_PRIVATE);
        createChannels(c);
        Notification.Builder nb = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, CH_ALERT) : new Notification.Builder(c);
        nb.setSmallIcon(android.R.drawable.ic_lock_idle_charging)
                .setContentTitle(connected ? "⚡ চার্জিং শুরু হয়েছে" : "🔌 চার্জার খুলে ফেলা হয়েছে")
                .setContentText(connected ? b.currentMa + " mA • " + String.format(java.util.Locale.US, "%.1f W", b.watts()) + " • " + b.level + "%"
                        : "ব্যাটারি " + b.level + "%")
                .setContentIntent(openApp(c))
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_ALARM)
                .setVisibility(Notification.VISIBILITY_PUBLIC);
        if (Build.VERSION.SDK_INT < 26) nb.setPriority(Notification.PRIORITY_MAX);
        c.getSystemService(NotificationManager.class).notify(ID_ALERT, nb.build());

        boolean vib = p.getBoolean(connected ? Battery.KEY_VIB_CONNECT : Battery.KEY_VIB_DISCONNECT, true);
        if (vib) vibrate(c, connected);
    }

    /** Connect: three long strong buzzes. Disconnect: two shorter buzzes. */
    @SuppressWarnings("deprecation")
    static void vibrate(Context c, boolean connected) {
        Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
        if (v == null || !v.hasVibrator()) return;
        long[] pattern = connected ? new long[]{0, 700, 250, 700, 250, 700} : new long[]{0, 400, 200, 400};
        if (Build.VERSION.SDK_INT >= 26) {
            int[] amps = new int[pattern.length];
            for (int i = 0; i < amps.length; i++) amps[i] = i % 2 == 1 ? 255 : 0; // maximum strength
            VibrationEffect effect = v.hasAmplitudeControl()
                    ? VibrationEffect.createWaveform(pattern, amps, -1)
                    : VibrationEffect.createWaveform(pattern, -1);
            AudioAttributes aa = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build();
            v.vibrate(effect, aa);
        } else {
            v.vibrate(pattern, -1);
        }
    }

    @Override public void onDestroy() {
        handler.removeCallbacks(loop);
        try { unregisterReceiver(powerReceiver); } catch (Exception ignored) { }
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }

    static void start(Context c) {
        Intent i = new Intent(c, ChargeService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
    }
}
