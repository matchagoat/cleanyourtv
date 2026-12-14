package com.gathin.filmtipps;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * The recommendations for a launcher's Home rows, read-only, from the cache: it never goes online.
 *
 *   content://com.gathin.filmtipps.picks/picks                       every pick, best first ("Für dich überall")
 *   content://com.gathin.filmtipps.picks/picks?provider=Netflix      only those streaming there ("Für dich bei Netflix")
 *   content://com.gathin.filmtipps.picks/picks?package=com.netflix.ninja   the same, by the TV app's package
 *   content://com.gathin.filmtipps.picks/picks?mine=1                only on the person's own services
 *   &limit=20                                                        at most that many rows (default 40)
 *
 *   content://com.gathin.filmtipps.picks/image/w342/<path>         a poster or backdrop this app has already
 *                                                                  downloaded (the *_uri columns), so a launcher
 *                                                                  without network can show it; one not cached yet
 *                                                                  is fetched by this app first (blocking, up to
 *                                                                  ~30 s); FileNotFoundException when offline
 *
 * Columns: see {@link #COLUMNS}. One row per pick. providers and packages are joined with "|"; packages are the
 * installed TV apps for those services, in the same order, empty where none is installed. open_intent is an
 * intent URI (Intent.parseUri(s, Intent.URI_INTENT_SCHEME)) that opens this app on the title's panel.
 * The provider calls notifyChange on content://com.gathin.filmtipps.picks/picks whenever the list changes.
 *
 * Exported without a permission, as the launcher has no way to hold one: it holds only what Home shows anyway,
 * no key and no ratings.
 */
public class PicksProvider extends ContentProvider {

    public static final String AUTHORITY = "com.gathin.filmtipps.picks";
    public static final Uri PICKS = Uri.parse("content://" + AUTHORITY + "/picks");

    static final String[] COLUMNS = {
            "_id", "rank", "tmdb_id", "type", "title", "year", "reason", "overview", "rating", "on_watchlist",
            "poster_url", "backdrop_url", "poster_uri", "backdrop_uri", "providers", "packages", "mine", "open_intent",
    };

    private List<Recommender.Pick> cached;
    private long cachedStamp = -1;

    public static void changed(Context c) {
        c.getContentResolver().notifyChange(PICKS, null);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        Context c = getContext();
        if (c == null || !"picks".equals(uri.getLastPathSegment())) return null;
        String provider = uri.getQueryParameter("provider");
        String pkg = uri.getQueryParameter("package");
        boolean mine = "1".equals(uri.getQueryParameter("mine"));
        int limit = 40;
        try {
            if (uri.getQueryParameter("limit") != null) limit = Integer.parseInt(uri.getQueryParameter("limit"));
        } catch (NumberFormatException e) {
            // keep 40
        }
        Store store = new Store(c.getFilesDir());
        List<String> services = store.services();
        Apps apps = new Apps(c);
        MatrixCursor out = new MatrixCursor(COLUMNS);
        int rank = 0;
        for (Recommender.Pick p : picks(c, store)) {
            if (rank >= limit) break;
            List<String> names = new ArrayList<>();
            List<String> pkgs = new ArrayList<>();
            boolean match = provider == null && pkg == null;
            boolean isMine = false;
            for (Provider pr : p.title.providers) {
                String app = apps.packageFor(pr);
                names.add(pr.name);
                pkgs.add(app == null ? "" : app);
                if (provider != null && (pr.isOneOf(java.util.Collections.singletonList(provider))
                        || Provider.norm(provider).contains(Provider.family(pr.name)))) match = true;
                if (pkg != null && pkg.equals(app)) match = true;
                if (pr.isOneOf(services)) isMine = true;
            }
            if (!match || mine && !isMine) continue;
            Title t = p.title;
            Intent open = new Intent(c, MainActivity.class).putExtra(MainActivity.EXTRA_TITLE, t.key())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            out.addRow(new Object[] {
                    rank, rank, t.id, t.type, t.name, t.year, p.reason, t.overview, t.voteAverage,
                    p.onWatchlist ? 1 : 0,
                    t.poster == null ? null : Tmdb.IMAGES + "w342" + t.poster,
                    t.backdrop == null ? null : Tmdb.IMAGES + "w1280" + t.backdrop,
                    t.poster == null ? null : "content://" + AUTHORITY + "/image/w342" + t.poster,
                    // No backdrop on TMDB: the poster, so a 16:9 card still has a picture to crop.
                    t.backdrop != null ? "content://" + AUTHORITY + "/image/w780" + t.backdrop
                            : t.poster == null ? null : "content://" + AUTHORITY + "/image/w342" + t.poster,
                    String.join("|", names), String.join("|", pkgs), isMine ? 1 : 0,
                    open.toUri(Intent.URI_INTENT_SCHEME),
            });
            rank++;
        }
        out.setNotificationUri(c.getContentResolver(), PICKS);
        return out;
    }

    /** Ranked once per change of the list or the cache, not per query: Home asks often. */
    private synchronized List<Recommender.Pick> picks(Context c, Store store) {
        long stamp = new File(c.getFilesDir(), Store.TITLES).lastModified() * 31
                + new File(c.getFilesDir(), Store.LIST).lastModified();
        if (cached == null || stamp != cachedStamp) {
            cached = new Engine(store).rank(false);
            cachedStamp = stamp;
        }
        return cached;
    }

    @Override
    public android.os.ParcelFileDescriptor openFile(Uri uri, String mode) throws java.io.FileNotFoundException {
        List<String> seg = uri.getPathSegments();
        Context c = getContext();
        // image / size / file name: only TMDB's own sizes and plain file names, nothing that walks out of the cache.
        if (c == null || !"r".equals(mode) || seg.size() != 3 || !"image".equals(seg.get(0))
                || !seg.get(1).matches("w342|w780|w1280") || !seg.get(2).matches("[A-Za-z0-9_-]+\\.(jpg|png)")) {
            throw new java.io.FileNotFoundException(String.valueOf(uri));
        }
        // Not downloaded yet (the app was closed before its prefetch, or the cache was cleared): fetch it now. This
        // runs in this app, which may go online, on a binder thread; Home itself stays offline.
        File f = Images.download(c.getCacheDir(), Tmdb.IMAGES + seg.get(1) + "/" + seg.get(2));
        if (f == null) throw new java.io.FileNotFoundException("not available: " + uri);
        return android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public boolean onCreate() { return true; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
}
