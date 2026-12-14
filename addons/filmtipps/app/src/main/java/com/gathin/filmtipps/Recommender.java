package com.gathin.filmtipps;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The taste algorithm. Plain Java, no network: it gets what TMDB said about the person's titles and about the
 * candidates, and ranks the candidates.
 *
 * Two signals, mixed:
 *  1. Neighbours. Every title the person liked votes for TMDB's recommendations and similar titles of it, more for
 *     the first places of those lists and more the better the person rated it. Titles they disliked vote against.
 *  2. Taste profile. Genres, keywords, cast, directors and writers, film series and decades of the rated titles,
 *     each weighted by the rating and by how rare the feature is (a comedy fan learns little from "Comedy"), and
 *     each candidate scored by how much of that profile it carries.
 * Then a little for TMDB's own rating, a bonus for the person's watchlist and for their own services, and only
 * titles that stream somewhere in the region are kept.
 */
public final class Recommender {

    /** One recommendation, with the sentence that says why. */
    public static final class Pick {
        public final Title title;
        public final double score;
        public final String reason;
        public final boolean onWatchlist;

        Pick(Title title, double score, String reason, boolean onWatchlist) {
            this.title = title;
            this.score = score;
            this.reason = reason;
            this.onWatchlist = onWatchlist;
        }
    }

    static final double W_NEIGHBOURS = 1.0;
    static final double W_PROFILE = 0.9;
    static final double W_QUALITY = 0.25;
    static final double W_WATCHLIST = 0.35;
    static final double W_MINE = 0.1;

    private final List<Entry> entries;
    private final Map<String, Title> details;
    private final Map<String, Double> profile = new HashMap<>();
    private final Map<String, Double> idf = new HashMap<>();
    private final Map<String, String> featureNames = new HashMap<>();
    private final Set<String> done = new HashSet<>();
    private final Set<String> doneNames = new HashSet<>();
    private final Map<String, Entry> watchlist = new HashMap<>();

    /**
     * @param entries the person's list
     * @param details what TMDB said about each entry's title, by Title.key(); entries not found are left out
     */
    public Recommender(List<Entry> entries, Map<String, Title> details) {
        this.entries = entries;
        this.details = details;
        for (Entry e : entries) {
            if (e.isDone()) {
                if (e.tmdbId > 0) done.add(e.key());
                doneNames.add(Provider.norm(e.title) + "/" + e.year);
            } else if (e.tmdbId > 0) {
                watchlist.put(e.key(), e);
            }
        }
        // Rarity of each feature over the person's titles: a feature on every title says nothing.
        Map<String, Integer> df = new HashMap<>();
        int n = 0;
        for (Entry e : entries) {
            Title t = details.get(e.key());
            if (t == null) continue;
            n++;
            for (String f : features(t).keySet()) df.merge(f, 1, Integer::sum);
        }
        for (Map.Entry<String, Integer> d : df.entrySet()) {
            idf.put(d.getKey(), Math.log(1.0 + (n + 1.0) / d.getValue()));
        }
        // The profile: only what the person has seen, dropped or turned down counts as taste.
        for (Entry e : entries) {
            if (!e.isDone()) continue;
            Title t = details.get(e.key());
            if (t == null) continue;
            double w = e.weight();
            for (Map.Entry<String, Double> f : features(t).entrySet()) {
                profile.merge(f.getKey(), w * f.getValue(), Double::sum);
            }
            for (Map.Entry<Integer, String> p : t.people.entrySet()) featureNames.put("p:" + p.getKey(), p.getValue());
            for (Map.Entry<Integer, String> g : t.genreNames.entrySet()) featureNames.put("g:" + g.getKey(), g.getValue());
        }
    }

    /** A title's features and how much each one counts. */
    static Map<String, Double> features(Title t) {
        Map<String, Double> f = new LinkedHashMap<>();
        for (int g : t.genres) f.put("g:" + g, 1.0);
        for (int k : t.keywords) f.put("k:" + k, 0.6);
        for (int p : t.people.keySet()) f.put("p:" + p, 0.8);
        if (t.collection > 0) f.put("c:" + t.collection, 1.2);
        if (t.year > 0) f.put("d:" + (t.year / 10 * 10), 0.3);
        return f;
    }

    /** True when the person has already seen, dropped or turned down this title. */
    public boolean isDone(Title t) {
        return done.contains(t.key()) || doneNames.contains(Provider.norm(t.name) + "/" + t.year);
    }

