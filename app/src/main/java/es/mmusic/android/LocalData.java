package es.mmusic.android;

import android.content.Context;

import java.io.File;
import java.io.IOException;

/** Everything the app keeps on the phone about the server it uses. */
final class LocalData {
    private LocalData() {}

    /**
     * Deletes the connection and its password, the queue, the listening history, recent searches, saved previews
     * and cached covers. The data saving setting belongs to the phone, not to the server, and stays.
     */
    static void forget(Context context) throws Exception {
        new ConnectionStore(context).forget();
        if (!context.getSharedPreferences("library", Context.MODE_PRIVATE).edit().clear().commit()) {
            throw new IOException("No se pudieron borrar los datos de la biblioteca.");
        }
        deleteContents(context.getNoBackupFilesDir());
        // Only the app's own cache: the system keeps compiled code next to it.
        File covers = new File(context.getCacheDir(), "artwork");
        deleteContents(covers);
        covers.delete();
    }

    private static void deleteContents(File directory) throws IOException {
        File[] children = directory.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) deleteContents(child);
            if (!child.delete() && child.exists()) throw new IOException("No se pudo borrar " + child.getName());
        }
    }
}
