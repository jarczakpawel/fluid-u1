package io.github.jarczakpawel.fluidu1;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbAccessory;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.SystemClock;

import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Random;

final class Link {
    static final int OFFLINE = 0;
    static final int WAITING = 1;
    static final int ONLINE = 2;

    interface Listener {
        void onLink(int state);

        void onScreen(boolean on, boolean ready);

        void onFrame();
    }

    private static final int ROOM = Protocol.HEADER + 4 + Frame.RECTS * 12 + Protocol.WIDTH * Protocol.HEIGHT * 3
            + Protocol.HEIGHT * 8 + 4096 + Protocol.PACKET + 2 * Protocol.BLOCK;
    private static final int CHECK_MS = 3000;
    private static final int CHECKS = 5;
    private static Link instance;

    private final Context context;
    private final ArrayDeque<byte[]> outgoing = new ArrayDeque<byte[]>();
    private final ArrayDeque<Frame> ready = new ArrayDeque<Frame>();
    private final ArrayDeque<Frame> spare = new ArrayDeque<Frame>();
    private final ArrayDeque<Film> reels = new ArrayDeque<Film>();
    private Film film;
    private Frame cover;
    private boolean covered;
    private volatile boolean playing;
    private final Codec codec = new Codec();
    private final ArrayDeque<byte[]> buffers = new ArrayDeque<byte[]>();
    private int[] scratch;
    private Session session;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int checks;
    private final Runnable check = new Runnable() {
        @Override
        public void run() {
            if (!busy()) {
                return;
            }
            if (gone()) {
                android.util.Log.e("FluidU1", "accessory still held");
                Process.killProcess(Process.myPid());
            } else if (++checks < CHECKS) {
                handler.postDelayed(this, CHECK_MS);
            }
        }
    };
    private volatile Listener listener;
    private volatile int state = OFFLINE;
    private volatile boolean screenOn = true, printerReady = true, visible;
    private volatile int width, height;
    private volatile boolean stale;
    private volatile long refreshed;
    volatile long heard, pictured;
    Files files;
    Sound sound;
    Lens lens;
    Battery battery;
    final Update update;

    static synchronized Link get(Context context) {
        if (instance == null) {
            instance = new Link(context.getApplicationContext());
        }
        return instance;
    }

