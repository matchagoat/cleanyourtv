package com.gathin.filmtipps;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One film or series as TMDB describes it: what the recommender scores and what the screen shows. Built from a
 * details answer (with keywords, credits, recommendations, similar and watch/providers appended) or, thinner,
 * from one item of a recommendations list.
 */
public final class Title {

    public static final String MOVIE = "movie";
    public static final String TV = "tv";

    public final String type;
    public final int id;
    public String name = "";
    public int year;
    public String overview = "";
    public String poster;
    public String backdrop;
    public double voteAverage;
    public int voteCount;
    public double popularity;
    /** Genre ids, and their German names where the answer gave them. */
    public final List<Integer> genres = new ArrayList<>();
    public final Map<Integer, String> genreNames = new LinkedHashMap<>();
    public final List<Integer> keywords = new ArrayList<>();
    /** Top-billed cast and the directors (films) or creators (series): id to name. */
    public final Map<Integer, String> people = new LinkedHashMap<>();
    public int collection;
    /** Ids from TMDB's own recommendations and similar lists, best first; filled only from a details answer. */
    public final List<Title> related = new ArrayList<>();
    /** Where it streams in the region asked for. Empty when nothing streams it. */
    public final List<Provider> providers = new ArrayList<>();
    /** True once a details answer filled keywords, people and providers. */
    public boolean full;

    public Title(String type, int id) {
        this.type = type;
        this.id = id;
    }

    public String key() {
        return type + ":" + id;
    }

    /** One item of a search or recommendations list. */
    public static Title fromListItem(JSONObject o, String fallbackType) {
        String type = o.optString("media_type", fallbackType);
        if (!MOVIE.equals(type) && !TV.equals(type)) type = fallbackType;
        Title t = new Title(type, o.optInt("id"));
        t.name = o.optString(MOVIE.equals(type) ? "title" : "name", o.optString("title", o.optString("name", "")));
        t.year = year(o.optString(MOVIE.equals(type) ? "release_date" : "first_air_date", ""));
        t.overview = o.optString("overview", "");
        t.poster = str(o, "poster_path");
        t.backdrop = str(o, "backdrop_path");
        t.voteAverage = o.optDouble("vote_average", 0);
        t.voteCount = o.optInt("vote_count", 0);
        t.popularity = o.optDouble("popularity", 0);
        JSONArray g = o.optJSONArray("genre_ids");
        if (g != null) for (int i = 0; i < g.length(); i++) t.genres.add(g.optInt(i));
        return t;
    }

    /**
     * A details answer, asked with append_to_response=keywords,credits,recommendations,similar,watch/providers
     * (aggregate_credits is not needed: credits.cast is enough for the top of the bill).
     */
    public static Title fromDetails(JSONObject o, String type, String region) {
        Title t = fromListItem(o, type);
        JSONArray g = o.optJSONArray("genres");
        if (g != null) {
            t.genres.clear();
            for (int i = 0; i < g.length(); i++) {
                JSONObject x = g.optJSONObject(i);
                if (x == null) continue;
                t.genres.add(x.optInt("id"));
                t.genreNames.put(x.optInt("id"), x.optString("name"));
            }
        }
        JSONObject coll = o.optJSONObject("belongs_to_collection");
        if (coll != null) t.collection = coll.optInt("id");
        JSONObject kw = o.optJSONObject("keywords");
        if (kw != null) {
            JSONArray k = kw.optJSONArray(MOVIE.equals(type) ? "keywords" : "results");
            if (k == null) k = kw.optJSONArray("keywords");
            if (k != null) for (int i = 0; i < k.length(); i++) {
                JSONObject x = k.optJSONObject(i);
                if (x != null) t.keywords.add(x.optInt("id"));
            }
        }
        JSONObject credits = o.optJSONObject("credits");
        if (credits != null) {
            JSONArray cast = credits.optJSONArray("cast");
            if (cast != null) for (int i = 0; i < cast.length() && i < 6; i++) {
                JSONObject x = cast.optJSONObject(i);
                if (x != null) t.people.put(x.optInt("id"), x.optString("name"));
            }
            JSONArray crew = credits.optJSONArray("crew");
            if (crew != null) for (int i = 0; i < crew.length(); i++) {
                JSONObject x = crew.optJSONObject(i);
                if (x == null) continue;
                String job = x.optString("job");
                if ("Director".equals(job) || "Screenplay".equals(job) || "Writer".equals(job)) {
                    t.people.put(x.optInt("id"), x.optString("name"));
                }
            }
        }
        JSONArray creators = o.optJSONArray("created_by");
        if (creators != null) for (int i = 0; i < creators.length(); i++) {
            JSONObject x = creators.optJSONObject(i);
            if (x != null) t.people.put(x.optInt("id"), x.optString("name"));
        }
        addRelated(t, o.optJSONObject("recommendations"), type);
        addRelated(t, o.optJSONObject("similar"), type);
        JSONObject wp = o.optJSONObject("watch/providers");
        if (wp != null) t.providers.addAll(Provider.parse(wp, region));
        t.full = true;
        return t;
    }

