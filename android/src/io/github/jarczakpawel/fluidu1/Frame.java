package io.github.jarczakpawel.fluidu1;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;

final class Frame {
    static final int RECTS = 32;
    final IntBuffer pixels = ByteBuffer.allocateDirect(Protocol.WIDTH * Protocol.HEIGHT * 4)
            .order(ByteOrder.nativeOrder()).asIntBuffer();
    final int[] x = new int[RECTS], y = new int[RECTS], w = new int[RECTS], h = new int[RECTS], at = new int[RECTS];
    int count;
}