    private Link(Context context) {
        this.context = context;
        for (int i = 0; i < 3; i++) {
            spare.add(new Frame());
        }
        files = new Files(context, this);
        sound = new Sound(context, this);
        lens = new Lens(context, this);
        battery = new Battery(context, this);
        update = new Update(context, this);
        IntentFilter filter = new IntentFilter(UsbManager.ACTION_USB_ACCESSORY_DETACHED);
        filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
        context.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                verify();
            }
        }, filter);
    }

    void verify() {
        handler.removeCallbacks(check);
        checks = 0;
        handler.postDelayed(check, CHECK_MS);
    }

    private synchronized boolean busy() {
        return session != null;
    }

    private boolean gone() {
        UsbManager manager = (UsbManager) context.getSystemService(Context.USB_SERVICE);
        UsbAccessory[] list = manager == null ? null : manager.getAccessoryList();
        return list == null || list.length == 0;
    }

    void listen(Listener listener) {
        this.listener = listener;
        if (listener != null) {
            listener.onLink(state);
            listener.onScreen(screenOn, printerReady);
        }
    }

    int state() {
        return state;
    }

    boolean printerScreen() {
        return screenOn;
    }

    void size(int width, int height) {
        this.width = width;
        this.height = height;
    }

    synchronized boolean open(UsbAccessory accessory) {
        if (session != null) {
            return true;
        }
        UsbManager manager = (UsbManager) context.getSystemService(Context.USB_SERVICE);
        ParcelFileDescriptor descriptor;
        try {
            descriptor = manager.openAccessory(accessory);
        } catch (RuntimeException e) {
            descriptor = null;
        }
        if (descriptor == null) {
            return false;
        }
        scratch = new int[Protocol.WIDTH * Protocol.HEIGHT];
        session = new Session(descriptor);
        change(WAITING);
        session.start();
        return true;
    }

    synchronized void close() {
        if (session != null) {
            session.goodbye();
        }
    }

    private synchronized void ended(Session ended) {
        if (session != ended) {
            return;
        }
        session = null;
        scratch = null;
        synchronized (outgoing) {
            outgoing.clear();
        }
        synchronized (ready) {
            while (!ready.isEmpty()) {
                spare.add(ready.poll());
            }
        }
        endFilm();
        files.stop();
        sound.stop();
        lens.stop();
        battery.stop();
        update.stop();
        change(OFFLINE);
    }

    private void change(int state) {
        this.state = state;
        Listener listener = this.listener;
        if (listener != null) {
            listener.onLink(state);
        }
    }

    void view(boolean visible) {
        this.visible = visible;
        send(Protocol.message(Protocol.FROM_VIEW, visible ? 1 : 0, 0, 0));
    }

    void refresh() {
        refreshed = SystemClock.uptimeMillis();
        stale = false;
        view(visible);
    }

    synchronized void greet() {
        if (session != null && state == ONLINE) {
            session.greet();
        }
    }

    void wakePrinter() {
        send(Protocol.message(Protocol.FROM_WAKE, 0, 0, 0));
    }

    void touch(int action, int[] at, int fingers) {
        byte[] message = Protocol.message(Protocol.FROM_TOUCH, action, 0, fingers * 4);
        for (int i = 0; i < fingers * 2; i++) {
            Protocol.put16(message, Protocol.HEADER + i * 2, at[i]);
        }
        send(message);
    }

    void send(byte[] message) {
        if (state != ONLINE) {
            return;
        }
        synchronized (outgoing) {
            byte[] last = outgoing.peekLast();
            if (message[0] == Protocol.FROM_TOUCH && message[1] == Touch.MOVE && last != null
                    && last[0] == Protocol.FROM_TOUCH && last[1] == Touch.MOVE && last.length == message.length) {
                System.arraycopy(message, 0, last, 0, message.length);
                return;
            }
            if (message[0] == Protocol.FROM_CAMERA && message[1] == Lens.FRAME) {
                for (byte[] waiting : outgoing) {
                    if (waiting[0] == Protocol.FROM_CAMERA && waiting[1] == Lens.FRAME) {
                        return;
                    }
                }
            }
            if (message[0] == Protocol.FROM_TOUCH || message[0] == Protocol.FROM_ACK) {
                ArrayDeque<byte[]> later = null;
                while (last != null && (last[0] == Protocol.FROM_FILE || last[0] == Protocol.FROM_CAMERA)) {
                    if (later == null) {
                        later = new ArrayDeque<byte[]>();
                    }
                    later.addFirst(outgoing.pollLast());
                    last = outgoing.peekLast();
                }
                outgoing.add(message);
                if (later != null) {
                    outgoing.addAll(later);
                }
            } else {
                outgoing.add(message);
            }
            outgoing.notify();
        }
    }

    byte[] borrow(int size) {
        if (size <= 4096) {
            return new byte[size];
        }
        synchronized (buffers) {
            byte[] buffer = buffers.poll();
            return buffer != null && buffer.length >= size ? buffer : new byte[Math.max(size, Protocol.MAX_IO + 4096)];
        }
    }

    void give(byte[] buffer) {
        if (buffer.length > 4096) {
            synchronized (buffers) {
                if (buffers.size() < 12) {
                    buffers.add(buffer);
                }
            }
        }
    }

    int backlog() {
        synchronized (outgoing) {
            return outgoing.size();
        }
    }

    Frame take() {
        synchronized (ready) {
            return ready.poll();
        }
    }

    boolean playing() {
        return playing;
    }

    Film film() {
        synchronized (reels) {
            Film next = film;
            film = null;
            return next;
        }
    }

    void recycle(Film film) {
        synchronized (reels) {
            if (playing) {
                reels.add(film);
            }
        }
    }

    Frame cover() {
        synchronized (reels) {
            Frame next = covered ? cover : null;
            covered = false;
            return next;
        }
    }

    private void endFilm() {
        synchronized (reels) {
            playing = covered = false;
            film = null;
            cover = null;
            reels.clear();
        }
    }

    void recycle(Frame frame) {
        synchronized (ready) {
            spare.add(frame);
            ready.notifyAll();
        }
        if (stale && SystemClock.uptimeMillis() - refreshed > 1000) {
            refresh();
        }
    }

    private final class Session {
        private final ParcelFileDescriptor descriptor;
        private final FileInputStream in;
        private final FileOutputStream out;
        private final int nonce = new Random().nextInt();
        private volatile boolean running = true, leaving, synced;

        Session(ParcelFileDescriptor descriptor) {
            this.descriptor = descriptor;
            in = new FileInputStream(descriptor.getFileDescriptor());
            out = new FileOutputStream(descriptor.getFileDescriptor());
        }

        void start() {
            new Thread("usb-read") {
                @Override
                public void run() {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
                    try {
                        write(hello());
                        transmitter();
                        receive();
                    } catch (IOException e) {
                        running = false;
                    } catch (RuntimeException e) {
                        android.util.Log.e("FluidU1", "stream", e);
                    }
                    finish();
                }
            }.start();
        }

        private void transmitter() {
            new Thread("usb-write") {
                @Override
                public void run() {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
                    try {
                        transmit();
                    } catch (IOException e) {
                        running = false;
                    } catch (InterruptedException e) {
                        running = false;
                    }
                }
            }.start();
        }

        void greet() {
            synced = false;
            send(hello());
        }

        void goodbye() {
            leaving = true;
            send(Protocol.message(Protocol.FROM_BYE, 0, 0, 0));
        }

        private void finish() {
            running = false;
            synchronized (outgoing) {
                outgoing.notifyAll();
            }
            try {
                descriptor.close();
            } catch (IOException ignored) {
                running = false;
            }
            ended(this);
        }

        private byte[] hello() {
            String app = "";
            try {
                app = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
            } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
                app = "";
            }
            String maker = Build.MANUFACTURER, model = Build.MODEL;
            String name = model.toLowerCase().startsWith(maker.toLowerCase()) ? model : maker + " " + model;
            byte[] names;
            try {
                names = (name + '\0' + Build.VERSION.RELEASE + '\0' + app + '\0' + Nap.report(context) + '\0')
                        .getBytes("UTF-8");
            } catch (java.io.UnsupportedEncodingException e) {
                names = new byte[3];
            }
            byte[] b = Protocol.message(Protocol.FROM_HELLO, Protocol.HELLO_ARG, Protocol.HELLO_AUX, 28 + names.length);
            System.arraycopy(Protocol.MAGIC, 0, b, 8, 12);
            Protocol.put32(b, 20, nonce);
            Protocol.put16(b, 24, Protocol.VERSION);
            Protocol.put16(b, 26, Build.VERSION.SDK_INT);
            Protocol.put16(b, 28, width);
            Protocol.put16(b, 30, height);
            Protocol.put32(b, 32, Protocol.UPDATES);
            System.arraycopy(names, 0, b, 36, names.length);
            return b;
        }

        private void write(byte[] message) throws IOException {
            byte[] data = message;
            int size = Protocol.HEADER + Protocol.get32(message, 4);
            if (size % Protocol.PACKET == 0) {
                if (message.length < size + Protocol.HEADER) {
                    data = new byte[size + Protocol.HEADER];
                    System.arraycopy(message, 0, data, 0, size);
                } else {
                    java.util.Arrays.fill(data, size, size + Protocol.HEADER, (byte) 0);
                }
                size += Protocol.HEADER;
            }
            for (int at = 0; at < size; ) {
                int n = Math.min(Protocol.BLOCK, size - at);
                out.write(data, at, n);
                at += n;
            }
            if (message[0] == Protocol.FROM_FILE) {
                give(message);
            }
        }

        private void transmit() throws IOException, InterruptedException {
            while (running) {
                byte[] message;
                synchronized (outgoing) {
                    while (running && outgoing.isEmpty()) {
                        outgoing.wait();
                    }
                    message = outgoing.poll();
                }
                if (message != null) {
                    write(message);
                }
            }
        }

        private void receive() throws IOException {
            byte[] rx = new byte[ROOM];
            int start = 0, end = 0;
            while (running) {
                if (rx.length - end < Protocol.BLOCK) {
                    System.arraycopy(rx, start, rx, 0, end - start);
                    end -= start;
                    start = 0;
                }
                int n = in.read(rx, end, Protocol.BLOCK);
                if (n < 0) {
                    return;
                }
                end += n;
                heard = SystemClock.uptimeMillis();
                if (!synced) {
                    int at = greeting(rx, start, end);
                    if (at < 0) {
                        start = Math.max(start, end - 64);
                        continue;
                    }
                    start = at;
                    synced = true;
                    change(ONLINE);
                    view(visible);
                    battery.start();
                    files.start();
                    sound.start();
                    lens.start();
                }
                while (end - start >= Protocol.HEADER) {
                    int size = Protocol.get32(rx, start + 4);
                    if (size < 0 || size > ROOM - 2 * Protocol.BLOCK) {
                        throw new IOException("stream");
                    }
                    if (end - start < Protocol.HEADER + size) {
                        break;
                    }
                    if (rx[start] == Protocol.TO_BYE) {
                        return;
                    }
                    handle(rx, start, size);
                    start += Protocol.HEADER + size;
                }
                if (start == end) {
                    start = end = 0;
                }
            }
        }

        private int greeting(byte[] rx, int start, int end) {
            for (int at = start; at + 32 <= end; at++) {
                if (rx[at] != Protocol.TO_HELLO || (rx[at + 1] & 255) != Protocol.HELLO_ARG
                        || Protocol.get16(rx, at + 2) != Protocol.HELLO_AUX || Protocol.get32(rx, at + 20) != nonce) {
                    continue;
                }
                int k = 0;
                while (k < 12 && rx[at + 8 + k] == Protocol.MAGIC[k]) {
                    k++;
                }
                int size = Protocol.HEADER + Protocol.get32(rx, at + 4);
                if (k == 12 && at + size <= end) {
                    return at + size;
                }
            }
            return -1;
        }

        private void handle(byte[] rx, int at, int size) {
            int data = at + Protocol.HEADER, arg = rx[at + 1] & 255, aux = Protocol.get16(rx, at + 2);
            switch (rx[at]) {
                case Protocol.TO_FRAME:
                    picture(rx, data, size, aux);
                    break;
                case Protocol.TO_VIDEO:
                    video(rx, data, size);
                    break;
                case Protocol.TO_COVER:
                    veil(rx, data, size);
                    break;
                case Protocol.TO_SCREEN:
                    screenOn = arg != 0;
                    printerReady = aux != 0;
                    Listener listener = Link.this.listener;
                    if (listener != null) {
                        listener.onScreen(screenOn, printerReady);
                    }
                    break;
                case Protocol.TO_FILE:
                    files.request(rx, data, size, aux);
                    break;
                case Protocol.TO_SOUND:
                    sound.play(rx, data, size, arg);
                    break;
                case Protocol.TO_MIC:
                    sound.record(rx, data, size, arg);
                    break;
                case Protocol.TO_CAMERA:
                    lens.order(arg == 1);
                    break;
                case Protocol.TO_APP:
                    if (arg == 0) {
                        update.offer(rx, data, size);
                    } else {
                        update.piece(rx, data, size);
                    }
                    break;
                case Protocol.TO_PING:
                    byte[] pong = Protocol.message(Protocol.FROM_PONG, 0, 0, size);
                    System.arraycopy(rx, data, pong, 8, size);
                    send(pong);
                    break;
                default:
                    break;
            }
        }

        private void draw() {
            Listener listener = Link.this.listener;
            if (listener != null) {
                listener.onFrame();
            }
        }

        private void video(byte[] rx, int at, int size) {
            if (size < 16) {
                endFilm();
                draw();
                return;
            }
            int width = Protocol.get16(rx, at + 8), height = Protocol.get16(rx, at + 10);
            int total = width * height * 3 / 2;
            if (visible && !leaving && total > 0 && total <= size - 16 && total <= Film.ROOM) {
                Film next;
                synchronized (reels) {
                    playing = true;
                    next = reels.poll();
                    if (next == null) {
                        next = film;
                        film = null;
                    }
                }
                if (next == null) {
                    next = new Film();
                }
                for (int i = 0; i < 4; i++) {
                    next.place[i] = Protocol.get16(rx, at + 2 * i);
                }
                next.width = width;
                next.height = height;
                next.matrix = Protocol.get16(rx, at + 12);
                next.range = Protocol.get16(rx, at + 14);
                next.pixels.clear();
                next.pixels.put(rx, at + 16, total);
                synchronized (reels) {
                    if (film != null) {
                        reels.add(film);
                    }
                    film = next;
                }
                draw();
            }
            send(Protocol.message(Protocol.FROM_ACK, Protocol.ACK_VIDEO, 0, 0));
        }

        private void veil(byte[] rx, int at, int size) {
            int w = Protocol.get16(rx, at + 4), h = Protocol.get16(rx, at + 6), total = w * h;
            int bytes = Protocol.get32(rx, at + 8), split = at + 12 + bytes, end = at + size;
            if (visible && !leaving && total > 0 && total <= scratch.length && bytes >= 0 && split <= end) {
                int[] colors = scratch, alpha = new int[total];
                if (codec.decode(rx, at + 12, split, colors, 0, w, total) >= 0
                        && codec.decode(rx, split, end, alpha, 0, w, total) >= 0) {
                    for (int i = 0; i < total; i++) {
                        colors[i] = colors[i] & 0xffffff | alpha[i] << 24;
                    }
                    Frame next;
                    synchronized (reels) {
                        next = cover != null ? cover : new Frame();
                    }
                    synchronized (next) {
                        next.x[0] = Protocol.get16(rx, at);
                        next.y[0] = Protocol.get16(rx, at + 2);
                        next.w[0] = w;
                        next.h[0] = h;
                        next.pixels.clear();
                        next.pixels.put(colors, 0, total);
                    }
                    synchronized (reels) {
                        cover = next;
                        covered = true;
                    }
                    draw();
                }
            }
            send(Protocol.message(Protocol.FROM_ACK, Protocol.ACK_COVER, 0, 0));
        }

        private void picture(byte[] rx, int at, int size, int count) {
            int end = at + size, sequence = Protocol.get32(rx, at);
            at += 4;
            Frame frame = null;
            if (visible && !leaving && count <= Frame.RECTS) {
                synchronized (ready) {
                    long limit = SystemClock.uptimeMillis() + 1000;
                    while (running && spare.isEmpty() && SystemClock.uptimeMillis() < limit) {
                        try {
                            ready.wait(100);
                        } catch (InterruptedException e) {
                            return;
                        }
                    }
                    frame = spare.poll();
                }
                stale |= frame == null;
            }
            if (frame != null) {
                int[] pixels = scratch;
                int filled = 0;
                frame.count = 0;
                for (int i = 0; i < count && at + 12 <= end; i++) {
                    int w = Protocol.get16(rx, at + 4), h = Protocol.get16(rx, at + 6);
                    int bytes = Protocol.get32(rx, at + 8), total = w * h;
                    if (bytes < 0 || at + 12 + bytes > end || filled + total > pixels.length) {
                        break;
                    }
                    int k = frame.count++;
                    frame.x[k] = Protocol.get16(rx, at);
                    frame.y[k] = Protocol.get16(rx, at + 2);
                    frame.w[k] = w;
                    frame.h[k] = h;
                    frame.at[k] = filled;
                    at += 12;
                    if (codec.decode(rx, at, at + bytes, pixels, filled, w, total) < 0) {
                        stale = true;
                        frame.count--;
                        android.util.Log.e("FluidU1", "picture " + w + "x" + h);
                    }
                    at += bytes;
                    filled += total;
                }
                frame.pixels.clear();
                frame.pixels.put(pixels, 0, filled);
                synchronized (ready) {
                    ready.add(frame);
                }
                pictured = SystemClock.uptimeMillis();
                Listener listener = Link.this.listener;
                if (listener != null) {
                    listener.onFrame();
                } else {
                    recycle(take());
                }
            }
            byte[] ack = Protocol.message(Protocol.FROM_ACK, 0, 0, 4);
            Protocol.put32(ack, 8, sequence);
            send(ack);
        }
    }
}
