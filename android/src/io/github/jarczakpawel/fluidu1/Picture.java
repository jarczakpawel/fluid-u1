package io.github.jarczakpawel.fluidu1;

import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.os.SystemClock;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.opengles.GL10;

final class Picture implements GLSurfaceView.Renderer, GLSurfaceView.EGLConfigChooser {
    interface Host {
        void onPictureReady();

        void refineLater();
    }

    private static final String PRECISION = "precision mediump float;\n#ifdef GL_FRAGMENT_PRECISION_HIGH\n"
            + "#define P highp\n#else\n#define P mediump\n#endif\n";
    private static final String PLAIN_VERTEX = "attribute vec4 at;uniform vec2 texel;varying vec2 c;"
            + "void main(){gl_Position=vec4(at.xy,0.,1.);c=at.zw;}";
    private static final String PLAIN = PRECISION + "varying P vec2 c;uniform sampler2D image;"
            + "void main(){gl_FragColor=vec4(texture2D(image,c).rgb,1.);}";
    private static final String SHARP_VERTEX = "attribute vec4 at;uniform vec2 texel;"
            + "varying vec2 c;varying vec2 l;varying vec2 r;varying vec2 u;varying vec2 d;"
            + "void main(){gl_Position=vec4(at.xy,0.,1.);c=at.zw;vec2 x=vec2(texel.x*.5,0.);vec2 y=vec2(0.,texel.y*.5);"
            + "l=c-x;r=c+x;u=c-y;d=c+y;}";
    private static final String SHARP = PRECISION + "varying P vec2 c;varying P vec2 l;varying P vec2 r;varying P vec2 u;"
            + "varying P vec2 d;uniform sampler2D image;uniform float power;"
            + "void main(){vec3 m=texture2D(image,c).rgb,a=texture2D(image,l).rgb,b=texture2D(image,r).rgb,"
            + "e=texture2D(image,u).rgb,f=texture2D(image,d).rgb;"
            + "vec3 lo=min(m,min(min(a,b),min(e,f))),hi=max(m,max(max(a,b),max(e,f)));"
            + "gl_FragColor=vec4(clamp(m+(m*4.-a-b-e-f)*power,lo,hi),1.);}";
    private static final String FILM = PRECISION + "varying P vec2 c;uniform sampler2D image;uniform sampler2D tint;"
            + "uniform mat3 mixer;uniform float base;"
            + "void main(){gl_FragColor=vec4(mixer*vec3(texture2D(image,c).r-base,texture2D(tint,c).ra-.50196),1.);}";
    private static final float[][] WEIGHTS = {{.299f, .114f}, {.2126f, .0722f}, {.2627f, .0593f}};

    private final Link link;
    private final Host host;
    private final FloatBuffer toTarget, toWindow;
    private final int[] damage = new int[4 * Frame.RECTS];
    private final int[] filmPlace = new int[4], coverPlace = new int[4];
    private final float[] mixer = new float[9];
    private float base;
    private int film, clear, luma, chroma, veil;
    private int filmWidth, filmHeight, veilWidth, veilHeight;
    private boolean clearSharp;
    private int damaged;
    private int sharp, plain;
    private int source, target, buffer;
    private int windowWidth, windowHeight;
    private int left, top, width, height;
    private boolean all = true, slow, measured, unrefined;
    private volatile boolean dark;
    long drawn, frames;

    Picture(Link link, Host host) {
        this.link = link;
        this.host = host;
        toTarget = quad(0f, 1f);
        toWindow = quad(1f, 0f);
    }

    private static FloatBuffer quad(float bottom, float top) {
        FloatBuffer b = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();
        b.put(new float[]{-1, -1, 0, bottom, 1, -1, 1, bottom, -1, 1, 0, top, 1, 1, 1, top});
        b.position(0);
        return b;
    }

