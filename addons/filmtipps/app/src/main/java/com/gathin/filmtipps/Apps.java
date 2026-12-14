package com.gathin.filmtipps;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds the TV app for a streaming service by its name on the TV ("Prime Video" for TMDB's "Amazon Prime Video"),
 * so OK can open it. TMDB knows no app ids and no deep links, so the app opens on its own start screen.
 */
final class Apps {

    /** TMDB's service name (normalised) to the start of the TV app's label (normalised). */
    private static final String[][] ALIASES = {
            {"amazonprimevideo", "primevideo"},
            {"amazonvideo", "primevideo"},
            {"rtl", "rtl"},
            {"joyn", "joyn"},
            {"youtube", "youtube"},
            {"netflix", "netflix"},
            {"disneyplus", "disney"},
            {"appletv", "appletv"},
            {"paramountplus", "paramount"},
            {"wow", "wow"},
            {"magentatv", "magenta"},
            {"ardmediathek", "ard"},
            {"zdf", "zdf"},
            {"arte", "arte"},
            {"plutotv", "pluto"},
            {"mubi", "mubi"},
            {"crunchyroll", "crunchyroll"},
    };

    private final Context ctx;
    private final PackageManager pm;
    /** Normalised label to package, for every app with a TV launcher entry. */
    private final Map<String, String> apps = new LinkedHashMap<>();

    Apps(Context context) {
        ctx = context;
        pm = context.getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        List<ResolveInfo> list = pm.queryIntentActivities(i, 0);
        for (ResolveInfo r : list) {
            CharSequence label = r.loadLabel(pm);
            if (label != null) apps.put(Provider.norm(label.toString()), r.activityInfo.packageName);
        }
    }

    /** The package of the TV app for this service, or null when it isn't installed. */
    String packageFor(Provider p) {
        String n = Provider.family(p.name);
        String want = n;
        for (String[] a : ALIASES) if (n.startsWith(a[0])) { want = a[1]; break; }
        for (Map.Entry<String, String> e : apps.entrySet()) if (e.getKey().startsWith(want)) return e.getValue();
        return null;
    }

    boolean open(String pkg) {
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        return i != null && start(i);
    }

    private boolean start(Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
