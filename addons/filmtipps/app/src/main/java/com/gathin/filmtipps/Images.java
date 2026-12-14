package com.gathin.filmtipps;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Posters and backdrops from TMDB's image server: a small memory cache, a disk cache in the app's cache dir (the
 * system may clear it), and three download threads. Sized for TVs with 1 GB of RAM.
 */
final class Images {

    interface Done {
        void loaded(Bitmap b);
    }

    private final File dir;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final LruCache<String, Bitmap> memory = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    Images(File cacheDir) {
        dir = new File(cacheDir, "img");
        dir.mkdirs();
    }

    /** Sets the picture on the view once it is there, unless the view has been given another by then. */
    void into(ImageView view, String path, String size) {
        view.setTag(path);
        view.setImageDrawable(null);
        if (path == null) return;
        load(path, size, b -> {
            if (path.equals(view.getTag())) view.setImageBitmap(b);
        });
    }

    void load(String path, String size, Done done) {
        String url = Tmdb.IMAGES + size + path;
        Bitmap hit = memory.get(url);
        if (hit != null) {
            done.loaded(hit);
            return;
        }
        pool.execute(() -> {
            Bitmap b = fetch(url);
            if (b == null) return;
            memory.put(url, b);
            main.post(() -> done.loaded(b));
        });
    }

    void shutdown() {
        pool.shutdownNow();
    }

    /** Where a picture is kept on disk; PicksProvider hands these to Home, which may not go online. */
    static File file(File cacheDir, String url) {
        return new File(new File(cacheDir, "img"), Integer.toHexString(url.hashCode()) + ".jpg");
    }

    /**
     * The picture on disk, downloaded first if it isn't there yet; null when that fails. Blocking: call it off the
     * main thread. Used by the row, by the prefetch after a refresh and by PicksProvider when Home asks for one.
     */
    static File download(File cacheDir, String url) {
        File f = file(cacheDir, url);
        if (f.isFile()) return f;
        f.getParentFile().mkdirs();
        File tmp = new File(f.getParentFile(), f.getName() + "." + Thread.currentThread().getId() + ".tmp");
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(10_000);
            c.setReadTimeout(20_000);
            try {
                if (c.getResponseCode() != 200) return null;
                try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[16384];
                    for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
                }
            } finally {
                c.disconnect();
            }
            if (!tmp.renameTo(f) && !f.isFile()) return null;
            return f;
        } catch (IOException e) {
            return null;
        } finally {
            tmp.delete();
        }
    }

    private Bitmap fetch(String url) {
        File f = download(dir.getParentFile(), url);
        if (f == null) return null;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(f.getPath(), o);
    }
}
