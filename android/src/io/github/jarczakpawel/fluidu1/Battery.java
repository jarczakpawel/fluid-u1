package io.github.jarczakpawel.fluidu1;

import android.annotation.TargetApi;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;

import java.io.FileInputStream;
import java.io.IOException;

final class Battery extends BroadcastReceiver {
    private static final String ROOT = "/sys/class/power_supply/";
    private static final String GAUGE = "/sys/devices/platform/battery_meter/FG_Current";
    private static final String[] FILES = {"battery/current_now", "bms/current_now", "battery/batt_current",
            "battery/BatteryAverageCurrent", "battery/BatteryCurrent", "max170xx_battery/current_now",
            "ds2784-battery/getcurrent", "bq27520/current_now", "battery/batt_current_now"};
    private final Context context;
    private final Link link;
    private boolean registered;
    private String file;
    private boolean micro, inverted;
    int level = -1, voltage, temperature, current, status, plugged;
    boolean known;

    Battery(Context context, Link link) {
        this.context = context;
        this.link = link;
    }

    void start() {
        if (!registered) {
            registered = true;
            context.registerReceiver(this, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        }
    }

    void stop() {
        if (registered) {
            registered = false;
            context.unregisterReceiver(this);
        }
    }

    void refresh() {
        Intent now = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (now != null) {
            read(now);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        read(intent);
        byte[] b = Protocol.message(Protocol.FROM_STATUS, 0, 0, 8);
        b[8] = (byte) level;
        b[9] = (byte) (charging() ? 1 : 0);
        Protocol.put16(b, 10, temperature);
        Protocol.put16(b, 12, known ? current : -32768);
        Protocol.put16(b, 14, voltage);
        link.send(b);
    }

    boolean charging() {
        return status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
    }

    private void read(Intent intent) {
        int scale = Math.max(1, intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
        level = Math.max(0, Math.min(100, intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / scale));
        voltage = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
        if (voltage > 0 && voltage < 20) {
            voltage *= 1000;
        }
        temperature = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
        status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
        plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        measure();
    }

    private void measure() {
        long value = GAUGE.equals(file) ? 0 : Build.VERSION.SDK_INT >= 21 ? property() : 0;
        if (value == 0) {
            value = fromFile();
        }
        known = value != 0 || file != null;
        micro |= Math.abs(value) > 20000;
        value = GAUGE.equals(file) ? value / 10 : micro ? value / 1000 : value;
        if (plugged == 0 && value != 0) {
            inverted = value > 0;
        }
        current = (int) (inverted ? -value : value);
    }

    @TargetApi(21)
    private long property() {
        BatteryManager manager = (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);
        int value = manager == null ? 0 : manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        return value == Integer.MIN_VALUE ? 0 : value;
    }

    private long fromFile() {
        if (file != null) {
            return number(file);
        }
        if (number(GAUGE) != 0) {
            file = GAUGE;
            return number(GAUGE);
        }
        for (String name : FILES) {
            long value = number(ROOT + name);
            if (value != 0) {
                file = ROOT + name;
                return value;
            }
        }
        return 0;
    }

    private static long number(String path) {
        try {
            FileInputStream in = new FileInputStream(path);
            try {
                byte[] b = new byte[32];
                int n = in.read(b);
                return n > 0 ? Long.parseLong(new String(b, 0, n, "US-ASCII").trim()) : 0;
            } finally {
                in.close();
            }
        } catch (IOException e) {
            return 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
