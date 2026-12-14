package com.gathin.filmtipps;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One line of the person's own film list (filme.csv): a title they rated, dropped, put on the watchlist or don't
 * want. The file is plain CSV so it can go to and from a spreadsheet:
 *
 *   title,year,type,status,rating,tmdb_id
 *   Superbad,2007,movie,gesehen,10,8363
 *   Pineapple Express,2008,movie,watchlist,,
 *
 * status is gesehen, watchlist, abgebrochen or nein (seen, watchlist, dropped, skip also work). rating is a number,
 * usually 1 to 10; 11 is allowed for the very best. tmdb_id may be empty: the app looks the title up and fills it.
 */
public final class Entry {

    public static final String SEEN = "gesehen";
    public static final String WATCHLIST = "watchlist";
    public static final String DROPPED = "abgebrochen";
    public static final String SKIP = "nein";

    public static final String HEADER = "title,year,type,status,rating,tmdb_id";

    public String title;
    public int year;
    public String type = Title.MOVIE;
    public String status = SEEN;
    /** 0 when not rated. */
    public double rating;
    public int tmdbId;

    public Entry(String title, int year, String type, String status, double rating, int tmdbId) {
        this.title = title;
        this.year = year;
        this.type = type;
        this.status = status;
        this.rating = rating;
        this.tmdbId = tmdbId;
    }

    public String key() {
        return tmdbId > 0 ? type + ":" + tmdbId : type + "?" + Provider.norm(title) + "/" + year;
    }

    /** True for a title the person has already had: it is never recommended again. */
    public boolean isDone() {
        return !WATCHLIST.equals(status);
    }

    /**
     * How much this entry pulls the taste profile toward (or away from) titles like it, about -1 to +1.3. A 10 is
     * +1, a 6.5 is neutral, a 3 is -1. A title dropped part way is a clear no; one on the watchlist a light yes.
     */
    public double weight() {
        switch (status) {
            case DROPPED: return -0.8;
            case SKIP: return -0.5;
            case WATCHLIST: return 0.3;
            default:
                if (rating <= 0) return 0.4;
                return Math.max(-1.2, Math.min(1.4, (rating - 6.5) / 3.5));
        }
    }

    static String status(String s) {
        String n = s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
        switch (n) {
            case "watchlist": case "merkliste": case "w": return WATCHLIST;
            case "abgebrochen": case "dropped": return DROPPED;
            case "nein": case "skip": case "kein interesse": return SKIP;
            default: return SEEN;
        }
    }

    // --- CSV ---

    public static List<Entry> parseCsv(String text) {
        List<Entry> out = new ArrayList<>();
        if (text == null) return out;
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        int cTitle = 0, cYear = 1, cType = 2, cStatus = 3, cRating = 4, cId = 5;
        boolean first = true;
        for (String line : lines) {
            if (line.trim().isEmpty() || line.trim().startsWith("#")) continue;
            List<String> f = fields(line);
            // A header row, if there is one, may put the columns in any order.
            if (first && isHeader(f)) {
                first = false;
                cTitle = cYear = cType = cStatus = cRating = cId = -1;
                for (int c = 0; c < f.size(); c++) {
                    switch (f.get(c).trim().replace("\uFEFF", "").toLowerCase(Locale.ROOT)) {
                        case "title": cTitle = c; break;
                        case "year": cYear = c; break;
                        case "type": cType = c; break;
                        case "status": cStatus = c; break;
                        case "rating": cRating = c; break;
                        case "tmdb_id": cId = c; break;
                        default: break;
                    }
                }
                continue;
            }
            first = false;
            String title = get(f, cTitle).trim();
            if (title.isEmpty()) continue;
            String type = get(f, cType).trim().toLowerCase(Locale.ROOT);
            if (type.equals("serie") || type.equals("series") || type.equals("show")) type = Title.TV;
            if (!Title.TV.equals(type)) type = Title.MOVIE;
            out.add(new Entry(title, (int) num(get(f, cYear)), type, status(get(f, cStatus)), num(get(f, cRating)),
                    (int) num(get(f, cId))));
        }
        return out;
    }

    private static boolean isHeader(List<String> f) {
        for (String c : f) if (c.trim().replace("\uFEFF", "").equalsIgnoreCase("title")) return true;
        return false;
    }

    public static String toCsv(List<Entry> entries) {
        StringBuilder b = new StringBuilder(HEADER).append('\n');
        for (Entry e : entries) {
            b.append(quote(e.title)).append(',')
                    .append(e.year > 0 ? String.valueOf(e.year) : "").append(',')
                    .append(e.type).append(',')
                    .append(e.status).append(',')
                    .append(e.rating > 0 ? fmt(e.rating) : "").append(',')
                    .append(e.tmdbId > 0 ? String.valueOf(e.tmdbId) : "").append('\n');
        }
        return b.toString();
    }

    /**
     * Folds an imported list into the one on the TV. A title in both keeps the import's status and rating (the
     * import is what the person just edited); titles only on the TV stay.
     */
    public static List<Entry> merge(List<Entry> onTv, List<Entry> imported) {
        List<Entry> out = new ArrayList<>(onTv);
        for (Entry in : imported) {
            Entry match = null;
            for (Entry have : out) if (same(have, in)) { match = have; break; }
            if (match == null) {
                out.add(in);
            } else {
                match.status = in.status;
                match.rating = in.rating;
                if (in.year > 0) match.year = in.year;
                if (in.tmdbId > 0) match.tmdbId = in.tmdbId;
                match.type = in.type;
            }
        }
        return out;
    }

    static boolean same(Entry a, Entry b) {
        if (a.tmdbId > 0 && b.tmdbId > 0) return a.tmdbId == b.tmdbId && a.type.equals(b.type);
        return Provider.norm(a.title).equals(Provider.norm(b.title)) && (a.year == 0 || b.year == 0 || a.year == b.year);
    }

    static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    private static double num(String s) {
        if (s == null) return 0;
        String t = s.trim().replace(',', '.');
        if (t.isEmpty()) return 0;
        try {
            return Double.parseDouble(t);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String get(List<String> f, int i) {
        return i >= 0 && i < f.size() ? f.get(i) : "";
    }

    static List<String> fields(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean q = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (q) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') { cur.append('"'); i++; }
                else if (c == '"') q = false;
                else cur.append(c);
            } else if (c == '"') {
                q = true;
            } else if (c == ',') {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        out.add(cur.toString());
        return out;
    }

    static String quote(String s) {
        if (s.indexOf(',') < 0 && s.indexOf('"') < 0) return s;
        return '"' + s.replace("\"", "\"\"") + '"';
    }
}
