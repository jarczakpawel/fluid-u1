package io.github.jarczakpawel.fluidu1;

import android.annotation.TargetApi;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.hardware.usb.UsbAccessory;
import android.hardware.usb.UsbManager;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.util.Locale;

public final class MainActivity extends Activity implements Link.Listener, Picture.Host, View.OnTouchListener {
    private static final String PERMISSION = "io.github.jarczakpawel.fluidu1.USB";
    private static final int OFFLINE_SCREEN_MS = 120000;
    private static final int LOST_SCREEN_MS = 10000;
    private static final int PAUSE_MS = 3000;
    private static final int COVERED_MS = 10000;
    private static final int RETURN_MS = 600;
    private static final int RETURNS = 2;
    private static final int WAITING_MS = 600000;
    private static final int PICTURE_MS = 1500;
    private static final int ANSWER_MS = 4500;

    private final Handler handler = new Handler();
    private Link link;
    private Touch touch;
    private Options options;
    private Picture picture;
    private GLSurfaceView view;
    private Panel panel;
    private Welcome welcome;
    private Notice notice;
    private PowerManager power;
    private PowerManager.WakeLock wakeLock;
    private Locale spoken;
    private boolean resumed, front = true, off, awake = true, swallow, starting, unplugged;
    private boolean printerOn = true, printerReady = true, updating;
    private int state, tries, returns, wantedStorage, wantedCamera;
    private long lost, paused, pressed, attached;

