package io.github.jarczakpawel.fluidu1;

import android.annotation.TargetApi;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.DocumentsContract;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

final class Places {
    private static final String[] CARDS = {"/storage/sdcard1", "/storage/extSdCard", "/mnt/extSdCard",
            "/mnt/external_sd", "/mnt/sdcard/external_sd", "/mnt/sdcard/extStorages/SdCard", "/mnt/sdcard-ext",
            "/mnt/sdcard1", "/mnt/sdcard2", "/mnt/ext_sdcard", "/mnt/emmc", "/Removable/MicroSD"};

    private Places() {
    }

    static File memory() {
        return Environment.getExternalStorageDirectory();
    }

    static boolean allowed(Context context) {
        return context.checkCallingOrSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    static File card(Context context) {
        if (Build.VERSION.SDK_INT >= 19) {
            File card = mounted(context);
            if (card != null || Build.VERSION.SDK_INT >= 23) {
                return card;
            }
        }
        List<String> paths = new ArrayList<String>();
        String declared = System.getenv("SECONDARY_STORAGE");
        if (declared != null) {
            for (String path : declared.split(":")) {
                paths.add(path);
            }
        }
        for (String path : CARDS) {
            paths.add(path);
        }
        long[] inside = DirectStore.space(memory());
        for (String path : paths) {
            File card = new File(path);
            if (path.length() > 0 && card.isDirectory() && card.canRead() && card.list() != null) {
                long[] space = DirectStore.space(card);
                if (space[0] > 0 && space[0] != inside[0]) {
                    return card;
                }
            }
        }
        return null;
    }

    @TargetApi(19)
    private static File mounted(Context context) {
        File[] folders = context.getExternalFilesDirs(null);
        for (int i = 1; folders != null && i < folders.length; i++) {
            if (folders[i] == null) {
                continue;
            }
            String path = folders[i].getPath();
            int cut = path.indexOf("/Android/data/");
            if (cut > 0 && DirectStore.space(folders[i])[0] > 0) {
                return new File(path.substring(0, cut));
            }
        }
        return null;
    }

    static boolean writable(File folder) {
        File probe = new File(folder, ".fluidu1");
        try {
            boolean made = probe.createNewFile();
            return probe.delete() || made;
        } catch (IOException e) {
            return false;
        }
    }

    @TargetApi(21)
    static Intent permission(Context context, File card) {
        Intent intent = null;
        if (Build.VERSION.SDK_INT >= 24) {
            intent = volume(context, card);
        }
        if (intent == null) {
            intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        }
        return intent.putExtra("android.content.extra.SHOW_ADVANCED", true)
                .putExtra("android.provider.extra.SHOW_ADVANCED", true);
    }

    @TargetApi(24)
    private static Intent volume(Context context, File card) {
        StorageManager manager = (StorageManager) context.getSystemService(Context.STORAGE_SERVICE);
        StorageVolume volume = manager == null ? null : manager.getStorageVolume(card);
        if (volume == null || volume.isPrimary()) {
            return null;
        }
        return Build.VERSION.SDK_INT >= 29 ? volume.createOpenDocumentTreeIntent() : volume.createAccessIntent(null);
    }

    static String title(Context context, String place) {
        if (place.length() == 0) {
            return "";
        }
        if (place.startsWith("content:")) {
            return tree(context, Uri.parse(place));
        }
        File file = new File(place);
        return file.equals(memory()) ? Words.text(context, R.string.storage_internal)
                : file.equals(card(context)) ? Words.text(context, R.string.storage_card) : file.getName();
    }

    @TargetApi(21)
    private static String tree(Context context, Uri tree) {
        String id = DocumentsContract.getTreeDocumentId(tree);
        String path = id.substring(id.indexOf(':') + 1);
        return path.length() == 0 ? Words.text(context, R.string.storage_card)
                : path.substring(path.lastIndexOf('/') + 1);
    }

    static Store open(Context context, String place) {
        String title = title(context, place);
        if (place.startsWith("content:")) {
            return Build.VERSION.SDK_INT >= 21 ? new TreeStore(context, Uri.parse(place), title) : null;
        }
        File root = new File(place);
        return allowed(context) && root.isDirectory() ? new DirectStore(context, root, title) : null;
    }
}
