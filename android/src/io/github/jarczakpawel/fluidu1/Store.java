package io.github.jarczakpawel.fluidu1;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.util.List;

interface Store {
    int ENOENT = 2, EIO = 5, EBADF = 9, EACCES = 13, EEXIST = 17, EXDEV = 18, ENOTDIR = 20, EISDIR = 21, EINVAL = 22,
            ENOSPC = 28, EROFS = 30, ENOSYS = 38, ENOTEMPTY = 39;

    final class Failure extends IOException {
        final int code;

        Failure(int code) {
            this.code = code;
        }
    }

    final class Entry {
        final String name;
        final boolean folder;
        final long size, time;

        Entry(String name, boolean folder, long size, long time) {
            this.name = name;
            this.folder = folder;
            this.size = size;
            this.time = time;
        }
    }

    interface Handle {
        FileChannel read() throws IOException;

        FileChannel write() throws IOException;

        void sync() throws IOException;

        void close() throws IOException;
    }

    String title();

    long[] space();

    Entry stat(String path) throws IOException;

    List<Entry> list(String path) throws IOException;

    Handle open(String path, boolean write, boolean create, boolean truncate, boolean exclusive) throws IOException;

    void truncate(String path, long size) throws IOException;

    void folder(String path) throws IOException;

    void delete(String path, boolean folder) throws IOException;

    void rename(String from, String to) throws IOException;

    void time(String path, long time) throws IOException;
}
