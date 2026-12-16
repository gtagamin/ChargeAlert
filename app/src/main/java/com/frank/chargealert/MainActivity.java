package com.frank.chargealert;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.Switch;
import android.widget.TextView;
import java.util.Locale;

public class MainActivity extends Activity {
    private SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView bigCurrent, stateText, voltage, watts, level, temp, source, raw;

    private final Runnable refresh = new Runnable() {
        @Override public void run() { render(); handler.postDelayed(this, 1000); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences(Battery.PREFS, MODE_PRIVATE);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);

        bigCurrent = findViewById(R.id.bigCurrent);
        stateText = findViewById(R.id.stateText);
        voltage = findViewById(R.id.voltage);
        watts = findViewById(R.id.watts);
        level = findViewById(R.id.level);
        temp = findViewById(R.id.temp);
        source = findViewById(R.id.source);
        raw = findViewById(R.id.raw);

        Switch enable = findViewById(R.id.enable);
        enable.setChecked(prefs.getBoolean(Battery.KEY_ENABLED, true));
        if (enable.isChecked()) { ChargeService.start(this); askBatteryExemption(); }
        enable.setOnCheckedChangeListener((v, on) -> {
            prefs.edit().putBoolean(Battery.KEY_ENABLED, on).apply();
            if (on) { ChargeService.start(this); askBatteryExemption(); }
            else stopService(new Intent(this, ChargeService.class));
        });

        bindSwitch(R.id.vibConnect, Battery.KEY_VIB_CONNECT, true, (v, on) -> { if (on) ChargeService.vibrate(this, true); });
        bindSwitch(R.id.vibDisconnect, Battery.KEY_VIB_DISCONNECT, true, (v, on) -> { if (on) ChargeService.vibrate(this, false); });
        bindSwitch(R.id.invert, Battery.KEY_INVERT, false, (v, on) -> render());

        findViewById(R.id.testButton).setOnClickListener(v -> ChargeService.alert(this, true, Battery.read(this)));
        findViewById(R.id.batteryButton).setOnClickListener(v -> askBatteryExemption());
        findViewById(R.id.notifButton).setOnClickListener(v -> openNotificationSettings());
    }

    @Override protected void onResume() {
        super.onResume();
        handler.post(refresh);
        renderBatteryCard();
    }

    @Override protected void onPause() {
        handler.removeCallbacks(refresh);
        super.onPause();
    }

    private void render() {
        Battery b = Battery.read(this);
        bigCurrent.setText(b.currentMa + " mA");
        bigCurrent.setTextColor(b.charging ? 0xFF3DDC84 : 0xFFE5E9F0);
        stateText.setText(b.charging ? "⚡ চার্জ হচ্ছে" : "চার্জার লাগানো নেই");
        voltage.setText(String.format(Locale.US, "%.2f V", b.voltageMv / 1000f));
        watts.setText(String.format(Locale.US, "%.1f W", b.watts()));
        level.setText(b.level + "%");
        temp.setText(String.format(Locale.US, "%.1f°C", b.tempC));
        source.setText("সোর্স: " + b.plugName());
        raw.setText(b.currentMa >= 0 ? "কারেন্ট ব্যাটারিতে ঢুকছে (+)" : "কারেন্ট ব্যাটারি থেকে খরচ হচ্ছে (−)");
    }

    private void bindSwitch(int id, String key, boolean def, CompoundButton.OnCheckedChangeListener extra) {
        Switch s = findViewById(id);
        s.setChecked(prefs.getBoolean(key, def));
        s.setOnCheckedChangeListener((v, on) -> {
            prefs.edit().putBoolean(key, on).apply();
            extra.onCheckedChanged(v, on);
        });
    }

    private boolean batteryIgnored() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        return pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private void askBatteryExemption() {
        if (batteryIgnored()) return;
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Exception e) {
            try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); }
            catch (Exception ignored) { }
        }
    }

    private void openNotificationSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS);
            i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            i.putExtra(Settings.EXTRA_CHANNEL_ID, ChargeService.CH_ALERT);
            startActivity(i);
        } catch (Exception e) {
            Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(i);
        }
    }

    private void renderBatteryCard() {
        TextView status = findViewById(R.id.batteryStatus);
        View button = findViewById(R.id.batteryButton);
        if (batteryIgnored()) {
            status.setText("✓ ব্যাটারি অপটিমাইজেশন বন্ধ — অ্যাপ ব্যাকগ্রাউন্ডে চালু থাকবে");
            button.setVisibility(View.GONE);
        } else {
            status.setText("এটা চালু থাকলে ফোন অ্যাপটা ব্যাকগ্রাউন্ডে বন্ধ করে দিতে পারে, তখন নোটিফিকেশন আসবে না");
            button.setVisibility(View.VISIBLE);
        }
    }
}
