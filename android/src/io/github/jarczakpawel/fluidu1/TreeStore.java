package io.github.jarczakpawel.fluidu1;

import android.annotation.TargetApi;
import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.util.ArrayList;
import java.util.List;

@TargetApi(21)
final class TreeStore implements Store {
    static final String PROVIDER = "com.android.externalstorage.documents";
    private static final String[] COLUMNS = {Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED};
    private static final long SETTLE_MS = 12000;

    private final ContentResolver resolver;
    private final Uri tree;
    private final String base, title;
    private final Store direct;
    private volatile long changed = -SETTLE_MS;

    TreeStore(Context context, Uri tree, String title) {
        this.tree = tree;
        this.title = title;
        resolver = context.getContentResolver();
        base = DocumentsContract.getTreeDocumentId(tree);
        int cut = base.indexOf(':');
        File volume = base.startsWith("primary:") ? Places.memory() : Places.card(context);
        File root = volume == null ? null : new File(volume, base.substring(cut + 1));
        direct = root != null && Places.allowed(context) && root.list() != null
                ? new DirectStore(context, root, title) : null;
    }

    private Store settled() {
        return SystemClock.elapsedRealtime() - changed > SETTLE_MS ? direct : null;
    }

    private void changed() {
        changed = SystemClock.elapsedRealtime();
    }

    private Uri document(String path) throws IOException {
        for (String part : path.split("/")) {
            if (part.equals("..")) {
                throw new Failure(EACCES);
            }
        }
        String id = path.length() == 0 ? base : base + (base.endsWith(":") ? "" : "/") + path;
        return DocumentsContract.buildDocumentUriUsingTree(tree, id);
    }

    private static String parent(String path) {
        int cut = path.lastIndexOf('/');
        return cut < 0 ? "" : path.substring(0, cut);
    }

    private static String name(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private List<Entry> query(Uri uri) throws IOException {
        Cursor cursor;
        try {
            cursor = resolver.query(uri, COLUMNS, null, null, null);
        } catch (RuntimeException e) {
            throw new Failure(ENOENT);
        }
        if (cursor == null) {
            throw new Failure(ENOENT);
        }
        try {
            List<Entry> list = new ArrayList<Entry>(cursor.getCount());
            while (cursor.moveToNext()) {
                boolean folder = Document.MIME_TYPE_DIR.equals(cursor.getString(1));
                list.add(new Entry(cursor.getString(0), folder, folder ? 0 : cursor.getLong(2), cursor.getLong(3)));
            }
            return list;
        } finally {
            cursor.close();
        }
    }

    @Override
    public String title() {
        return title;
    }

    @Override
    public long[] space() {
        return direct == null ? new long[]{0, 0} : direct.space();
    }

    @Override
    public Entry stat(String path) throws IOException {
        Store direct = settled();
        if (direct != null) {
            return direct.stat(path);
        }
        List<Entry> found = query(document(path));
        if (found.isEmpty()) {
            throw new Failure(ENOENT);
        }
        return found.get(0);
    }

    @Override
    public List<Entry> list(String path) throws IOException {
        Store direct = settled();
        if (direct != null) {
            return direct.list(path);
        }
        return query(DocumentsContract.buildChildDocumentsUriUsingTree(tree,
                DocumentsContract.getDocumentId(document(path))));
    }

    private static String type(String name) {
        int dot = name.lastIndexOf('.');
        String type = dot < 0 ? null
                : MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase());
        return type == null ? "application/octet-stream" : type;
    }

    private Uri create(String path, String type) throws IOException {
        changed();
        try {
            Uri made = DocumentsContract.createDocument(resolver, document(parent(path)), type, name(path));
            if (made == null) {
                throw new Failure(EACCES);
            }
            return made;
        } catch (RuntimeException e) {
            throw new Failure(EACCES);
        }
    }

