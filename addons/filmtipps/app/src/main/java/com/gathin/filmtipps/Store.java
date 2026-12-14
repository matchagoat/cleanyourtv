package com.gathin.filmtipps;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The app's files, all in its own files dir. setup.sh writes the first three through FilesProvider:
 *
 *   tmdb_key.txt  the person's TMDB key
 *   services.txt  their streaming services, one per line (default: Netflix, Prime Video, YouTube, RTL+, Joyn)
 *   import.csv    a film list to fold into filme.csv on the next start, then deleted
 *   filme.csv     the person's list as the app keeps it, ratings from the remote included (setup.sh --export)
 *   titles.json   what TMDB said, by title, with when it was asked, so a start needs no network
 */
public final class Store {

    public static final String KEY = "tmdb_key.txt";
    public static final String SERVICES = "services.txt";
    public static final String IMPORT = "import.csv";
    public static final String LIST = "filme.csv";
    public static final String TITLES = "titles.json";

    /** The files setup.sh may write, read or delete. */
    public static final List<String> PUBLIC = Arrays.asList(KEY, SERVICES, IMPORT, LIST);

    public static final List<String> DEFAULT_SERVICES =
            Arrays.asList("Netflix", "Prime Video", "YouTube", "RTL+", "Joyn");

    private final File dir;

    public Store(File dir) {
        this.dir = dir;
    }

    public String key() {
        String k = read(KEY);
        return k == null ? "" : k.trim();
    }

    public List<String> services() {
        String s = read(SERVICES);
        if (s == null) return DEFAULT_SERVICES;
        List<String> out = new ArrayList<>();
        for (String line : s.split("[\\r\\n,]+")) if (!line.trim().isEmpty()) out.add(line.trim());
        return out.isEmpty() ? DEFAULT_SERVICES : out;
    }

    /** The list, with a pending import folded in (and the import file then removed). */
    public synchronized List<Entry> entries() {
        List<Entry> list = Entry.parseCsv(read(LIST));
        String imp = read(IMPORT);
        if (imp != null) {
            list = Entry.merge(list, Entry.parseCsv(imp));
            saveEntries(list);
            new File(dir, IMPORT).delete();
        }
        return list;
    }

    public synchronized void saveEntries(List<Entry> list) {
        write(LIST, Entry.toCsv(list));
    }

    /** Cached TMDB answers, by Title.key(), each with the time it was fetched. */
    public static final class Cached {
        public final Title title;
        public final long at;

        public Cached(Title title, long at) {
            this.title = title;
            this.at = at;
        }
    }

    public synchronized Map<String, Cached> titles() {
        Map<String, Cached> out = new HashMap<>();
        String s = read(TITLES);
        if (s == null) return out;
        try {
            JSONArray a = new JSONObject(s).optJSONArray("titles");
            if (a != null) for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                Title t = Title.fromJson(o);
                out.put(t.key(), new Cached(t, o.optLong("at")));
            }
        } catch (Exception e) {
            // A broken cache is only a cache: start over.
        }
        return out;
    }

    public synchronized void saveTitles(Map<String, Cached> titles) {
        try {
            JSONArray a = new JSONArray();
            for (Cached c : titles.values()) a.put(c.title.toJson().put("at", c.at));
            write(TITLES, new JSONObject().put("titles", a).toString());
        } catch (JSONException e) {
            // Nothing to save that can't be fetched again.
        }
    }

    String read(String name) {
        File f = new File(dir, name);
        if (!f.isFile()) return null;
        try (InputStream in = new FileInputStream(f)) {
            return Tmdb.read(in);
        } catch (IOException e) {
            return null;
        }
    }

    void write(String name, String text) {
        File tmp = new File(dir, name + ".tmp");
        try (OutputStream out = new FileOutputStream(tmp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            tmp.delete();
            return;
        }
        // Atomic, so a reboot mid-write never leaves half a list.
        if (!tmp.renameTo(new File(dir, name))) tmp.delete();
    }
}