    private final Runnable idle = new Runnable() {
        @Override
        public void run() {
            sleep();
        }
    };
    private final Runnable refine = new Runnable() {
        @Override
        public void run() {
            view.queueEvent(new Runnable() {
                @Override
                public void run() {
                    picture.refine();
                }
            });
            view.requestRender();
        }
    };
    private final Runnable check = new Runnable() {
        @Override
        public void run() {
            if (live() && link.pictured < pressed) {
                link.refresh();
                handler.postDelayed(answer, ANSWER_MS);
            }
        }
    };
    private final Runnable answer = new Runnable() {
        @Override
        public void run() {
            if (live() && link.heard < pressed) {
                link.greet();
            }
        }
    };
    private final Runnable connect = new Runnable() {
        @Override
        public void run() {
            connect(null);
        }
    };
    private final Runnable comeBack = new Runnable() {
        @Override
        public void run() {
            if (resumed || state != Link.ONLINE || dark() || returns >= RETURNS || !justAttached()) {
                return;
            }
            returns++;
            getApplicationContext().startActivity(new Intent(MainActivity.this, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            handler.postDelayed(this, RETURN_MS);
        }
    };
    private final BroadcastReceiver events = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (UsbManager.ACTION_USB_ACCESSORY_DETACHED.equals(action)) {
                handler.removeCallbacks(connect);
            } else if (PERMISSION.equals(action)) {
                connect(null);
            } else if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                off = true;
                front |= resumed || SystemClock.elapsedRealtime() - paused < PAUSE_MS;
                awake = false;
                restoreTimeout();
                show();
                nap(true);
            } else if (Intent.ACTION_SCREEN_ON.equals(action) && power.isScreenOn()) {
                off = false;
                nap(false);
                wake(true);
            } else if (Intent.ACTION_POWER_CONNECTED.equals(action)) {
                unplugged = false;
                nap(false);
                powered();
            } else if (Intent.ACTION_POWER_DISCONNECTED.equals(action)) {
                unplugged = true;
                starting = false;
                show();
                nap(dark());
            }
        }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        Window window = getWindow();
        window.setFormat(PixelFormat.OPAQUE);
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD);
        if (Build.VERSION.SDK_INT >= 28) {
            cutout(window);
        }
        options = new Options(this);
        link = Link.get(this);
        touch = new Touch(link);
        power = (PowerManager) getSystemService(POWER_SERVICE);
        wakeLock = power.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP
                | PowerManager.ON_AFTER_RELEASE, "FluidU1:wake");
        wakeLock.setReferenceCounted(false);
        picture = new Picture(link, this);
        view = new GLSurfaceView(this);
        view.setEGLContextClientVersion(2);
        view.setEGLConfigChooser(picture);
        view.setPreserveEGLContextOnPause(true);
        view.setRenderer(picture);
        view.setRenderMode(GLSurfaceView.RENDERMODE_WHEN_DIRTY);
        view.setOnTouchListener(this);
        FrameLayout root = new FrameLayout(this);
        root.addView(view);
        welcome = new Welcome(this);
        root.addView(welcome);
        notice = new Notice(this, link.update);
        root.addView(notice, notice.place());
        panel = new Panel(this, options, link);
        root.addView(panel);
        setContentView(root);
        android.graphics.Point size = new android.graphics.Point();
        size(size);
        link.size(size.x, size.y);
        rotate();
        brightness();
        IntentFilter filter = new IntentFilter(UsbManager.ACTION_USB_ACCESSORY_DETACHED);
        filter.addAction(PERMISSION);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_POWER_CONNECTED);
        filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
        registerReceiver(events, filter);
        spoken = Words.locale(this);
        nap(false);
        link.battery.refresh();
        unplugged = link.battery.plugged == 0;
        restoreTimeout();
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        if (!link.update.loading()) {
            link.update.clean();
        }
        link.update.listen(new Runnable() {
            @Override
            public void run() {
                updated();
            }
        });
        link.listen(this);
        attached(getIntent());
        connect(getIntent());
    }

    @SuppressWarnings("deprecation")
    private void size(android.graphics.Point size) {
        if (Build.VERSION.SDK_INT >= 17) {
            realSize(size);
        } else {
            size.x = getWindowManager().getDefaultDisplay().getWidth();
            size.y = getWindowManager().getDefaultDisplay().getHeight();
        }
    }

    @TargetApi(17)
    private void realSize(android.graphics.Point size) {
        getWindowManager().getDefaultDisplay().getRealSize(size);
    }

    @TargetApi(28)
    private static void cutout(Window window) {
        WindowManager.LayoutParams params = window.getAttributes();
        params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        window.setAttributes(params);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        front = true;
        attached(intent);
        connect(intent);
        wake(false);
    }

    private void attached(Intent intent) {
        if (intent != null && UsbManager.ACTION_USB_ACCESSORY_ATTACHED.equals(intent.getAction())) {
            attached = SystemClock.elapsedRealtime();
            returns = 0;
        }
    }

    private boolean justAttached() {
        return attached > 0 && SystemClock.elapsedRealtime() - attached < COVERED_MS;
    }

    @Override
    public void startActivityForResult(Intent intent, int request, Bundle extras) {
        attached = 0;
        super.startActivityForResult(intent, request, extras);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = front = true;
        view.onResume();
        immersive();
        if (link.state() == Link.OFFLINE) {
            connect(null);
        }
        wake(false);
        show();
        if (panel.open()) {
            panel.rebuild();
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        paused = SystemClock.elapsedRealtime();
        front = dark();
        if (!front) {
            restoreTimeout();
        }
        show();
        view.onPause();
        super.onPause();
        returnSoon();
    }

    private void returnSoon() {
        handler.removeCallbacks(comeBack);
        if (!resumed && justAttached()) {
            handler.postDelayed(comeBack, RETURN_MS);
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        unregisterReceiver(events);
        link.listen(null);
        link.update.listen(null);
        restoreTimeout();
        if (isFinishing()) {
            link.close();
            LinkService.set(this, false);
        }
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration now) {
        super.onConfigurationChanged(now);
        link.lens.turned();
        if (!Words.locale(this).equals(spoken)) {
            translate();
        }
    }

    void speak(String language) {
        options.set("language", language);
        translate();
        if (state == Link.ONLINE) {
            LinkService.set(this, true);
        }
    }

    private void translate() {
        spoken = Words.locale(this);
        welcome.translate();
        show();
        if (panel.open()) {
            panel.rebuild();
        }
    }

    private void tell(int text) {
        android.widget.Toast.makeText(this, Words.text(this, text), android.widget.Toast.LENGTH_LONG).show();
    }

    @Override
    public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) {
            immersive();
        }
    }

    private void immersive() {
        if (Build.VERSION.SDK_INT >= 19) {
            hideBars();
        } else {
            view.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LOW_PROFILE);
        }
    }

    @TargetApi(19)
    private void hideBars() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    private void connect(Intent intent) {
        handler.removeCallbacks(connect);
        if (link.state() != Link.OFFLINE) {
            link.verify();
            return;
        }
        UsbManager manager = (UsbManager) getSystemService(USB_SERVICE);
        UsbAccessory accessory = intent == null ? null
                : (UsbAccessory) intent.getParcelableExtra(UsbManager.EXTRA_ACCESSORY);
        if (accessory == null && manager != null) {
            UsbAccessory[] list = manager.getAccessoryList();
            accessory = list == null || list.length == 0 ? null : list[0];
        }
        if (accessory == null) {
            tries = 0;
            return;
        }
        if (!manager.hasPermission(accessory)) {
            Intent answer = new Intent(PERMISSION).setPackage(getPackageName());
            manager.requestPermission(accessory, PendingIntent.getBroadcast(this, 0, answer,
                    Build.VERSION.SDK_INT >= 31 ? 0x02000000 : 0));
            return;
        }
        if (link.open(accessory)) {
            tries = 0;
        } else {
            handler.postDelayed(connect, tries++ < 20 ? 300 : 5000);
        }
    }

    @Override
    public void onLink(final int state) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                linked(state);
            }
        });
    }

    private void linked(int state) {
        boolean before = this.state == Link.ONLINE, failed = this.state == Link.WAITING;
        this.state = state;
        if (state == Link.ONLINE) {
            lost = 0;
            starting = false;
            LinkService.set(this, true);
            wake(false);
            link.wakePrinter();
            hint();
            returnSoon();
        } else if (before) {
            lost = SystemClock.elapsedRealtime();
            LinkService.set(this, false);
            handler.postDelayed(connect, 1500);
        } else if (failed && state == Link.OFFLINE) {
            handler.postDelayed(connect, 1500);
        }
        show();
        arm();
    }

    private void hint() {
        int shown = options.hints();
        if (shown < 3) {
            options.set("hints", shown + 1);
            tell(R.string.settings_hint);
        }
    }

    void settings() {
        if (!panel.open()) {
            panel.toggle();
        }
    }

    @Override
    public void onScreen(final boolean on, final boolean ready) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                boolean changed = printerOn != on;
                printerOn = on;
                printerReady = ready;
                if (on) {
                    wake(false);
                } else if (changed && options.timeout() == Options.WITH_PRINTER) {
                    sleep();
                }
                show();
            }
        });
    }

    @Override
    public void onFrame() {
        view.requestRender();
    }

    @Override
    public void onPictureReady() {
        handler.post(new Runnable() {
            @Override
            public void run() {
                show();
            }
        });
    }

    @Override
    public void refineLater() {
        handler.removeCallbacks(refine);
        handler.postDelayed(refine, 120);
    }

    private void show() {
        boolean online = state == Link.ONLINE;
        link.view(live());
        welcome.show(awake && !(online && printerReady), starting ? Link.WAITING : state, printerReady, maySet());
        notice.show(awake && online && printerReady && link.update.ready()
                && (updating || options.updateDue(link.update.code())));
    }

    private void updated() {
        if (link.update.complete()) {
            link.update.install(this);
        }
        show();
    }

    void updateNow() {
        updating = true;
        panel.close();
        link.update.start();
        show();
    }

    void updateLater() {
        updating = false;
        options.updateLater(link.update.code());
        show();
    }

    private boolean live() {
        return state == Link.ONLINE && resumed && awake;
    }

    private boolean dark() {
        return off || !power.isScreenOn();
    }

    private void nap(boolean on) {
        if (!on) {
            Nap.end(this, link.battery);
            Radio.back(this);
        } else if (unplugged && front) {
            Nap.begin(this, link.battery);
            Radio.rest(this);
        }
    }

    private void powered() {
        if (front && state == Link.OFFLINE && options.hints() > 0) {
            starting = true;
            wake(false);
            show();
        }
    }

    private void arm() {
        handler.removeCallbacks(idle);
        int minutes = options.timeout();
        if (state != Link.ONLINE) {
            long left = lost + LOST_SCREEN_MS - SystemClock.elapsedRealtime();
            handler.postDelayed(idle, !awake ? 0 : lost > 0 && left > 0 ? left : OFFLINE_SCREEN_MS);
        } else if (minutes == Options.WITH_PRINTER && !printerOn) {
            handler.postDelayed(idle, OFFLINE_SCREEN_MS);
        } else if (minutes > 0) {
            handler.postDelayed(idle, minutes * 60000L);
        }
    }

    private void touched() {
        lost = 0;
        arm();
    }

    private void sleep() {
        handler.removeCallbacks(idle);
        starting = false;
        boolean waiting = options.touchWakes() && state == Link.ONLINE && !link.battery.weak();
        if (awake) {
            awake = false;
            panel.close();
            picture.dark(true);
            view.requestRender();
            show();
        }
        light(waiting ? 0.01f : 0f);
        if (waiting) {
            handler.postDelayed(idle, WAITING_MS);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (resumed && !dark()) {
                shortTimeout();
            }
        }
    }

    @SuppressWarnings("deprecation")
    private void wake(boolean touched) {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (front && dark()) {
            wakeLock.acquire(4000);
        }
        boolean before = awake;
        awake = true;
        arm();
        if (before) {
            return;
        }
        restoreTimeout();
        picture.dark(false);
        brightness();
        view.requestRender();
        show();
        if (touched) {
            link.wakePrinter();
        }
    }

    boolean maySet() {
        return Build.VERSION.SDK_INT < 23 || canWrite();
    }

    @TargetApi(23)
    private boolean canWrite() {
        return Settings.System.canWrite(this);
    }

    void savePower(boolean on) {
        options.set("full_off", on);
        if (on && !maySet()) {
            askSettings();
        }
    }

    @TargetApi(23)
    void askSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    android.net.Uri.parse("package:" + getPackageName())));
        } catch (android.content.ActivityNotFoundException e) {
            android.util.Log.w("FluidU1", "settings", e);
        }
    }

    private void shortTimeout() {
        if (!maySet()) {
            return;
        }
        int now = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, 60000);
        if (now > 5000) {
            options.set("system_timeout", now);
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, 5000);
        }
    }

    private void restoreTimeout() {
        int saved = options.systemTimeout();
        if (saved > 0 && maySet()) {
            Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, saved);
            options.set("system_timeout", 0);
        }
    }

    void brightness() {
        int percent = options.brightness();
        light(percent < 0 ? -1f : Math.max(1, percent) / 100f);
    }

    private void light(float level) {
        WindowManager.LayoutParams params = getWindow().getAttributes();
        params.screenBrightness = level;
        params.buttonBrightness = level == 0f ? 0f : -1f;
        getWindow().setAttributes(params);
    }

    void rotate() {
        int[] modes = {ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR, ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT};
        setRequestedOrientation(modes[Math.max(0, Math.min(2, options.rotation()))]);
    }

    void share(int kind) {
        if (kind != 0 && !Places.allowed(this)) {
            wantedStorage = kind;
            ask(android.Manifest.permission.WRITE_EXTERNAL_STORAGE, 1);
        } else if (kind == 0) {
            shared("");
        } else if (kind == 1) {
            shared(Places.memory().getPath());
        } else if (kind == 2) {
            card();
        } else {
            panel.browse(Places.memory());
        }
    }

    private void card() {
        java.io.File card = Places.card(this);
        if (card == null) {
            panel.rebuild();
        } else if (Build.VERSION.SDK_INT < 21 || Places.writable(card)) {
            shared(card.getPath());
        } else {
            try {
                startActivityForResult(Places.permission(this, card), 3);
                tell(R.string.storage_pick);
            } catch (android.content.ActivityNotFoundException e) {
                shared(card.getPath());
            }
        }
    }

    void shared(String place) {
        options.set("storage", place);
        changed();
        if (panel.open()) {
            panel.rebuild();
        }
    }

    void listen(boolean on) {
        if (on && !Sound.allowed(this)) {
            ask(android.Manifest.permission.RECORD_AUDIO, 2);
            return;
        }
        options.set("microphone", on);
        changed();
    }

    void film(int which) {
        if (which != 0 && !Lens.allowed(this)) {
            wantedCamera = which;
            ask(android.Manifest.permission.CAMERA, 5);
            return;
        }
        options.set("camera", which);
        changed();
    }

    private void ask(String permission, int code) {
        if (Build.VERSION.SDK_INT >= 23) {
            request(permission, code);
        }
    }

    @TargetApi(23)
    private void request(String permission, int code) {
        requestPermissions(new String[]{permission}, code);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        boolean granted = results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (code == 1 && granted) {
            share(wantedStorage);
        } else if (code == 2 && granted) {
            listen(true);
        } else if (code == 5 && granted) {
            film(wantedCamera);
        }
        if (panel.open()) {
            panel.rebuild();
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (code == 3 && result == RESULT_OK && data != null && data.getData() != null) {
            picked(data.getData());
        } else if (panel.open()) {
            panel.rebuild();
        }
    }

    @TargetApi(21)
    private void picked(android.net.Uri tree) {
        if (!TreeStore.PROVIDER.equals(tree.getAuthority())) {
            tell(R.string.storage_unsupported);
            return;
        }
        getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        shared(tree.toString());
    }

    void changed() {
        rotate();
        brightness();
        arm();
        link.files.start();
        link.sound.start();
        link.lens.start();
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_MENU) {
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                lost = 0;
                if (!awake) {
                    wake(true);
                } else if (!panel.back()) {
                    panel.toggle();
                    link.wakePrinter();
                }
            }
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            swallow = !awake;
            if (swallow) {
                lost = 0;
                wake(true);
            } else {
                touched();
                handler.removeCallbacks(check);
                handler.removeCallbacks(answer);
                if (panel.open()) {
                    link.wakePrinter();
                } else {
                    pressed = SystemClock.uptimeMillis();
                    handler.postDelayed(check, PICTURE_MS);
                }
            }
        }
        return swallow || super.dispatchTouchEvent(event);
    }

    @Override
    public boolean onTouch(View view, MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN && Build.VERSION.SDK_INT >= 21) {
            direct(view, event);
        }
        if (touch.event(event, view.getWidth(), view.getHeight())) {
            panel.toggle();
        }
        return true;
    }

    @TargetApi(21)
    private static void direct(View view, MotionEvent event) {
        view.requestUnbufferedDispatch(event);
    }
}