    @Override
    public EGLConfig chooseConfig(EGL10 egl, EGLDisplay display) {
        int[][] wanted = {{8, 8, 8, 0}, {8, 8, 8, 8}, {5, 6, 5, 0}, {0, 0, 0, 0}};
        int[] count = new int[1];
        for (int[] bits : wanted) {
            int[] list = {EGL10.EGL_RED_SIZE, bits[0], EGL10.EGL_GREEN_SIZE, bits[1], EGL10.EGL_BLUE_SIZE, bits[2],
                    EGL10.EGL_ALPHA_SIZE, bits[3], 0x3040, 4, EGL10.EGL_NONE};
            EGLConfig[] configs = new EGLConfig[16];
            if (!egl.eglChooseConfig(display, list, configs, configs.length, count) || count[0] == 0) {
                continue;
            }
            EGLConfig best = configs[0];
            int least = Integer.MAX_VALUE;
            int[] value = new int[1];
            for (int i = 0; i < Math.min(count[0], configs.length); i++) {
                int extra = 0;
                for (int name : new int[]{EGL10.EGL_DEPTH_SIZE, EGL10.EGL_STENCIL_SIZE, EGL10.EGL_SAMPLES,
                        EGL10.EGL_RED_SIZE, EGL10.EGL_ALPHA_SIZE}) {
                    extra += egl.eglGetConfigAttrib(display, configs[i], name, value) ? value[0] : 0;
                }
                if (extra < least) {
                    least = extra;
                    best = configs[i];
                }
            }
            return best;
        }
        throw new IllegalStateException("EGL");
    }

