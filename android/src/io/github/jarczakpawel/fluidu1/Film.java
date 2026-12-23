package io.github.jarczakpawel.fluidu1;

import java.nio.ByteBuffer;

final class Film {
    static final int ROOM = Protocol.WIDTH * Protocol.HEIGHT * 3 / 2;
    final ByteBuffer pixels = ByteBuffer.allocateDirect(ROOM);
    final int[] place = new int[4];
    int width, height, matrix, range;
}
