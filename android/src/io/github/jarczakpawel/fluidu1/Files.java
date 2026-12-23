package io.github.jarczakpawel.fluidu1;

import android.content.Context;
import android.os.Process;
import android.util.SparseArray;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;

final class Files {
    private static final int STAT = 1, LIST = 2, OPEN = 3, READ = 4, WRITE = 5, CLOSE = 6, SYNC = 7, TRUNCATE = 8,
            FOLDER = 9, DELETE = 10, REMOVE = 11, RENAME = 12, TIME = 13, SPACE = 14;
    private static final int REPLY = Protocol.HEADER + 8, ATTRIBUTES = 17, THREADS = 3;

    private final Context context;
    private final Link link;
    private final SparseArray<Store.Handle> handles = new SparseArray<Store.Handle>();
    private LinkedBlockingQueue<byte[]> work;
    private volatile Store store;
    private String shared = "";
    private int serial;

    Files(Context context, Link link) {
        this.context = context;
        this.link = link;
    }

    synchronized void start() {
        String place = new Options(context).storage();
        if (link.state() != Link.ONLINE || (work != null && place.equals(shared))) {
            return;
        }
        stop();
        if (place.length() == 0) {
            announce(null);
            return;
        }
        Store store = Places.open(context, place);
        announce(null);
        if (store == null) {
            return;
        }
        this.store = store;
        shared = place;
        final LinkedBlockingQueue<byte[]> queue = new LinkedBlockingQueue<byte[]>();
        work = queue;
        for (int i = 0; i < THREADS; i++) {
            new Thread("files") {
                @Override
                public void run() {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_DEFAULT);
                    serve(queue);
                }
            }.start();
        }
        announce(store);
    }

    synchronized void stop() {
        if (work != null) {
            work.clear();
            for (int i = 0; i < THREADS; i++) {
                work.add(new byte[0]);
            }
            work = null;
        }
        store = null;
        shared = "";
        synchronized (handles) {
            for (int i = 0; i < handles.size(); i++) {
                try {
                    handles.valueAt(i).close();
                } catch (IOException ignored) {
                    continue;
                }
            }
            handles.clear();
        }
    }

    boolean active() {
        return store != null;
    }

    private void announce(Store store) {
        long[] space = store == null ? new long[]{0, 0} : store.space();
        byte[] name = bytes(store == null ? "" : store.title());
        byte[] b = Protocol.message(Protocol.FROM_STORAGE, store == null ? 0 : 1, 0, 17 + name.length);
        Protocol.put64(b, 8, space[0]);
        Protocol.put64(b, 16, space[1]);
        System.arraycopy(name, 0, b, 24, name.length);
        link.send(b);
    }

    void request(byte[] data, int at, int size, int operation) {
        LinkedBlockingQueue<byte[]> queue = work;
        byte[] job = link.borrow(size + 4);
        Protocol.put16(job, 0, operation);
        System.arraycopy(data, at, job, 4, size);
        Protocol.put16(job, 2, 0);
        if (queue != null) {
            sizes(job, size);
            queue.add(job);
        } else {
            reply(Protocol.get32(job, 4), Store.EIO);
        }
    }

    private static void sizes(byte[] job, int size) {
        job[2] = (byte) size;
        job[3] = (byte) (size >> 8);
        job[1] = (byte) (size >> 16);
    }

    private static int size(byte[] job) {
        return (job[2] & 255) | (job[3] & 255) << 8 | (job[1] & 255) << 16;
    }

    private void serve(LinkedBlockingQueue<byte[]> queue) {
        while (true) {
            byte[] job;
            try {
                job = queue.take();
            } catch (InterruptedException e) {
                return;
            }
            if (job.length == 0) {
                return;
            }
            int id = Protocol.get32(job, 4);
            try {
                run(job[0] & 255, id, job, 8, 4 + size(job));
            } catch (Store.Failure failure) {
                reply(id, failure.code);
            } catch (IOException e) {
                reply(id, code(e));
            } catch (RuntimeException e) {
                reply(id, Store.EIO);
            }
            link.give(job);
        }
    }

    private static int code(IOException e) {
        String text = String.valueOf(e.getMessage()) + e.getCause();
        return text.contains("ENOSPC") || text.contains("No space") ? Store.ENOSPC
                : text.contains("EROFS") || text.contains("Read-only") ? Store.EROFS
                : text.contains("EACCES") || text.contains("EPERM") || text.contains("denied") ? Store.EACCES
                : text.contains("ENOENT") || text.contains("No such") ? Store.ENOENT : Store.EIO;
    }

    private static byte[] bytes(String text) {
        try {
            return text.getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return new byte[0];
        }
    }

    private static String text(byte[] b, int at, int end) throws IOException {
        int stop = at;
        while (stop < end && b[stop] != 0) {
            stop++;
        }
        return new String(b, at, stop - at, "UTF-8");
    }

    private byte[] answer(int id, int payload) {
        byte[] b = link.borrow(REPLY + payload + Protocol.HEADER);
        b[0] = Protocol.FROM_FILE;
        b[1] = 0;
        Protocol.put16(b, 2, 0);
        Protocol.put32(b, 4, 8 + payload);
        Protocol.put32(b, 8, id);
        Protocol.put32(b, 12, 0);
        return b;
    }

    private void reply(int id, int code) {
        byte[] b = answer(id, 0);
        Protocol.put32(b, 12, code);
        link.send(b);
    }

    private static void attributes(byte[] b, int at, Store.Entry entry) {
        b[at] = (byte) (entry.folder ? 1 : 0);
        Protocol.put64(b, at + 1, entry.size);
        Protocol.put64(b, at + 9, entry.time);
    }

    private void reply(int id, Store.Entry entry) {
        byte[] b = answer(id, ATTRIBUTES);
        attributes(b, REPLY, entry);
        link.send(b);
    }

    private Store.Handle handle(int number) throws IOException {
        synchronized (handles) {
            Store.Handle handle = handles.get(number);
            if (handle == null) {
                throw new Store.Failure(Store.EBADF);
            }
            return handle;
        }
    }

    private void run(int operation, int id, byte[] b, int at, int end) throws IOException {
        Store store = this.store;
        if (store == null) {
            throw new Store.Failure(Store.EIO);
        }
        switch (operation) {
            case STAT:
                reply(id, store.stat(text(b, at, end)));
                break;
            case LIST:
                list(id, store.list(text(b, at, end)));
                break;
            case OPEN: {
                int flags = Protocol.get32(b, at);
                String path = text(b, at + 4, end);
                Store.Handle handle = store.open(path, (flags & 1) != 0, (flags & 2) != 0, (flags & 4) != 0,
                        (flags & 8) != 0);
                int number;
                synchronized (handles) {
                    number = ++serial;
                    handles.put(number, handle);
                }
                byte[] answer = answer(id, 4 + ATTRIBUTES);
                Protocol.put32(answer, REPLY, number);
                attributes(answer, REPLY + 4, store.stat(path));
                link.send(answer);
                break;
            }
            case READ: {
                int size = Math.min(Protocol.get32(b, at + 12), Protocol.MAX_IO), got = 0;
                long from = Protocol.get64(b, at + 4);
                FileChannel channel = handle(Protocol.get32(b, at)).read();
                byte[] answer = answer(id, size);
                ByteBuffer room = ByteBuffer.wrap(answer, REPLY, size);
                while (got < size) {
                    int n = channel.read(room, from + got);
                    if (n <= 0) {
                        break;
                    }
                    got += n;
                }
                Protocol.put32(answer, 4, 8 + got);
                link.send(answer);
                break;
            }
            case WRITE: {
                long to = Protocol.get64(b, at + 4);
                FileChannel channel = handle(Protocol.get32(b, at)).write();
                ByteBuffer data = ByteBuffer.wrap(b, at + 12, end - at - 12);
                int size = data.remaining(), done = 0;
                while (done < size) {
                    int n = channel.write(data, to + done);
                    if (n <= 0) {
                        throw new Store.Failure(Store.ENOSPC);
                    }
                    done += n;
                }
                byte[] answer = answer(id, 4);
                Protocol.put32(answer, REPLY, done);
                link.send(answer);
                break;
            }
            case CLOSE: {
                int number = Protocol.get32(b, at);
                Store.Handle handle = handle(number);
                synchronized (handles) {
                    handles.remove(number);
                }
                handle.close();
                reply(id, 0);
                break;
            }
            case SYNC:
                handle(Protocol.get32(b, at)).sync();
                reply(id, 0);
                break;
            case TRUNCATE:
                store.truncate(text(b, at + 8, end), Protocol.get64(b, at));
                reply(id, store.stat(text(b, at + 8, end)));
                break;
            case TIME: {
                long time = Protocol.get64(b, at);
                store.time(text(b, at + 8, end), time == 0 ? System.currentTimeMillis() : time);
                reply(id, store.stat(text(b, at + 8, end)));
                break;
            }
            case FOLDER:
                store.folder(text(b, at, end));
                reply(id, store.stat(text(b, at, end)));
                break;
            case DELETE:
            case REMOVE:
                store.delete(text(b, at, end), operation == REMOVE);
                reply(id, 0);
                break;
            case RENAME: {
                String from = text(b, at, end);
                store.rename(from, text(b, at + bytes(from).length + 1, end));
                reply(id, 0);
                break;
            }
            case SPACE: {
                long[] space = store.space();
                byte[] answer = answer(id, 16);
                Protocol.put64(answer, REPLY, space[0]);
                Protocol.put64(answer, REPLY + 8, space[1]);
                link.send(answer);
                break;
            }
            default:
                throw new Store.Failure(Store.ENOSYS);
        }
    }

    private void list(int id, List<Store.Entry> entries) {
        byte[] part = answer(id, 65536);
        int at = REPLY;
        for (Store.Entry entry : entries) {
            byte[] name = bytes(entry.name);
            if (name.length > 255) {
                continue;
            }
            if (at + ATTRIBUTES + 2 + name.length > REPLY + 65536) {
                Protocol.put32(part, 4, at - Protocol.HEADER);
                Protocol.put32(part, 12, 0x10000);
                link.send(part);
                part = answer(id, 65536);
                at = REPLY;
            }
            attributes(part, at, entry);
            Protocol.put16(part, at + ATTRIBUTES, name.length);
            System.arraycopy(name, 0, part, at + ATTRIBUTES + 2, name.length);
            at += ATTRIBUTES + 2 + name.length;
        }
        Protocol.put32(part, 4, at - Protocol.HEADER);
        link.send(part);
    }
}