    private static int program(String vertex, String fragment) {
        int program = GLES20.glCreateProgram();
        int[] types = {GLES20.GL_VERTEX_SHADER, GLES20.GL_FRAGMENT_SHADER};
        String[] texts = {vertex, fragment};
        for (int i = 0; i < 2; i++) {
            int shader = GLES20.glCreateShader(types[i]);
            GLES20.glShaderSource(shader, texts[i]);
            GLES20.glCompileShader(shader);
            GLES20.glAttachShader(program, shader);
            GLES20.glDeleteShader(shader);
        }
        GLES20.glBindAttribLocation(program, 0, "at");
        GLES20.glLinkProgram(program);
        int[] status = new int[1];
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0);
        if (status[0] == 0) {
            android.util.Log.e("FluidU1", "shader " + GLES20.glGetProgramInfoLog(program));
            GLES20.glDeleteProgram(program);
            return 0;
        }
        return program;
    }

    private static String layered(String shader) {
        return shader.replace("vec4(texture2D(image,c).rgb,1.)", "texture2D(image,c)").replace(").rgb", ")")
                .replace("vec3", "vec4").replace("vec4(clamp(m+(m*4.-a-b-e-f)*power,lo,hi),1.)",
                        "clamp(m+(m*4.-a-b-e-f)*power,lo,hi)");
    }

    private static int texture(int width, int height, int filter) {
        int[] name = new int[1];
        GLES20.glGenTextures(1, name, 0);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, name[0]);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, filter);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, filter);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0, GLES20.GL_RGBA,
                GLES20.GL_UNSIGNED_BYTE, null);
        return name[0];
    }

    @Override
    public void onSurfaceCreated(GL10 unused, EGLConfig config) {
        sharp = program(SHARP_VERTEX, SHARP);
        plain = program(PLAIN_VERTEX, PLAIN);
        source = texture(Protocol.WIDTH, Protocol.HEIGHT, GLES20.GL_LINEAR);
        target = buffer = 0;
        film = clear = luma = chroma = veil = 0;
        measured = false;
        GLES20.glDisable(GLES20.GL_DITHER);
        GLES20.glDisable(GLES20.GL_BLEND);
        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        host.onPictureReady();
    }

    static int[] place(int w, int h) {
        int width = w, height = w * Protocol.HEIGHT / Protocol.WIDTH;
        if (height > h) {
            height = h;
            width = h * Protocol.WIDTH / Protocol.HEIGHT;
        }
        return new int[]{(w - width) / 2, (h - height) / 2, width, height};
    }

    @Override
    public void onSurfaceChanged(GL10 unused, int w, int h) {
        windowWidth = w;
        windowHeight = h;
        int[] place = place(w, h);
        left = place[0];
        top = place[1];
        if (place[2] != width || place[3] != height || target == 0) {
            width = place[2];
            height = place[3];
            if (target != 0) {
                GLES20.glDeleteTextures(1, new int[]{target}, 0);
                GLES20.glDeleteFramebuffers(1, new int[]{buffer}, 0);
            }
            target = texture(width, height, GLES20.GL_NEAREST);
            int[] name = new int[1];
            GLES20.glGenFramebuffers(1, name, 0);
            buffer = name[0];
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, buffer);
            GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D,
                    target, 0);
            if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                GLES20.glDeleteFramebuffers(1, name, 0);
                buffer = 0;
            }
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
            measured = false;
        }
        all = true;
    }

    void dark(boolean dark) {
        this.dark = dark;
    }

    void refine() {
        if (unrefined) {
            all = true;
            unrefined = false;
            measured = true;
        }
    }

    private void quad(int program, int texture, FloatBuffer corners) {
        GLES20.glUseProgram(program);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        boolean layer = texture == veil;
        GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "texel"), 1f / (layer ? veilWidth : Protocol.WIDTH),
                1f / (layer ? veilHeight : Protocol.HEIGHT));
        if (program == sharp || (program == clear && clearSharp)) {
            float scale = (float) width / Protocol.WIDTH;
            GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "power"), Math.max(0f, Math.min(1f, scale - 1f)));
        }
        GLES20.glVertexAttribPointer(0, 4, GLES20.GL_FLOAT, false, 16, corners);
        GLES20.glEnableVertexAttribArray(0);
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
    }

    private void upload() {
        Frame frame;
        while ((frame = link.take()) != null) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, source);
            for (int i = 0; i < frame.count; i++) {
                frame.pixels.position(frame.at[i]);
                GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, frame.x[i], frame.y[i], frame.w[i], frame.h[i],
                        GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, frame.pixels);
                if (damaged < Frame.RECTS) {
                    int at = 4 * damaged++;
                    damage[at] = frame.x[i];
                    damage[at + 1] = frame.y[i];
                    damage[at + 2] = frame.x[i] + frame.w[i];
                    damage[at + 3] = frame.y[i] + frame.h[i];
                } else {
                    all = true;
                }
            }
            link.recycle(frame);
            frames++;
        }
    }

    private static void plane(int texture, int format, int w, int h, boolean fresh, ByteBuffer pixels) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture);
        if (fresh) {
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, format, w, h, 0, format, GLES20.GL_UNSIGNED_BYTE, pixels);
        } else {
            GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, w, h, format, GLES20.GL_UNSIGNED_BYTE, pixels);
        }
    }

    private void colors(int matrix, int range) {
        float[] weights = WEIGHTS[Math.max(1, Math.min(3, matrix)) - 1];
        float r = weights[0], b = weights[1], g = 1f - r - b;
        float y = range == 2 ? 1f : 255f / 219f, c = range == 2 ? 1f : 255f / 224f;
        mixer[0] = mixer[1] = mixer[2] = y;
        mixer[3] = 0f;
        mixer[4] = -2f * b * (1f - b) / g * c;
        mixer[5] = 2f * (1f - b) * c;
        mixer[6] = 2f * (1f - r) * c;
        mixer[7] = -2f * r * (1f - r) / g * c;
        mixer[8] = 0f;
        base = range == 2 ? 0f : 16f / 255f;
    }

    private void uploadFilm() {
        if (!link.playing()) {
            if (luma != 0 || veil != 0) {
                GLES20.glDeleteTextures(3, new int[]{luma, chroma, veil}, 0);
                luma = chroma = veil = 0;
            }
            return;
        }
        Film next = link.film();
        if (next != null) {
            boolean fresh = luma == 0 || next.width != filmWidth || next.height != filmHeight;
            if (luma == 0) {
                luma = texture(2, 2, GLES20.GL_LINEAR);
                chroma = texture(2, 2, GLES20.GL_LINEAR);
            }
            filmWidth = next.width;
            filmHeight = next.height;
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1);
            next.pixels.position(0);
            plane(luma, GLES20.GL_LUMINANCE, filmWidth, filmHeight, fresh, next.pixels);
            next.pixels.position(filmWidth * filmHeight);
            plane(chroma, GLES20.GL_LUMINANCE_ALPHA, filmWidth / 2, filmHeight / 2, fresh, next.pixels);
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 4);
            System.arraycopy(next.place, 0, filmPlace, 0, 4);
            colors(next.matrix, next.range);
            link.recycle(next);
        }
        Frame cover = link.cover();
        if (cover == null) {
            return;
        }
        synchronized (cover) {
            if (veil == 0 || veilWidth != cover.w[0] || veilHeight != cover.h[0]) {
                if (veil != 0) {
                    GLES20.glDeleteTextures(1, new int[]{veil}, 0);
                }
                veilWidth = cover.w[0];
                veilHeight = cover.h[0];
                veil = texture(veilWidth, veilHeight, GLES20.GL_LINEAR);
            }
            cover.pixels.position(0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, veil);
            GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, veilWidth, veilHeight, GLES20.GL_RGBA,
                    GLES20.GL_UNSIGNED_BYTE, cover.pixels);
            coverPlace[0] = cover.x[0];
            coverPlace[1] = cover.y[0];
            coverPlace[2] = veilWidth;
            coverPlace[3] = veilHeight;
        }
    }

    private void over(int[] place) {
        float sx = (float) width / Protocol.WIDTH, sy = (float) height / Protocol.HEIGHT;
        int x1 = Math.round(place[0] * sx), x2 = Math.round((place[0] + place[2]) * sx);
        int y1 = Math.round(place[1] * sy), y2 = Math.round((place[1] + place[3]) * sy);
        GLES20.glViewport(left + x1, windowHeight - top - y2, x2 - x1, y2 - y1);
    }

    private void drawFilm() {
        if (luma == 0) {
            return;
        }
        if (film == 0) {
            film = program(PLAIN_VERTEX, FILM);
        }
        GLES20.glUseProgram(film);
        GLES20.glUniform1i(GLES20.glGetUniformLocation(film, "tint"), 1);
        GLES20.glUniform1f(GLES20.glGetUniformLocation(film, "base"), base);
        GLES20.glUniformMatrix3fv(GLES20.glGetUniformLocation(film, "mixer"), 1, false, mixer, 0);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1);
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, chroma);
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
        over(filmPlace);
        quad(film, luma, toWindow);
        if (veil == 0) {
            return;
        }
        if (clear == 0) {
            clearSharp = !slow && sharp != 0;
            clear = clearSharp ? program(SHARP_VERTEX, layered(SHARP)) : 0;
            clearSharp = clear != 0;
            clear = clear != 0 ? clear : program(PLAIN_VERTEX, layered(PLAIN));
        }
        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        over(coverPlace);
        quad(clear, veil, toWindow);
        GLES20.glDisable(GLES20.GL_BLEND);
    }

    private void compose(boolean refined) {
        int program = refined && sharp != 0 ? sharp : plain;
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, buffer);
        GLES20.glViewport(0, 0, width, height);
        if (all) {
            quad(program, source, toTarget);
        } else {
            GLES20.glEnable(GLES20.GL_SCISSOR_TEST);
            float sx = (float) width / Protocol.WIDTH, sy = (float) height / Protocol.HEIGHT;
            for (int i = 0; i < damaged; i++) {
                int x1 = Math.max(0, (int) Math.floor((damage[4 * i] - 2) * sx));
                int y1 = Math.max(0, (int) Math.floor((damage[4 * i + 1] - 2) * sy));
                int x2 = Math.min(width, (int) Math.ceil((damage[4 * i + 2] + 2) * sx));
                int y2 = Math.min(height, (int) Math.ceil((damage[4 * i + 3] + 2) * sy));
                GLES20.glScissor(x1, y1, x2 - x1, y2 - y1);
                quad(program, source, toTarget);
            }
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
        }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0);
    }

    @Override
    public void onDrawFrame(GL10 unused) {
        upload();
        uploadFilm();
        if (dark) {
            GLES20.glClearColor(0f, 0f, 0f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
            all = true;
            damaged = 0;
            return;
        }
        boolean refined = !slow || (all && measured);
        if (buffer != 0 && (all || damaged > 0)) {
            if (!measured && all && frames > 0) {
                GLES20.glFinish();
                long start = SystemClock.elapsedRealtime();
                for (int i = 0; i < 4; i++) {
                    compose(true);
                    GLES20.glFinish();
                }
                slow = SystemClock.elapsedRealtime() - start > 48;
                measured = true;
                android.util.Log.i("FluidU1", "filter " + (SystemClock.elapsedRealtime() - start) / 4f + " ms");
            } else {
                compose(refined);
                if (!refined) {
                    unrefined = true;
                    host.refineLater();
                }
            }
        }
        GLES20.glViewport(0, 0, windowWidth, windowHeight);
        if (width != windowWidth || height != windowHeight) {
            GLES20.glClearColor(0f, 0f, 0f, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);
        }
        GLES20.glViewport(left, windowHeight - top - height, width, height);
        if (buffer != 0) {
            quad(plain, target, toWindow);
        } else {
            quad(sharp != 0 ? sharp : plain, source, toWindow);
        }
        drawFilm();
        all = false;
        damaged = 0;
        drawn++;
    }
}