    /**
     * Every candidate the neighbours point at, and the person's watchlist, best first by a first guess from what
     * the lists alone say. The caller fetches full details for the first ones and then calls {@link #rank}.
     */
    public List<Title> candidates() {
        Map<String, Title> pool = new LinkedHashMap<>();
        Map<String, Double> votes = neighbourVotes(pool);
        for (String k : watchlist.keySet()) {
            Title t = details.get(k);
            if (t != null && !pool.containsKey(k)) pool.put(k, t);
        }
        List<Title> out = new ArrayList<>(pool.values());
        out.removeIf(this::isDone);
        Map<String, Double> guess = new HashMap<>();
        for (Title t : out) {
            guess.put(t.key(), votes.getOrDefault(t.key(), 0.0) + 0.3 * profileScore(t)
                    + (watchlist.containsKey(t.key()) ? 1.0 : 0.0));
        }
        out.sort((a, b) -> Double.compare(guess.get(b.key()), guess.get(a.key())));
        return out;
    }

    private Map<String, Double> neighbourVotes(Map<String, Title> pool) {
        Map<String, Double> votes = new HashMap<>();
        for (Entry e : entries) {
            if (!e.isDone()) continue;
            Title src = details.get(e.key());
            if (src == null) continue;
            double w = e.weight();
            if (w < 0) w *= 0.5;
            for (int i = 0; i < src.related.size(); i++) {
                Title r = src.related.get(i);
                if (pool != null && !pool.containsKey(r.key())) pool.put(r.key(), r);
                votes.merge(r.key(), w / (1.0 + i / 4.0), Double::sum);
            }
        }
        return votes;
    }

    private double profileScore(Title t) {
        Map<String, Double> f = features(t);
        double s = 0;
        for (Map.Entry<String, Double> x : f.entrySet()) {
            s += profile.getOrDefault(x.getKey(), 0.0) * idf.getOrDefault(x.getKey(), 0.5) * x.getValue();
        }
        return s / Math.sqrt(f.size() + 3.0);
    }

    /**
     * The final list. Only titles with full details (their providers known) that stream somewhere are kept; with
     * onlyMine, only those on one of the person's services.
     */
    public List<Pick> rank(Collection<Title> candidates, Collection<String> myServices, boolean onlyMine, int max) {
        Map<String, Double> votes = neighbourVotes(null);
        List<Title> keep = new ArrayList<>();
        for (Title t : candidates) {
            if (!t.full || t.providers.isEmpty() || isDone(t)) continue;
            if (onlyMine && !onMine(t, myServices)) continue;
            keep.add(t);
        }
        double maxVotes = 1e-9, maxProfile = 1e-9;
        Map<String, Double> prof = new HashMap<>();
        for (Title t : keep) {
            maxVotes = Math.max(maxVotes, votes.getOrDefault(t.key(), 0.0));
            double p = profileScore(t);
            prof.put(t.key(), p);
            maxProfile = Math.max(maxProfile, p);
        }
        List<Pick> picks = new ArrayList<>();
        for (Title t : keep) {
            double quality = t.voteCount < 50 ? 0 : Math.max(-1, Math.min(1, (t.voteAverage - 6.0) / 3.0));
            boolean wl = watchlist.containsKey(t.key());
            double score = W_NEIGHBOURS * votes.getOrDefault(t.key(), 0.0) / maxVotes
                    + W_PROFILE * prof.get(t.key()) / maxProfile
                    + W_QUALITY * quality
                    + (wl ? W_WATCHLIST : 0)
                    + (onMine(t, myServices) ? W_MINE : 0);
            picks.add(new Pick(t, score, reason(t, wl), wl));
        }
        picks.sort((a, b) -> Double.compare(b.score, a.score));
        return picks.size() > max ? new ArrayList<>(picks.subList(0, max)) : picks;
    }

    static boolean onMine(Title t, Collection<String> services) {
        for (Provider p : t.providers) if (p.isOneOf(services)) return true;
        return false;
    }

    /** "Weil dir Superbad gefallen hat", "Mit Seth Rogen", or "Auf deiner Watchlist". */
    String reason(Title t, boolean onWatchlist) {
        String because = null;
        double best = 0;
        for (Entry e : entries) {
            if (!e.isDone() || e.weight() < 0.4) continue;
            Title src = details.get(e.key());
            if (src == null) continue;
            for (int i = 0; i < src.related.size(); i++) {
                if (!src.related.get(i).key().equals(t.key())) continue;
                double v = e.weight() / (1.0 + i / 4.0);
                if (v > best) { best = v; because = e.title; }
            }
            if (t.collection > 0 && t.collection == src.collection && e.weight() > best) {
                best = e.weight();
                because = e.title;
            }
        }
        if (onWatchlist) return because != null ? "Auf deiner Watchlist · passt zu " + because : "Auf deiner Watchlist";
        if (because != null) return "Weil dir " + because + " gefallen hat";
        String person = null;
        double pBest = 0.3;
        for (int id : t.people.keySet()) {
            double v = profile.getOrDefault("p:" + id, 0.0);
            if (v > pBest && featureNames.containsKey("p:" + id)) { pBest = v; person = featureNames.get("p:" + id); }
        }
        if (person != null) return "Mit " + person;
        return "Passt zu deinem Geschmack";
    }
}
