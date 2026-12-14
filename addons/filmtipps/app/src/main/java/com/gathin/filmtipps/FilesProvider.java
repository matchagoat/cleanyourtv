package com.gathin.filmtipps;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/**
 * Lets setup.sh put the TMDB key, the services and a film list into the app's files dir, and read the list back.
 * Only the names in Store.PUBLIC, and only for callers holding WRITE_SECURE_SETTINGS (the adb shell), so no other
 * app can read the key or the ratings.
 *
 *   content write  --uri content://com.gathin.filmtipps.files/tmdb_key.txt < /data/local/tmp/key.txt
 *   content write  --uri content://com.gathin.filmtipps.files/import.csv   < /data/local/tmp/filme.csv
 *   content read   --uri content://com.gathin.filmtipps.files/filme.csv
 */
public class FilesProvider extends ContentProvider {

    private File file(Uri uri) throws FileNotFoundException {
        List<String> seg = uri.getPathSegments();
        if (getContext() == null || seg.size() != 1 || !Store.PUBLIC.contains(seg.get(0))) {
            throw new FileNotFoundException(String.valueOf(uri));
        }
        return new File(getContext().getFilesDir(), seg.get(0));
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = file(uri);
        if (mode.contains("w")) {
            return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_WRITE_ONLY
                    | ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_TRUNCATE);
        }
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        try {
            return file(uri).delete() ? 1 : 0;
        } catch (FileNotFoundException e) {
            return 0;
        }
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Cursor query(Uri uri, String[] p, String s, String[] a, String o) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