    private static void addRelated(Title t, JSONObject page, String type) {
        if (page == null) return;
        JSONArray r = page.optJSONArray("results");
        if (r == null) return;
        for (int i = 0; i < r.length(); i++) {
            JSONObject x = r.optJSONObject(i);
            if (x == null) continue;
            Title rel = fromListItem(x, type);
            if (rel.id == 0 || rel.id == t.id) continue;
            boolean dup = false;
            for (Title have : t.related) if (have.id == rel.id && have.type.equals(rel.type)) { dup = true; break; }
            if (!dup) t.related.add(rel);
        }
    }

    // --- cache form: the same fields, so a cached title needs no new request ---

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("type", type).put("id", id).put("name", name).put("year", year).put("overview", overview);
        if (poster != null) o.put("poster", poster);
        if (backdrop != null) o.put("backdrop", backdrop);
        o.put("vote", voteAverage).put("votes", voteCount).put("pop", popularity).put("full", full);
        o.put("collection", collection);
        o.put("genres", new JSONArray(genres)).put("keywords", new JSONArray(keywords));
        JSONObject gn = new JSONObject();
        for (Map.Entry<Integer, String> e : genreNames.entrySet()) gn.put(String.valueOf(e.getKey()), e.getValue());
        o.put("genreNames", gn);
        JSONObject p = new JSONObject();
        for (Map.Entry<Integer, String> e : people.entrySet()) p.put(String.valueOf(e.getKey()), e.getValue());
        o.put("people", p);
        JSONArray rel = new JSONArray();
        for (Title r : related) {
            JSONObject x = new JSONObject();
            x.put("type", r.type).put("id", r.id).put("name", r.name).put("year", r.year)
                    .put("vote", r.voteAverage).put("votes", r.voteCount).put("pop", r.popularity)
                    .put("genres", new JSONArray(r.genres));
            if (r.poster != null) x.put("poster", r.poster);
            rel.put(x);
        }
        o.put("related", rel);
        JSONArray prov = new JSONArray();
        for (Provider pr : providers) prov.put(pr.toJson());
        o.put("providers", prov);
        return o;
    }

    public static Title fromJson(JSONObject o) {
        Title t = new Title(o.optString("type", MOVIE), o.optInt("id"));
        t.name = o.optString("name", "");
        t.year = o.optInt("year");
        t.overview = o.optString("overview", "");
        t.poster = str(o, "poster");
        t.backdrop = str(o, "backdrop");
        t.voteAverage = o.optDouble("vote", 0);
        t.voteCount = o.optInt("votes");
        t.popularity = o.optDouble("pop", 0);
        t.full = o.optBoolean("full");
        t.collection = o.optInt("collection");
        ints(o.optJSONArray("genres"), t.genres);
        ints(o.optJSONArray("keywords"), t.keywords);
        JSONObject gn = o.optJSONObject("genreNames");
        if (gn != null) for (java.util.Iterator<String> it = gn.keys(); it.hasNext(); ) {
            String k = it.next();
            t.genreNames.put(Integer.parseInt(k), gn.optString(k));
        }
        JSONObject p = o.optJSONObject("people");
        if (p != null) for (java.util.Iterator<String> it = p.keys(); it.hasNext(); ) {
            String k = it.next();
            t.people.put(Integer.parseInt(k), p.optString(k));
        }
        JSONArray rel = o.optJSONArray("related");
        if (rel != null) for (int i = 0; i < rel.length(); i++) {
            JSONObject x = rel.optJSONObject(i);
            if (x == null) continue;
            Title r = new Title(x.optString("type", t.type), x.optInt("id"));
            r.name = x.optString("name", "");
            r.year = x.optInt("year");
            r.voteAverage = x.optDouble("vote", 0);
            r.voteCount = x.optInt("votes");
            r.popularity = x.optDouble("pop", 0);
            r.poster = str(x, "poster");
            ints(x.optJSONArray("genres"), r.genres);
            t.related.add(r);
        }
        JSONArray prov = o.optJSONArray("providers");
        if (prov != null) for (int i = 0; i < prov.length(); i++) {
            JSONObject x = prov.optJSONObject(i);
            if (x != null) t.providers.add(Provider.fromJson(x));
        }
        return t;
    }

    private static void ints(JSONArray a, List<Integer> into) {
        if (a != null) for (int i = 0; i < a.length(); i++) into.add(a.optInt(i));
    }

    private static String str(JSONObject o, String k) {
        if (o.isNull(k)) return null;
        String s = o.optString(k, "");
        return s.isEmpty() ? null : s;
    }

    static int year(String date) {
        if (date == null || date.length() < 4) return 0;
        try {
            return Integer.parseInt(date.substring(0, 4));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
