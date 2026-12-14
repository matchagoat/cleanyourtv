package com.gathin.filmtipps;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Ties the list, the cache, TMDB and the algorithm together. {@link #refresh} goes online; {@link #rank} works from
 * the cache alone, so a rating from the remote re-sorts the row at once.
 */
public final class Engine {

    /** How many candidates get full details (and so their providers) per refresh. */
    static final int CANDIDATES = 90;
    static final int PICKS = 40;
    /** Details of the person's own titles hardly change; providers of candidates do. */
    static final long OWN_MAX_AGE = 14L * 24 * 3600 * 1000;
    static final long CANDIDATE_MAX_AGE = 2L * 24 * 3600 * 1000;

    public interface Progress {
        void step(String what);
    }

    private final Store store;

    public Engine(Store store) {
        this.store = store;
    }

    /**
     * Looks up any new titles of the list, fetches what is stale, and returns the ranked picks. Throws when TMDB
     * can't be reached at all; single titles that fail are skipped.
     */
    public List<Recommender.Pick> refresh(Tmdb tmdb, boolean onlyMine, Progress progress) throws IOException {
        List<Entry> entries = store.entries();
        Map<String, Store.Cached> cache = store.titles();
        long now = System.currentTimeMillis();
        ExecutorService pool = Executors.newFixedThreadPool(6);
        try {
            // 1. Titles from the spreadsheet that have no TMDB id yet.
            progress.step("Gleiche deine Liste mit TMDB ab …");
            boolean changed = false;
            IOException first = null;
            for (Entry e : entries) {
                if (e.tmdbId > 0) continue;
                try {
                    Title t = tmdb.search(e.title, e.year, e.type);
                    if (t != null) {
                        e.tmdbId = t.id;
                        changed = true;
                    }
                } catch (IOException ex) {
                    if (first == null) first = ex;
                }
            }
            if (changed) store.saveEntries(entries);
            if (first != null && allMissing(entries)) throw first;

            // 2. Full details of the person's own titles.
            progress.step("Lerne deinen Geschmack …");
            List<String[]> want = new ArrayList<>();
            for (Entry e : entries) {
                if (e.tmdbId <= 0) continue;
                Store.Cached c = cache.get(e.key());
                if (c == null || !c.title.full || now - c.at > OWN_MAX_AGE) want.add(new String[] {e.type, "" + e.tmdbId});
            }
            fetch(tmdb, pool, want, cache, now);

            // 3. Candidates, best guesses first, with fresh providers.
            progress.step("Suche passende Titel und wo sie laufen …");
            Recommender r = new Recommender(entries, titlesOf(cache));
            List<Title> cands = r.candidates();
            want.clear();
            for (int i = 0; i < cands.size() && i < CANDIDATES; i++) {
                Title t = cands.get(i);
                Store.Cached c = cache.get(t.key());
                if (c == null || !c.title.full || now - c.at > CANDIDATE_MAX_AGE) want.add(new String[] {t.type, "" + t.id});
            }
            fetch(tmdb, pool, want, cache, now);
            store.saveTitles(cache);
        } finally {
            pool.shutdownNow();
        }
        return rank(onlyMine);
    }

    /** The picks from the cache alone: no network. */
    public List<Recommender.Pick> rank(boolean onlyMine) {
        List<Entry> entries = store.entries();
        Map<String, Title> titles = titlesOf(store.titles());
        Recommender r = new Recommender(entries, titles);
        List<Title> cands = new ArrayList<>();
        for (Title t : r.candidates()) {
            Title full = titles.get(t.key());
            if (full != null && full.full) cands.add(full);
        }
        return r.rank(cands, store.services(), onlyMine, PICKS);
    }

    /** Saves the person's verdict on a title from the remote: a rating, the watchlist, or "no". */
    public void judge(Title t, String status, double rating) {
        List<Entry> entries = store.entries();
        Entry match = null;
        for (Entry e : entries) if (e.tmdbId == t.id && e.type.equals(t.type)) { match = e; break; }
        if (match == null) {
            match = new Entry(t.name, t.year, t.type, status, rating, t.id);
            entries.add(match);
        } else {
            match.status = status;
            match.rating = rating;
        }
        store.saveEntries(entries);
    }

    /** The person's own entry for a title, or null. */
    public Entry entryFor(Title t) {
        for (Entry e : store.entries()) if (e.tmdbId == t.id && e.type.equals(t.type)) return e;
        return null;
    }

    private static boolean allMissing(List<Entry> entries) {
        for (Entry e : entries) if (e.tmdbId > 0) return false;
        return true;
    }

    private static void fetch(Tmdb tmdb, ExecutorService pool, List<String[]> want, Map<String, Store.Cached> cache,
                              long now) throws IOException {
        List<Future<Title>> jobs = new ArrayList<>();
        for (String[] w : want) jobs.add(pool.submit(() -> tmdb.details(w[0], Integer.parseInt(w[1]))));
        IOException first = null;
        int ok = 0;
        for (Future<Title> f : jobs) {
            try {
                Title t = f.get();
                cache.put(t.key(), new Store.Cached(t, now));
                ok++;
            } catch (Exception e) {
                Throwable c = e.getCause() != null ? e.getCause() : e;
                if (first == null) first = c instanceof IOException ? (IOException) c : new IOException(c);
            }
        }
        // Every request failed: offline, or the key is wrong. Say so rather than show an old list as new.
        if (ok == 0 && first != null) throw first;
    }

    private static Map<String, Title> titlesOf(Map<String, Store.Cached> cache) {
        Map<String, Title> out = new java.util.HashMap<>();
        for (Map.Entry<String, Store.Cached> e : cache.entrySet()) out.put(e.getKey(), e.getValue().title);
        return out;
    }
}
