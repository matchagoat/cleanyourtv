package com.gathin.filmtipps;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * The few TMDB calls the app makes, over HTTPS, with the person's own free key (an "API key" or the longer "API
 * read access token"; both work). Nothing else is sent: no account, no device id.
 *
 * This product uses the TMDB API but is not endorsed or certified by TMDB. Streaming data: JustWatch.
 */
public final class Tmdb {

    static final String API = "https://api.themoviedb.org/3";
    public static final String IMAGES = "https://image.tmdb.org/t/p/";

    private final String key;
    private final String language;
    private final String region;

    public Tmdb(String key, String language, String region) {
        this.key = key.trim();
        this.language = language;
        this.region = region;
    }

    public String region() {
        return region;
    }

    /** The best match for a title from the person's list, or null. Year helps: "Superbad" 2007, not a namesake. */
    public Title search(String title, int year, String type) throws IOException {
        String yearParam = year <= 0 ? "" : (Title.MOVIE.equals(type) ? "&year=" : "&first_air_date_year=") + year;
        JSONObject o = get("/search/" + type + "?query=" + enc(title) + yearParam + "&include_adult=false");
        Title t = best(o, type, title);
        if (t == null && year > 0) {
            // A year off by one (German release, festival date) is common: try again without it.
            t = best(get("/search/" + type + "?query=" + enc(title) + "&include_adult=false"), type, title);
        }
        return t;
    }

    static Title best(JSONObject o, String type, String asked) {
        JSONArray r = o.optJSONArray("results");
        if (r == null || r.length() == 0) return null;
        String want = Provider.norm(asked);
        // An exact title match beats a more popular near-match; otherwise TMDB's own order.
        for (int i = 0; i < r.length(); i++) {
            JSONObject x = r.optJSONObject(i);
            if (x == null) continue;
            String a = Provider.norm(x.optString("title", x.optString("name", "")));
            String b = Provider.norm(x.optString("original_title", x.optString("original_name", "")));
            if (a.equals(want) || b.equals(want)) return Title.fromListItem(x, type);
        }
        JSONObject first = r.optJSONObject(0);
        return first == null ? null : Title.fromListItem(first, type);
    }

    /** Everything the algorithm and the screen need about one title, in one request. */
    public Title details(String type, int id) throws IOException {
        JSONObject o = get("/" + type + "/" + id
                + "?append_to_response=keywords,credits,recommendations,similar,watch/providers");
        return Title.fromDetails(o, type, region);
    }

    JSONObject get(String path) throws IOException {
        boolean bearer = key.length() > 40;
        String url = API + path + (path.contains("?") ? "&" : "?") + "language=" + language
                + (bearer ? "" : "&api_key=" + enc(key));
        for (int attempt = 0; ; attempt++) {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(10_000);
            c.setReadTimeout(15_000);
            c.setRequestProperty("Accept", "application/json");
            if (bearer) c.setRequestProperty("Authorization", "Bearer " + key);
            try {
                int code = c.getResponseCode();
                if (code == 429 && attempt < 3) {
                    sleep(1000L * (attempt + 1));
                    continue;
                }
                if (code == 401) throw new IOException("TMDB-Schlüssel ungültig (401)");
                if (code != 200) throw new IOException("TMDB antwortet " + code);
                try (InputStream in = c.getInputStream()) {
                    return new JSONObject(read(in));
                } catch (JSONException e) {
                    throw new IOException("TMDB-Antwort unlesbar", e);
                }
            } finally {
                c.disconnect();
            }
        }
    }

    static String read(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        for (int n; (n = in.read(buf)) > 0; ) b.write(buf, 0, n);
        return b.toString(StandardCharsets.UTF_8.name());
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new AssertionError(e);
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
