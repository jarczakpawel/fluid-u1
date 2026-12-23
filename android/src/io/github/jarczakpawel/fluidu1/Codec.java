package io.github.jarczakpawel.fluidu1;

import java.util.Arrays;

final class Codec {
    private static final int OPAQUE = 0xff000000;
    private final int[] index = new int[64];

    int decode(byte[] in, int at, int end, int[] out, int from, int width, int count) {
        final int[] seen = index;
        Arrays.fill(seen, OPAQUE);
        int pixel = OPAQUE;
        int i = from;
        final int stop = from + count;
        while (i < stop && at < end) {
            int tag = in[at++];
            if (tag >= 0) {
                if (tag < 0x40) {
                    pixel = seen[tag];
                    out[i++] = pixel;
                    continue;
                }
                pixel = OPAQUE | (pixel + ((tag & 3) - 2 << 16) & 0xff0000)
                        | (pixel + ((tag >> 2 & 3) - 2 << 8) & 0xff00) | (pixel + (tag >> 4 & 3) - 2 & 0xff);
            } else if (tag < -64) {
                int green = (tag & 0x3f) - 32;
                int rest = in[at++];
                pixel = OPAQUE | (pixel + (green + (rest & 15) - 8 << 16) & 0xff0000)
                        | (pixel + (green << 8) & 0xff00) | (pixel + green + (rest >> 4 & 15) - 8 & 0xff);
            } else if (tag < -32 || tag == -4) {
                int n = (tag & 31) + 1;
                if (tag == -4) {
                    n = ((in[at] & 255) | (in[at + 1] & 255) << 8) + 1;
                    at += 2;
                }
                n = Math.min(n, stop - i);
                if (n < 12) {
                    for (int k = i + n; i < k; i++) {
                        out[i] = pixel;
                    }
                } else {
                    Arrays.fill(out, i, i + n, pixel);
                    i += n;
                }
                continue;
            } else if (tag < -4 || tag == -3) {
                int n = (tag & 31) + 1;
                if (tag == -3) {
                    n = ((in[at] & 255) | (in[at + 1] & 255) << 8) + 1;
                    at += 2;
                }
                n = Math.min(n, stop - i);
                if (i - width < from) {
                    return -1;
                }
                if (n < 12) {
                    for (int k = i + n; i < k; i++) {
                        out[i] = out[i - width];
                    }
                } else {
                    System.arraycopy(out, i - width, out, i, n);
                    i += n;
                }
                pixel = out[i - 1];
                continue;
            } else {
                int n = 1;
                if (tag == -1) {
                    n = Math.min((in[at++] & 255) + 1, stop - i);
                }
                while (--n > 0) {
                    int r = in[at] & 255, g = in[at + 1] & 255, b = in[at + 2] & 255;
                    at += 3;
                    pixel = OPAQUE | b << 16 | g << 8 | r;
                    seen[r * 3 + g * 5 + b * 7 & 63] = pixel;
                    out[i++] = pixel;
                }
                pixel = OPAQUE | (in[at + 2] & 255) << 16 | (in[at + 1] & 255) << 8 | in[at] & 255;
                at += 3;
            }
            seen[(pixel & 255) * 3 + (pixel >> 8 & 255) * 5 + (pixel >> 16 & 255) * 7 & 63] = pixel;
            out[i++] = pixel;
        }
        return i == stop && at == end ? at : -1;
    }
}
