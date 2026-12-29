package io.github.jarczakpawel.fluidu1;

import android.annotation.TargetApi;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

final class Panel extends FrameLayout {
    interface Choice {
        void picked(int index);
    }

    static final int BACK = 0xff1a2025, CARD = 0xff283138, TEXT = 0xffeef3f6, SOFT = 0xffa3b1ba, ACCENT = 0xffff9d3b,
            DARK = 0xff14181b;

    private final MainActivity activity;
    private final Options options;
    private final Link link;
    private final Handler handler = new Handler();
    private final LinearLayout body;
    private final ScrollView scroll;
    private TextView battery, storage;
    private boolean inside;
    private long sampled;
    private int smooth, kept;

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            info();
            handler.postDelayed(this, 1000);
        }
    };

    Panel(MainActivity activity, Options options, Link link) {
        super(activity);
        this.activity = activity;
        this.options = options;
        this.link = link;
        setBackgroundColor(0xb0000000);
        setVisibility(View.GONE);
        scroll = new ScrollView(activity);
        scroll.setBackgroundColor(BACK);
        scroll.setFillViewport(true);
        body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        int space = dp(20);
        body.setPadding(space, dp(12), space, space);
        scroll.addView(body);
        addView(scroll);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onMeasure(int width, int height) {
        int most = dp(560), all = MeasureSpec.getSize(width);
        LayoutParams params = (LayoutParams) scroll.getLayoutParams();
        params.width = Math.min(most, all);
        params.height = LayoutParams.MATCH_PARENT;
        params.gravity = Gravity.CENTER_HORIZONTAL;
        super.onMeasure(width, height);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            close();
        }
        return true;
    }

    boolean open() {
        return getVisibility() == View.VISIBLE;
    }

    boolean back() {
        if (!open() || !inside) {
            return false;
        }
        rebuild();
        return true;
    }

    private void enter(String name) {
        if (!inside) {
            kept = scroll.getScrollY();
        }
        inside = true;
        battery = null;
        body.removeAllViews();
        header(name);
        scroll.scrollTo(0, 0);
    }

    private void languages() {
        enter(text(R.string.language));
        String now = options.language();
        TextView device = button(text(R.string.language_device), now.length() == 0);
        speaks(device, "");
        row(device);
        for (int i = 0; i < Words.CODES.length; i += 2) {
            LinearLayout pair = new LinearLayout(getContext());
            for (int k = i; k < i + 2; k++) {
                TextView view = button(Words.NAMES[k], Words.CODES[k].equals(now));
                speaks(view, Words.CODES[k]);
                if (k > i) {
                    pair.addView(new View(getContext()), new LinearLayout.LayoutParams(dp(8), 1));
                }
                pair.addView(view, new LinearLayout.LayoutParams(0, dp(48), 1));
            }
            row(pair);
        }
    }

    private void speaks(View view, final String code) {
        view.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View clicked) {
                activity.speak(code);
            }
        });
    }

    void browse(final File at) {
        enter(at.equals(Places.memory()) ? text(R.string.storage_internal) : at.getName());
        body.addView(label(at.getPath(), 14, SOFT));
        List<File> folders = new ArrayList<File>();
        File[] files = at.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isDirectory() && !file.isHidden()) {
                    folders.add(file);
                }
            }
        }
        Collections.sort(folders);
        TextView use = button(text(R.string.storage_this), true);
        use.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                activity.shared(at.getPath());
            }
        });
        row(use);
        if (!at.equals(Places.memory()) && at.getParentFile() != null) {
            folder("\u2191  ..", at.getParentFile());
        }
        for (File file : folders) {
            folder(file.getName(), file);
        }
    }

    private void folder(String name, final File file) {
        TextView view = button(name, false);
        view.setGravity(Gravity.CENTER_VERTICAL);
        view.setPadding(dp(16), 0, dp(16), 0);
        view.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View clicked) {
                browse(file);
            }
        });
        row(view);
    }

    private void row(View view) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, dp(48));
        params.topMargin = dp(8);
        body.addView(view, params);
    }

    void toggle() {
        if (open()) {
            close();
        } else {
            scroll.scrollTo(0, 0);
            rebuild();
            setVisibility(View.VISIBLE);
            handler.post(refresh);
        }
    }

    void close() {
        inside = false;
        handler.removeCallbacks(refresh);
        setVisibility(View.GONE);
    }

    void rebuild() {
        final int top = inside ? kept : scroll.getScrollY();
        inside = false;
        Words.turn(this);
        body.removeAllViews();
        header(text(R.string.app_name));
        if (link.update.ready()) {
            TextView update = button(text(R.string.update_now) + "  \u00b7  " + link.update.name(), true);
            update.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View view) {
                    activity.updateNow();
                }
            });
            row(update);
        }
        section(R.string.section_screen);
        choice(R.string.rotation, new int[]{R.string.automatic, R.string.landscape, R.string.portrait},
                options.rotation(), new Choice() {
                    @Override
                    public void picked(int index) {
                        options.set("rotation", index);
                        activity.changed();
                    }
                });
        light();
        final int[] minutes = {Options.WITH_PRINTER, 2, 5, 15, Options.NEVER};
        int current = 0;
        String[] names = new String[minutes.length];
        for (int i = 0; i < minutes.length; i++) {
            names[i] = minutes[i] == Options.WITH_PRINTER ? text(R.string.with_printer)
                    : minutes[i] == Options.NEVER ? text(R.string.never) : minutes[i] + " min";
            current = minutes[i] == options.timeout() ? i : current;
        }
        choice(text(R.string.timeout), names, current, new Choice() {
            @Override
            public void picked(int index) {
                options.set("timeout", minutes[index]);
                activity.changed();
            }
        });
        choice(R.string.when_off, new int[]{R.string.fully_off, R.string.touch_wakes}, options.touchWakes() ? 1 : 0,
                new Choice() {
                    @Override
                    public void picked(int index) {
                        activity.savePower(index == 0);
                        activity.changed();
                        rebuild();
                    }
                });
        note(text(options.touchWakes() ? R.string.touch_wakes_note : R.string.fully_off_note));
        note(text(R.string.printer_off_note));
        if (Radio.possible(getContext())) {
            choice(R.string.wifi_asleep, new int[]{R.string.off, R.string.on}, options.wifi() ? 1 : 0, new Choice() {
                @Override
                public void picked(int index) {
                    options.set("wifi", index == 1);
                }
            });
        }
        if (!activity.maySet()) {
            note(text(R.string.allow_note));
            TextView allow = button(text(R.string.allow), false);
            allow.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View view) {
                    activity.askSettings();
                }
            });
            row(allow);
        }
        section(R.string.section_storage);
        String place = options.storage();
        final boolean card = Places.card(activity) != null || place.startsWith("content:");
        boolean whole = place.equals(Places.memory().getPath()), sd = place.length() > 0
                && Places.title(activity, place).equals(text(R.string.storage_card));
        int[] places = card ? new int[]{R.string.off, R.string.storage_internal, R.string.storage_card,
                R.string.storage_choose} : new int[]{R.string.off, R.string.storage_internal, R.string.storage_choose};
        choice(0, places, place.length() == 0 ? 0 : whole ? 1 : sd ? 2 : places.length - 1, new Choice() {
            @Override
            public void picked(int index) {
                activity.share(card || index < 2 ? index : 3);
            }
        });
        storage = note("");
        section(R.string.section_sound);
        choice(R.string.speaker, new int[]{R.string.off, R.string.on}, options.speaker() ? 1 : 0, new Choice() {
            @Override
            public void picked(int index) {
                options.set("speaker", index == 1);
                activity.changed();
            }
        });
        choice(R.string.microphone, new int[]{R.string.off, R.string.on}, options.microphone() ? 1 : 0, new Choice() {
            @Override
            public void picked(int index) {
                activity.listen(index == 1);
            }
        });
        final int[] cameras = Lens.sides();
        if (cameras.length > 1) {
            int[] labels = new int[cameras.length];
            int chosen = 0;
            for (int i = 0; i < cameras.length; i++) {
                labels[i] = cameras[i] == 0 ? R.string.off : cameras[i] == Lens.BACK ? R.string.camera_back
                        : R.string.camera_front;
                chosen = cameras[i] == options.camera() ? i : chosen;
            }
            section(R.string.camera);
            choice(0, labels, chosen, new Choice() {
                @Override
                public void picked(int index) {
                    activity.film(cameras[index]);
                }
            });
        }
        String title = text(R.string.language), language = options.language();
        section(title.equals("Language") ? title : title + "  \u00b7  Language");
        TextView spoken = button(language.length() == 0 ? text(R.string.language_device) : Words.name(language), false);
        spoken.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                languages();
            }
        });
        row(spoken);
        section(R.string.section_battery);
        battery = note("");
        String nap = Nap.text(getContext());
        if (nap.length() > 0) {
            note(nap);
        }
        TextView exit = button(text(R.string.exit), false);
        exit.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                activity.finish();
            }
        });
        row(exit);
        info();
        scroll.post(new Runnable() {
            @Override
            public void run() {
                scroll.scrollTo(0, top);
            }
        });
    }

    private String text(int id) {
        return Words.text(getContext(), id);
    }

    private TextView label(String text, int size, int color) {
        TextView view = new TextView(getContext());
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private void header(String name) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(label(name, 24, TEXT), new LinearLayout.LayoutParams(0, -2, 1));
        TextView close = label("\u2715", 24, SOFT);
        close.setGravity(Gravity.CENTER);
        close.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                if (!back()) {
                    close();
                }
            }
        });
        row.addView(close, new LinearLayout.LayoutParams(dp(56), dp(56)));
        body.addView(row);
    }

    private void section(int name) {
        section(text(name));
    }

    private void section(String name) {
        TextView view = label(name, 15, ACCENT);
        view.setPadding(0, dp(18), 0, dp(2));
        body.addView(view);
    }

    private TextView note(String text) {
        TextView view = label(text, 14, SOFT);
        view.setPadding(0, dp(8), 0, 0);
        body.addView(view);
        return view;
    }

    private static GradientDrawable shape(int color, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(radius);
        return shape;
    }

    @SuppressWarnings("deprecation")
    private TextView button(String text, boolean on) {
        TextView view = label(text, 16, on ? DARK : TEXT);
        view.setGravity(Gravity.CENTER);
        view.setBackgroundDrawable(shape(on ? ACCENT : CARD, dp(10)));
        view.setPadding(dp(6), 0, dp(6), 0);
        view.setMaxLines(2);
        return view;
    }

    private void choice(int title, int[] names, int current, Choice choice) {
        String[] texts = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            texts[i] = text(names[i]);
        }
        choice(title == 0 ? null : text(title), texts, current, choice);
    }

    @SuppressWarnings("deprecation")
    private void choice(String title, String[] names, int current, final Choice choice) {
        if (title != null) {
            TextView view = label(title, 17, TEXT);
            view.setPadding(0, dp(12), 0, dp(6));
            body.addView(view);
        } else {
            body.addView(new View(getContext()), new LinearLayout.LayoutParams(1, dp(8)));
        }
        final LinearLayout row = new LinearLayout(getContext());
        row.setBaselineAligned(false);
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            TextView item = button(names[i], i == current);
            item.setTextSize(names.length > 3 ? 14 : 16);
            item.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View view) {
                    for (int k = 0; k < row.getChildCount(); k++) {
                        TextView other = (TextView) row.getChildAt(k);
                        other.setBackgroundDrawable(shape(k == index ? ACCENT : CARD, dp(10)));
                        other.setTextColor(k == index ? DARK : TEXT);
                    }
                    choice.picked(index);
                }
            });
            row.addView(item, beside(i == 0 ? 0 : dp(8)));
        }
        body.addView(row);
    }

    private LinearLayout.LayoutParams beside(int space) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(48), 1);
        if (Build.VERSION.SDK_INT >= 17) {
            start(params, space);
        } else {
            params.leftMargin = space;
        }
        return params;
    }

    @TargetApi(17)
    private static void start(LinearLayout.LayoutParams params, int space) {
        params.setMarginStart(space);
    }

    private void light() {
        TextView title = label(text(R.string.brightness), 17, TEXT);
        title.setPadding(0, dp(12), 0, dp(6));
        body.addView(title);
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER_VERTICAL);
        final TextView system = button(text(R.string.system), options.brightness() < 0);
        Slider bar = new Slider(getContext(), options.brightness() < 0 ? 60 : options.brightness(),
                new Slider.Listener() {
                    @Override
                    public void moved(int percent) {
                        paint(system, false);
                        options.set("brightness", percent);
                        activity.brightness();
                    }
                });
        system.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View view) {
                paint(system, true);
                options.set("brightness", -1);
                activity.brightness();
            }
        });
        row.addView(system, new LinearLayout.LayoutParams(dp(130), dp(48)));
        row.addView(bar, beside(dp(8)));
        body.addView(row);
    }

    @SuppressWarnings("deprecation")
    private void paint(TextView view, boolean on) {
        view.setBackgroundDrawable(shape(on ? ACCENT : CARD, dp(10)));
        view.setTextColor(on ? DARK : TEXT);
    }

    private void info() {
        if (battery == null) {
            return;
        }
        Battery b = link.battery;
        b.refresh();
        long now = SystemClock.elapsedRealtime();
        smooth = now - sampled > 5000 ? b.current : Math.round(smooth * .6f + b.current * .4f);
        sampled = now;
        Locale locale = Words.locale(getContext());
        StringBuilder line = new StringBuilder();
        line.append(b.level).append(" %");
        if (b.known) {
            line.append(String.format(locale, "   %+d mA   %+.1f W", smooth, smooth * b.voltage / 1e6));
        }
        line.append(String.format(locale, "   %.2f V   %.0f \u00b0C", b.voltage / 1000f, b.temperature / 10f));
        line.append('\n').append(text(!b.known ? b.charging() ? R.string.charging : R.string.discharging
                : smooth > 15 ? R.string.charging : smooth < -15 ? R.string.discharging : R.string.holding));
        battery.setText(line);
        String place = options.storage();
        if (place.length() == 0) {
            storage.setText(text(R.string.storage_note));
        } else {
            String title = Places.title(getContext(), place);
            storage.setText(title + (link.files.active() ? "   " + text(R.string.storage_visible) : ""));
        }
    }
}
