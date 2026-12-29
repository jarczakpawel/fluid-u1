package io.github.jarczakpawel.fluidu1;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.graphics.YuvImage;
import android.hardware.Camera;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Surface;
import android.view.WindowManager;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

@SuppressWarnings("deprecation")
final class Lens implements Camera.PreviewCallback, Camera.ErrorCallback {
    static final int BACK = 1, FRONT = 2;
    static final int OFF = 0, READY = 1, FRAME = 2;
    private static final int WIDTH = 1280, HEIGHT = 720, RATE = 15, ROOM = 120 * 1024;

    private final Context context;
    private final Link link;
    private final Handler handler;
    private final ByteArrayOutputStream out = new ByteArrayOutputStream(ROOM);
    private Camera camera;
    private SurfaceTexture texture;
    private boolean wanted;
    private int side, turn, width, height, quality, tries;
    private byte[] turned;
    private long next;

    Lens(Context context, Link link) {
        this.context = context;
        this.link = link;
        HandlerThread thread = new HandlerThread("camera");
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    static boolean allowed(Context context) {
        return context.checkCallingOrSelfPermission(android.Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED;
    }

    static int[] sides() {
        boolean back = number(BACK) >= 0, front = number(FRONT) >= 0;
        return back && front ? new int[]{0, BACK, FRONT} : back ? new int[]{0, BACK} : front ? new int[]{0, FRONT}
                : new int[]{0};
    }

    private static int number(int side) {
        try {
            int wanted = side == FRONT ? Camera.CameraInfo.CAMERA_FACING_FRONT : Camera.CameraInfo.CAMERA_FACING_BACK;
            Camera.CameraInfo info = new Camera.CameraInfo();
            for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
                Camera.getCameraInfo(i, info);
                if (info.facing == wanted) {
                    return i;
                }
            }
        } catch (RuntimeException e) {
            return -1;
        }
        return -1;
    }

    void start() {
        handler.post(new Runnable() {
            @Override
            public void run() {
                share(false);
            }
        });
    }

    void turned() {
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (width > 0 && angle() != turn) {
                    share(true);
                }
            }
        }, 500);
    }

    void stop() {
        handler.post(new Runnable() {
            @Override
            public void run() {
                wanted = false;
                release();
            }
        });
    }

    void order(final boolean on) {
        handler.post(new Runnable() {
            @Override
            public void run() {
                wanted = on;
                tries = 0;
                if (on) {
                    film();
                } else {
                    release();
                }
            }
        });
    }

    private void share(boolean again) {
        int chosen = allowed(context) ? new Options(context).camera() : 0;
        if (chosen == 0 || number(chosen) < 0) {
            wanted = false;
            release();
            side = width = 0;
            link.send(Protocol.message(Protocol.FROM_CAMERA, OFF, 0, 0));
            return;
        }
        if (again || chosen != side || width == 0) {
            boolean filming = wanted;
            release();
            side = chosen;
            turn = angle();
            if (!open()) {
                width = 0;
                link.send(Protocol.message(Protocol.FROM_CAMERA, OFF, 0, 0));
                return;
            }
            release();
            if (filming) {
                film();
            }
        }
        boolean upright = turn % 180 != 0;
        byte[] message = Protocol.message(Protocol.FROM_CAMERA, READY, 0, 6);
        Protocol.put16(message, 8, upright ? height : width);
        Protocol.put16(message, 10, upright ? width : height);
        Protocol.put16(message, 12, RATE);
        link.send(message);
    }

    private int angle() {
        int number = number(side);
        if (number < 0) {
            return 0;
        }
        Camera.CameraInfo info = new Camera.CameraInfo();
        Camera.getCameraInfo(number, info);
        int shown = ((WindowManager) context.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRotation();
        int degrees = shown == Surface.ROTATION_90 ? 90 : shown == Surface.ROTATION_180 ? 180
                : shown == Surface.ROTATION_270 ? 270 : 0;
        return (info.orientation + (side == FRONT ? degrees : 360 - degrees)) % 360;
    }

    private boolean open() {
        try {
            camera = Camera.open(number(side));
            Camera.Parameters settings = camera.getParameters();
            Camera.Size best = null;
            for (Camera.Size size : settings.getSupportedPreviewSizes()) {
                if (size.width % 16 == 0 && size.height % 2 == 0 && size.width <= 1920 && size.height <= 1080
                        && (best == null || distance(size) < distance(best))) {
                    best = size;
                }
            }
            if (best == null) {
                release();
                return false;
            }
            width = best.width;
            height = best.height;
            settings.setPreviewSize(width, height);
            settings.setPreviewFormat(ImageFormat.NV21);
            List<String> focus = settings.getSupportedFocusModes();
            for (String mode : new String[]{"continuous-video", "continuous-picture", "auto"}) {
                if (focus != null && focus.contains(mode)) {
                    settings.setFocusMode(mode);
                    break;
                }
            }
            List<String> flicker = settings.getSupportedAntibanding();
            if (flicker != null && flicker.contains(Camera.Parameters.ANTIBANDING_AUTO)) {
                settings.setAntibanding(Camera.Parameters.ANTIBANDING_AUTO);
            }
            camera.setParameters(settings);
            return true;
        } catch (RuntimeException e) {
            release();
            return false;
        }
    }

    private static int distance(Camera.Size size) {
        return Math.abs(size.width - WIDTH) + Math.abs(size.height - HEIGHT);
    }

    private void film() {
        if (camera != null || !wanted || width == 0) {
            return;
        }
        int before = width * 10000 + height;
        if (!open()) {
            later();
            return;
        }
        if (width * 10000 + height != before) {
            share(true);
            return;
        }
        try {
            texture = new SurfaceTexture(10);
            camera.setPreviewTexture(texture);
            camera.setErrorCallback(this);
            for (int i = 0; i < 3; i++) {
                camera.addCallbackBuffer(new byte[width * height * 3 / 2]);
            }
            camera.setPreviewCallbackWithBuffer(this);
            camera.startPreview();
            quality = 80;
            next = 0;
        } catch (IOException e) {
            later();
        } catch (RuntimeException e) {
            later();
        }
    }

    private void later() {
        release();
        if (tries++ < 20) {
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    film();
                }
            }, 1500);
        }
    }

    private void release() {
        if (camera != null) {
            try {
                camera.setPreviewCallbackWithBuffer(null);
                camera.stopPreview();
            } catch (RuntimeException ignored) {
                next = 0;
            }
            camera.release();
            camera = null;
        }
        if (texture != null) {
            texture.release();
            texture = null;
        }
        turned = null;
    }

    @Override
    public void onError(int error, Camera failed) {
        if (failed == camera) {
            later();
        }
    }

    @Override
    public void onPreviewFrame(byte[] data, Camera source) {
        if (data == null || source != camera) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now + 25 >= next) {
            next = Math.max(now, next + 1000 / RATE);
            tries = 0;
            send(data);
        }
        source.addCallbackBuffer(data);
    }

    private void send(byte[] data) {
        byte[] picture = data;
        int across = width, down = height;
        if (turn != 0) {
            if (turned == null) {
                turned = new byte[data.length];
            }
            rotate(data, turned, width, height, turn);
            picture = turned;
            if (turn != 180) {
                across = height;
                down = width;
            }
        }
        out.reset();
        new YuvImage(picture, ImageFormat.NV21, across, down, null)
                .compressToJpeg(new Rect(0, 0, across, down), quality, out);
        int size = out.size();
        if (size > ROOM) {
            quality = Math.max(30, quality - 10);
            return;
        }
        if (size < ROOM / 2 && quality < 80) {
            quality++;
        }
        byte[] message = Protocol.message(Protocol.FROM_CAMERA, FRAME, 0, size);
        System.arraycopy(out.toByteArray(), 0, message, Protocol.HEADER, size);
        link.send(message);
    }

    static void rotate(byte[] in, byte[] to, int w, int h, int turn) {
        int size = w * h, at = 0;
        if (turn == 180) {
            for (int i = size - 1; i >= 0; i--) {
                to[at++] = in[i];
            }
            for (int i = size * 3 / 2 - 2; i >= size; i -= 2) {
                to[at++] = in[i];
                to[at++] = in[i + 1];
            }
            return;
        }
        boolean right = turn == 90;
        for (int x = right ? 0 : w - 1; right ? x < w : x >= 0; x += right ? 1 : -1) {
            for (int y = right ? h - 1 : 0; right ? y >= 0 : y < h; y += right ? -1 : 1) {
                to[at++] = in[y * w + x];
            }
        }
        for (int x = right ? 0 : w - 2; right ? x < w : x >= 0; x += right ? 2 : -2) {
            for (int y = right ? h / 2 - 1 : 0; right ? y >= 0 : y < h / 2; y += right ? -1 : 1) {
                to[at++] = in[size + y * w + x];
                to[at++] = in[size + y * w + x + 1];
            }
        }
    }
}
