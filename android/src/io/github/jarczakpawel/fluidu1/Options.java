package io.github.jarczakpawel.fluidu1;

import android.content.Context;
import android.content.SharedPreferences;

final class Options {
    static final int WITH_PRINTER = 0;
    static final int NEVER = -1;

    private final SharedPreferences store;

    Options(Context context) {
        store = context.getSharedPreferences("options", Context.MODE_PRIVATE);
    }

    int rotation() {
        return store.getInt("rotation", 0);
    }

    int timeout() {
        return store.getInt("timeout", WITH_PRINTER);
    }

    boolean touchWakes() {
        return store.getBoolean("touch_wakes", false);
    }

    int brightness() {
        return store.getInt("brightness", -1);
    }

    boolean speaker() {
        return store.getBoolean("speaker", true);
    }

    boolean microphone() {
        return store.getBoolean("microphone", false);
    }

    String storage() {
        return store.getString("storage", "");
    }

    String language() {
        return store.getString("language", "");
    }

    boolean wifi() {
        return store.getBoolean("wifi", false);
    }

    boolean wifiRests() {
        return store.getBoolean("wifi_rests", false);
    }

    String nap() {
        return store.getString("nap", "");
    }

    String slept() {
        return store.getString("slept", "");
    }

    int hints() {
        return store.getInt("hints", 0);
    }

    int systemTimeout() {
        return store.getInt("system_timeout", 0);
    }

    void set(String name, int value) {
        store.edit().putInt(name, value).commit();
    }

    void set(String name, boolean value) {
        store.edit().putBoolean(name, value).commit();
    }

    void set(String name, String value) {
        store.edit().putString(name, value).commit();
    }
}
