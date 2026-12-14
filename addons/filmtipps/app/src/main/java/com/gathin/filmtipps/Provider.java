package com.gathin.filmtipps;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * One streaming service that has a title in the region: TMDB's watch/providers, whose data comes from JustWatch.
 * Only streaming counts (flatrate, free and with ads); renting and buying are left out, as the person asked for
 * titles that stream somewhere.
 */
public final class Provider {

    public static final String FLATRATE = "flatrate";
    public static final String FREE = "free";
    public static final String ADS = "ads";

    public final int id;
    public final String name;
    public final String kind;
    public final String logo;
    public final int priority;

    public Provider(int id, String name, String kind, String logo, int priority) {
        this.id = id;
        this.name = name;
        this.kind = kind;
        this.logo = logo;
        this.priority = priority;
    }

    /** The region's streaming offers from a watch/providers object, one per service, the usual order kept. */
    public static List<Provider> parse(JSONObject watchProviders, String region) {
        List<Provider> out = new ArrayList<>();
        JSONObject results = watchProviders.optJSONObject("results");
        if (results == null) return out;
        JSONObject r = results.optJSONObject(region);
        if (r == null) return out;
        Set<String> seen = new LinkedHashSet<>();
        for (String kind : new String[] {FLATRATE, FREE, ADS}) {
            JSONArray a = r.optJSONArray(kind);
            if (a == null) continue;
            for (int i = 0; i < a.length(); i++) {
                JSONObject x = a.optJSONObject(i);
                if (x == null) continue;
                String name = x.optString("provider_name", "").trim();
                if (name.isEmpty()) continue;
                // "Netflix Standard with Ads" and "Netflix" are one service to the person.
                if (!seen.add(family(name))) continue;
                out.add(new Provider(x.optInt("provider_id"), name, kind,
                        x.isNull("logo_path") ? null : x.optString("logo_path", null), x.optInt("display_priority", 99)));
            }
        }
        return out;
    }

    /** Letters and digits only, lower case: "RTL+" is "rtl", "Amazon Prime Video" is "amazonprimevideo". */
    public static String norm(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toLowerCase(Locale.ROOT).toCharArray()) if (Character.isLetterOrDigit(c)) b.append(c);
        return b.toString();
    }

    static String family(String name) {
        String n = norm(name);
        for (String tail : new String[] {"standardwithads", "basicwithads", "withads"}) {
            if (n.endsWith(tail) && n.length() > tail.length()) return n.substring(0, n.length() - tail.length());
        }
        return n;
    }

    /** True when this service is one of the person's, named as they would ("Prime Video", "RTL+"). */
    public boolean isOneOf(Collection<String> services) {
        String n = norm(name);
        for (String s : services) {
            String m = norm(s);
            if (!m.isEmpty() && n.contains(m)) return true;
        }
        return false;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id).put("name", name).put("kind", kind).put("priority", priority);
        if (logo != null) o.put("logo", logo);
        return o;
    }

    public static Provider fromJson(JSONObject o) {
        return new Provider(o.optInt("id"), o.optString("name", ""), o.optString("kind", FLATRATE),
                o.isNull("logo") ? null : o.optString("logo", null), o.optInt("priority", 99));
    }
}
