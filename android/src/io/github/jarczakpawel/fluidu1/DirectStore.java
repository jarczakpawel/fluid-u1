package io.github.jarczakpawel.fluidu1;

import android.annotation.TargetApi;
import android.content.Context;
import android.media.MediaScannerConnection;
import android.os.Build;
import android.os.StatFs;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.List;

final class DirectStore implements Store {
    private final Context context;
    private final File root;
    private final String title;

    DirectStore(Context context, File root, String title) {
        this.context = context;
        this.root = root;
        this.title = title;
    }

    private File file(String path) throws IOException {
        for (String part : path.split("/")) {
            if (part.equals("..")) {
                throw new Failure(EACCES);
            }
        }
        return path.length() == 0 ? root : new File(root, path);
    }

    private static Entry entry(File file) {
        boolean folder = file.isDirectory();
        return new Entry(file.getName(), folder, folder ? 0 : file.length(), file.lastModified());
    }

    @Override
    public String title() {
        return title;
    }

    @Override
    public long[] space() {
        return space(root);
    }

    static long[] space(File root) {
        try {
            StatFs stat = new StatFs(root.getPath());
            if (Build.VERSION.SDK_INT >= 18) {
                return wide(stat);
            }
            long block = stat.getBlockSize() & 0xffffffffL;
            return new long[]{(stat.getBlockCount() & 0xffffffffL) * block,
                    (stat.getAvailableBlocks() & 0xffffffffL) * block};
        } catch (IllegalArgumentException e) {
            return new long[]{0, 0};
        }
    }

    @TargetApi(18)
    private static long[] wide(StatFs stat) {
        return new long[]{stat.getTotalBytes(), stat.getAvailableBytes()};
    }

    @Override
    public Entry stat(String path) throws IOException {
        File file = file(path);
        if (!file.exists()) {
            throw new Failure(ENOENT);
        }
        return entry(file);
    }

    @Override
    public List<Entry> list(String path) throws IOException {
        File folder = file(path);
        File[] files = folder.listFiles();
        if (files == null) {
            throw new Failure(!folder.exists() ? ENOENT : folder.isDirectory() ? EACCES : ENOTDIR);
        }
        List<Entry> list = new ArrayList<Entry>(files.length);
        for (File file : files) {
            list.add(entry(file));
        }
        return list;
    }

    @Override
    public Handle open(String path, final boolean write, boolean create, boolean truncate, boolean exclusive)
            throws IOException {
        final File file = file(path);
        boolean exists = file.exists();
        if (exists && file.isDirectory()) {
            throw new Failure(EISDIR);
        }
        if (!exists && !create) {
            throw new Failure(ENOENT);
        }
        if (exists && create && exclusive) {
            throw new Failure(EEXIST);
        }
        final RandomAccessFile random = new RandomAccessFile(file, write ? "rw" : "r");
        if (truncate && exists) {
            random.setLength(0);
        }
        return new Handle() {
            @Override
            public FileChannel read() {
                return random.getChannel();
            }

            @Override
            public FileChannel write() {
                return random.getChannel();
            }

            @Override
            public void sync() throws IOException {
                random.getFD().sync();
            }

            @Override
            public void close() throws IOException {
                random.close();
                if (write) {
                    scan(file);
                }
            }
        };
    }

    private void scan(File file) {
        MediaScannerConnection.scanFile(context, new String[]{file.getPath()}, null, null);
    }

    @Override
    public void truncate(String path, long size) throws IOException {
        File file = file(path);
        if (!file.exists()) {
            throw new Failure(ENOENT);
        }
        RandomAccessFile random = new RandomAccessFile(file, "rw");
        try {
            random.setLength(size);
        } finally {
            random.close();
        }
    }

    @Override
    public void folder(String path) throws IOException {
        File file = file(path);
        if (file.exists()) {
            throw new Failure(EEXIST);
        }
        if (!file.mkdir()) {
            throw new Failure(EACCES);
        }
    }

    @Override
    public void delete(String path, boolean folder) throws IOException {
        File file = file(path);
        if (!file.exists()) {
            throw new Failure(ENOENT);
        }
        if (folder != file.isDirectory()) {
            throw new Failure(folder ? ENOTDIR : EISDIR);
        }
        if (!file.delete()) {
            String[] left = folder ? file.list() : null;
            throw new Failure(left != null && left.length > 0 ? ENOTEMPTY : EACCES);
        }
        if (!folder) {
            scan(file);
        }
    }

    @Override
    public void rename(String from, String to) throws IOException {
        File source = file(from), target = file(to);
        if (!source.exists()) {
            throw new Failure(ENOENT);
        }
        if (!source.renameTo(target)) {
            throw new Failure(target.isDirectory() ? ENOTEMPTY : EACCES);
        }
        scan(source);
        scan(target);
    }

    @Override
    public void time(String path, long time) throws IOException {
        File file = file(path);
        if (!file.exists()) {
            throw new Failure(ENOENT);
        }
        file.setLastModified(time);
    }
}
