package io.github.jarczakpawel.fluidu1;

final class Protocol {
    static final int VERSION = 1;
    static final int HEADER = 8;
    static final int BLOCK = 16384;
    static final int PACKET = 512;
    static final int MAX_IO = 128 * 1024;
    static final int WIDTH = 480;
    static final int HEIGHT = 320;

    static final int NOP = 0;
    static final int TO_HELLO = 1;
    static final int TO_FRAME = 2;
    static final int TO_SCREEN = 3;
    static final int TO_FILE = 4;
    static final int TO_SOUND = 5;
    static final int TO_MIC = 6;
    static final int TO_BYE = 7;
    static final int TO_PING = 8;
    static final int TO_VIDEO = 9;
    static final int TO_COVER = 10;
    static final int TO_APP = 11;
    static final int TO_CAMERA = 12;

    static final int FROM_HELLO = 1;
    static final int FROM_ACK = 2;
    static final int FROM_TOUCH = 3;
    static final int FROM_VIEW = 4;
    static final int FROM_FILE = 5;
    static final int FROM_MIC = 6;
    static final int FROM_STATUS = 7;
    static final int FROM_WAKE = 8;
    static final int FROM_BYE = 9;
    static final int FROM_PONG = 10;
    static final int FROM_STORAGE = 11;
    static final int FROM_SOUND = 12;
    static final int FROM_LEVEL = 13;
    static final int FROM_APP = 14;
    static final int FROM_CAMERA = 15;

    static final int ACK_FRAME = 0;
    static final int ACK_VIDEO = 1;
    static final int ACK_COVER = 2;

    static final int UPDATES = 1;

    static final int HELLO_ARG = 0xa5;
    static final int HELLO_AUX = 0x5aa5;
    static final byte[] MAGIC = {'F', 'l', 'u', 'i', 'd', 'T', 'a', 'b', 'l', 'e', 't', 1};

    private Protocol() {
    }

    static int get16(byte[] b, int at) {
        return (b[at] & 255) | (b[at + 1] & 255) << 8;
    }

    static int get32(byte[] b, int at) {
        return (b[at] & 255) | (b[at + 1] & 255) << 8 | (b[at + 2] & 255) << 16 | b[at + 3] << 24;
    }

    static long get64(byte[] b, int at) {
        return (get32(b, at) & 0xffffffffL) | (long) get32(b, at + 4) << 32;
    }

    static void put16(byte[] b, int at, int v) {
        b[at] = (byte) v;
        b[at + 1] = (byte) (v >> 8);
    }

    static void put32(byte[] b, int at, int v) {
        b[at] = (byte) v;
        b[at + 1] = (byte) (v >> 8);
        b[at + 2] = (byte) (v >> 16);
        b[at + 3] = (byte) (v >> 24);
    }

    static void put64(byte[] b, int at, long v) {
        put32(b, at, (int) v);
        put32(b, at + 4, (int) (v >> 32));
    }

    static byte[] message(int type, int arg, int aux, int payload) {
        byte[] b = new byte[HEADER + payload];
        b[0] = (byte) type;
        b[1] = (byte) arg;
        put16(b, 2, aux);
        put32(b, 4, payload);
        return b;
    }
}
