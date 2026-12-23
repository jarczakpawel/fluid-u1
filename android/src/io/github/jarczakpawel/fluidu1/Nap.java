package io.github.jarczakpawel.fluidu1;

import android.content.Context;
import android.os.SystemClock;

final class Nap {
    private static final int LEAST = 60000;
    private static final int FRESH = 600000;
    private static final int LONG = 600;

    private Nap() {
    }

    private static long boot() {
        return System.currentTimeMillis() - SystemClock.elapsedRealtime();
    }

    static void begin(Context context, Battery battery) {
        battery.refresh();
        new Options(context).set("nap", boot() + " " + SystemClock.elapsedRealtime() + " " + SystemClock.uptimeMillis()
                + " " + battery.level);
    }

    static void end(Context context, Battery battery) {
        Options options = new Options(context);
        long[] start = numbers(options.nap());
        if (start.length != 4) {
            return;
        }
        options.set("nap", "");
        long now = SystemClock.elapsedRealtime(), time = now - start[1], busy = SystemClock.uptimeMillis() - start[2];
        if (time < LEAST || busy < 0 || busy > time + 1000 || Math.abs(boot() - start[0]) > LEAST) {
            return;
        }
        battery.refresh();
        options.set("slept", time / 1000 + " " + Math.max(0, time - busy) / 1000 + " " + start[3] + " " + battery.level
                + " " + now);
    }

    static String report(Context context) {
        long[] nap = numbers(new Options(context).slept());
        long age = nap.length == 5 ? SystemClock.elapsedRealtime() - nap[4] : -1;
        return age < 0 || age > FRESH ? "" : nap[0] + " s, " + nap[1] + " s deep, battery " + nap[2] + " > " + nap[3]
                + " %";
    }

    static String text(Context context) {
        long[] nap = numbers(new Options(context).slept());
        if (nap.length != 5) {
            return "";
        }
        long minutes = nap[0] / 60, lost = nap[2] - nap[3];
        String time = minutes < 60 ? minutes + " min" : minutes / 60 + " h " + minutes % 60 + " min";
        return Words.text(context, R.string.slept) + ": " + time + ", " + (lost > 0 ? "\u2212" + lost : "0") + " %"
                + (nap[0] >= LONG && nap[1] * 2 < nap[0] ? "\n" + Words.text(context, R.string.kept_awake) : "");
    }

    private static long[] numbers(String text) {
        String[] parts = text.length() == 0 ? new String[0] : text.split(" ");
        long[] numbers = new long[parts.length];
        for (int i = 0; i < parts.length; i++) {
            numbers[i] = Long.parseLong(parts[i]);
        }
        return numbers;
    }
}
