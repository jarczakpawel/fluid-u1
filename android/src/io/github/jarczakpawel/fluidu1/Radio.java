package io.github.jarczakpawel.fluidu1;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.PowerManager;

public final class Radio extends BroadcastReceiver {
    static boolean possible(Context context) {
        return Build.VERSION.SDK_INT < 29 && context.getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI);
    }

    @SuppressWarnings("deprecation")
    static void rest(Context context) {
        Options options = new Options(context);
        if (options.wifi() || !possible(context)) {
            return;
        }
        WifiManager wifi = manager(context);
        int state = wifi == null ? WifiManager.WIFI_STATE_UNKNOWN : wifi.getWifiState();
        if (state != WifiManager.WIFI_STATE_ENABLED && state != WifiManager.WIFI_STATE_ENABLING) {
            return;
        }
        ((PowerManager) context.getSystemService(Context.POWER_SERVICE))
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FluidU1:rest").acquire(5000);
        options.set("wifi_rests", true);
        if (!wifi.setWifiEnabled(false)) {
            options.set("wifi_rests", false);
        }
    }

    @SuppressWarnings("deprecation")
    static void back(Context context) {
        Options options = new Options(context);
        if (options.wifiRests()) {
            options.set("wifi_rests", false);
            WifiManager wifi = manager(context);
            if (wifi != null) {
                wifi.setWifiEnabled(true);
            }
        }
    }

    private static WifiManager manager(Context context) {
        return (WifiManager) context.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        back(context);
    }
}