    @Override
    public Handle open(String path, boolean write, boolean create, boolean truncate, boolean exclusive)
            throws IOException {
        Store direct = settled();
        if (direct != null && !write && !create && !truncate) {
            return direct.open(path, false, false, false, false);
        }
        Uri uri = document(path);
        boolean exists = true;
        try {
            if (stat(path).folder) {
                throw new Failure(EISDIR);
            }
        } catch (Failure failure) {
            if (failure.code != ENOENT || !create) {
                throw failure;
            }
            exists = false;
        }
        if (exists && create && exclusive) {
            throw new Failure(EEXIST);
        }
        if (!exists) {
            uri = create(path, type(name(path)));
        }
        final ParcelFileDescriptor file;
        try {
            file = resolver.openFileDescriptor(uri, write ? "rw" : "r");
        } catch (FileNotFoundException e) {
            throw new Failure(EACCES);
        } catch (RuntimeException e) {
            throw new Failure(EACCES);
        }
        if (file == null) {
            throw new Failure(EIO);
        }
        if (write) {
            changed();
        }
        final FileInputStream in = new FileInputStream(file.getFileDescriptor());
        final FileOutputStream out = write ? new FileOutputStream(file.getFileDescriptor()) : null;
        if (truncate && exists && out != null) {
            out.getChannel().truncate(0);
        }
        return new Handle() {
            @Override
            public FileChannel read() {
                return in.getChannel();
            }

            @Override
            public FileChannel write() throws IOException {
                if (out == null) {
                    throw new Failure(EBADF);
                }
                changed();
                return out.getChannel();
            }

            @Override
            public void sync() throws IOException {
                file.getFileDescriptor().sync();
            }

            @Override
            public void close() throws IOException {
                if (out != null) {
                    changed();
                }
                file.close();
            }
        };
    }

    @Override
    public void truncate(String path, long size) throws IOException {
        Handle handle = open(path, true, false, false, false);
        try {
            handle.write().truncate(size);
        } finally {
            handle.close();
        }
    }

    private boolean exists(String path) throws IOException {
        try {
            stat(path);
            return true;
        } catch (Failure failure) {
            if (failure.code == ENOENT) {
                return false;
            }
            throw failure;
        }
    }

    @Override
    public void folder(String path) throws IOException {
        if (exists(path)) {
            throw new Failure(EEXIST);
        }
        create(path, Document.MIME_TYPE_DIR);
    }

    @Override
    public void delete(String path, boolean folder) throws IOException {
        if (stat(path).folder != folder) {
            throw new Failure(folder ? ENOTDIR : EISDIR);
        }
        if (folder && !list(path).isEmpty()) {
            throw new Failure(ENOTEMPTY);
        }
        changed();
        try {
            if (!DocumentsContract.deleteDocument(resolver, document(path))) {
                throw new Failure(EACCES);
            }
        } catch (RuntimeException e) {
            throw new Failure(EACCES);
        }
    }

    @Override
    public void rename(String from, String to) throws IOException {
        if (from.equals(to)) {
            return;
        }
        changed();
        if (from.equalsIgnoreCase(to)) {
            shift(from, to + ".part", false);
            shift(to + ".part", to, false);
            return;
        }
        if (exists(to)) {
            if (stat(to).folder) {
                throw new Failure(EEXIST);
            }
            delete(to, false);
        }
        String place = from;
        if (!parent(from).equals(parent(to))) {
            place = parent(to).length() == 0 ? name(from) : parent(to) + "/" + name(from);
            if (Build.VERSION.SDK_INT < 24 || exists(place)) {
                throw new Failure(EXDEV);
            }
            shift(from, place, true);
        }
        if (!place.equals(to)) {
            shift(place, to, false);
        }
    }

    private void shift(String from, String to, boolean move) throws IOException {
        Uri result;
        try {
            result = move ? move(document(from), document(parent(from)), document(parent(to)))
                    : DocumentsContract.renameDocument(resolver, document(from), name(to));
        } catch (FileNotFoundException e) {
            if (exists(to) && !exists(from)) {
                return;
            }
            throw new Failure(EIO);
        } catch (RuntimeException e) {
            throw new Failure(EXDEV);
        }
        if (result == null) {
            throw new Failure(EACCES);
        }
    }

    @TargetApi(24)
    private Uri move(Uri file, Uri from, Uri to) throws IOException {
        return DocumentsContract.moveDocument(resolver, file, from, to);
    }

    @Override
    public void time(String path, long time) {
    }
}
