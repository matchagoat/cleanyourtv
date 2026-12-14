package com.gathin.tvhome;

import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.ContentObserver;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * picks_rows: two rows of film and series picks under the dock, "Für dich bei &lt;app&gt;" for the focused dock app
 * and "Für dich überall". Everything comes from the Filmtipps add-on's read-only provider
 * (com.gathin.filmtipps.picks), pictures included, so the launcher stays offline. Without the add-on the panel
 * stays hidden. Every read is on one background thread and inside its own try: a bad row is skipped, a failing
 * provider hides the panel, never Home.
 */
final class PicksRows {

    interface Host {
        /** A pick card took focus: the dock's glass highlight should step aside. */
        void onPickFocused();
        /** Up from the first row: back to the dock tile the user came from. */
        void focusDock();
    }

    static final String TAG = "TvHomePicks";
    static final String ADDON = "com.gathin.filmtipps";
    static final Uri PICKS = Uri.parse("content://com.gathin.filmtipps.picks/picks");
    private static final int APP_LIMIT = 6;
    private static final int ALL_LIMIT = 8;
    private static final int CARD_W = 128;
    private static final int CARD_H = 72;

    private static final class Pick {
        String title;
        String badge;
        String reason;
        String image;
        String intent;
        boolean mine;
    }

    private final Context ctx;
    private final Host host;
    private final float density;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    /** Pictures on their own threads: the add-on may fetch one on demand for up to ~30 s, which must not hold up the rows. */
    private final ExecutorService pictures = Executors.newFixedThreadPool(2);
    private final LruCache<String, Bitmap> images = new LruCache<String, Bitmap>(6 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };
    final LinearLayout panel;
    private final TextView appTitle;
    private final TextView allTitle;
    private final LinearLayout appRow;
    private final LinearLayout allRow;
    private final ContentObserver observer;
    private String appPackage;
    private String appName;
    private int generation;
    private int allGeneration;
    private boolean destroyed;

    private final Runnable loadApp = this::reloadAppRow;

    PicksRows(Context ctx, Host host, int accent) {
        this.ctx = ctx;
        this.host = host;
        this.density = ctx.getResources().getDisplayMetrics().density;
        panel = new LinearLayout(ctx);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(48), dp(14), 0, dp(30));
        panel.setClipChildren(false);
        panel.setClipToPadding(false);
        panel.setVisibility(View.GONE);
        appTitle = title(Color.argb(210, 255, 255, 255));
        appRow = row();
        allTitle = title(accent);
        allTitle.setText(R.string.picks_everywhere);
        allRow = row();
        appRow.addView(placeholder(""));
        panel.addView(appTitle);
        panel.addView(scroller(appRow));
        panel.addView(allTitle);
        panel.addView(scroller(allRow));
        observer = new ContentObserver(main) {
            @Override
            public void onChange(boolean selfChange) {
                reload();
            }
        };
        try {
            ctx.getContentResolver().registerContentObserver(PICKS, true, observer);
        } catch (RuntimeException e) {
            Log.w(TAG, "no observer: " + e);
        }
        reload();
    }

    /** The focused dock app changed: its row follows after a short pause, so walking the dock stays smooth. */
    void setApp(String pkg, String name) {
        if (pkg == null || pkg.equals(appPackage)) return;
        appPackage = pkg;
        appName = name;
        main.removeCallbacks(loadApp);
        main.postDelayed(loadApp, 300);
    }

    /** Down from the dock: focus the first card. False when there is none, so the key stays where it was. */
    boolean focusFirst() {
        if (panel.getVisibility() != View.VISIBLE) return false;
        LinearLayout target = hasCards(appRow) ? appRow : allRow;
        return hasCards(target) && target.getChildAt(0).requestFocus();
    }

    /** Lines the titles and first cards up with the first dock tile, whose left edge depends on the tile size. */
    void alignStart(int px) {
        if (px <= 0 || panel.getPaddingStart() == px) return;
        panel.setPaddingRelative(px, panel.getPaddingTop(), panel.getPaddingEnd(), panel.getPaddingBottom());
    }

    void destroy() {
        destroyed = true;
        main.removeCallbacksAndMessages(null);
        try {
            ctx.getContentResolver().unregisterContentObserver(observer);
        } catch (RuntimeException ignored) {
            // never registered
        }
        io.shutdownNow();
        pictures.shutdownNow();
        images.evictAll();
    }

    // ---- loading ---------------------------------------------------------------------------------

    private void reload() {
        reloadAppRow();
        int gen = ++allGeneration;
        io.execute(() -> {
            List<Pick> all = query(PICKS.buildUpon().appendQueryParameter("limit", String.valueOf(ALL_LIMIT)).build());
            main.post(() -> {
                if (destroyed || gen != allGeneration) return;
                fill(allRow, all, false);
                updateVisibility();
            });
        });
    }

    private void reloadAppRow() {
        final String pkg = appPackage;
        final String name = appName;
        if (pkg == null) return;
        int gen = ++generation;
        io.execute(() -> {
            List<Pick> picks = query(PICKS.buildUpon().appendQueryParameter("package", pkg)
                    .appendQueryParameter("limit", String.valueOf(APP_LIMIT)).build());
            main.post(() -> {
                if (destroyed || gen != generation || !pkg.equals(appPackage)) return;
                appTitle.setText(ctx.getString(R.string.picks_for_app, name));
                fill(appRow, picks, true);
                // The row keeps its height when an app has no picks, so the dock above it never jumps.
                if (appRow.getChildCount() == 0) appRow.addView(placeholder(ctx.getString(R.string.picks_none, name)));
                updateVisibility();
            });
        });
    }

    private void updateVisibility() {
        // Shown as a whole or not at all: the add-on answered with picks for the everywhere row. Both rows keep
        // their place either way, so the dock and its glass never move while the focus walks the dock.
        boolean any = allRow.getChildCount() > 0;
        appTitle.setVisibility(View.VISIBLE);
        ((View) appRow.getParent()).setVisibility(View.VISIBLE);
        allTitle.setVisibility(View.VISIBLE);
        ((View) allRow.getParent()).setVisibility(View.VISIBLE);
        // Leaving a card that is about to disappear would strand focus: hand it back to the dock first.
        if (!any && panel.hasFocus()) host.focusDock();
        panel.setVisibility(any ? View.VISIBLE : View.GONE);
    }

    /** Null when the add-on is missing or refuses; an empty list when it has nothing for this query. */
    private List<Pick> query(Uri uri) {
        ContentResolver cr = ctx.getContentResolver();
        try (Cursor c = cr.query(uri, null, null, null, null)) {
            if (c == null) return null;
            int title = c.getColumnIndex("title");
            int providers = c.getColumnIndex("providers");
            int reason = c.getColumnIndex("reason");
            int backdrop = c.getColumnIndex("backdrop_uri");
            int intent = c.getColumnIndex("open_intent");
            int mine = c.getColumnIndex("mine");
            List<Pick> out = new ArrayList<>();
            while (c.moveToNext() && out.size() < ALL_LIMIT) {
                try {
                    Pick p = new Pick();
                    p.title = title < 0 ? null : c.getString(title);
                    if (p.title == null || p.title.trim().isEmpty()) continue;
                    String prov = providers < 0 ? null : c.getString(providers);
                    p.badge = prov == null ? "" : prov.split("\\|", -1)[0];
                    p.reason = reason < 0 ? null : c.getString(reason);
                    p.image = backdrop < 0 ? null : c.getString(backdrop);
                    p.intent = intent < 0 ? null : c.getString(intent);
                    p.mine = mine < 0 || c.getInt(mine) != 0;
                    out.add(p);
                } catch (RuntimeException bad) {
                    Log.w(TAG, "row skipped: " + bad);
                }
            }
            return out;
        } catch (RuntimeException e) {
            Log.w(TAG, "query failed: " + e);
            return null;
        }
    }

    private Bitmap image(String uri) {
        if (uri == null || !uri.startsWith("content://com.gathin.filmtipps.picks/")) return null;
        Bitmap cached = images.get(uri);
        if (cached != null) return cached;
        try (InputStream in = ctx.getContentResolver().openInputStream(Uri.parse(uri))) {
            if (in == null) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 2;
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap b = BitmapFactory.decodeStream(in, null, o);
            if (b != null) images.put(uri, b);
            return b;
        } catch (Exception notYet) {
            // Not cached by the add-on yet (FileNotFoundException) or unreadable: the tinted card stays.
            return null;
        }
    }

    // ---- views -----------------------------------------------------------------------------------

    private void fill(LinearLayout row, List<Pick> picks, boolean first) {
        View focused = row.findFocus();
        row.removeAllViews();
        if (picks == null) return;
        for (int i = 0; i < picks.size(); i++) row.addView(card(picks.get(i), first, i == 0));
        // The focused card was replaced: keep focus in the same row.
        if (focused != null && row.getChildCount() > 0) row.getChildAt(0).requestFocus();
    }

    private View card(Pick p, boolean firstRow, boolean firstCard) {
        FrameLayout card = new FrameLayout(ctx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(CARD_W), dp(CARD_H));
        lp.setMarginEnd(dp(12));
        card.setLayoutParams(lp);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{tint(p.title, 0.42f), tint(p.title, 0.14f)});
        bg.setCornerRadius(dp(12));
        card.setBackground(bg);
        card.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(12));
            }
        });
        card.setClipToOutline(true);
        card.setFocusable(true);
        card.setClickable(true);
        card.setContentDescription(p.reason == null ? p.title : p.title + ". " + p.reason);

        ImageView art = new ImageView(ctx);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        card.addView(art, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        View scrim = new View(ctx);
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{Color.argb(220, 0, 0, 0), Color.argb(0, 0, 0, 0)}));
        card.addView(scrim, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48), Gravity.BOTTOM));

        TextView title = new TextView(ctx);
        title.setText(p.title);
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        tl.setMargins(dp(10), 0, dp(10), dp(8));
        card.addView(title, tl);

        if (!firstRow && !p.badge.isEmpty()) {
            TextView badge = new TextView(ctx);
            badge.setText(p.mine ? p.badge : ctx.getString(R.string.picks_not_mine, p.badge));
            badge.setTextColor(Color.WHITE);
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setPadding(dp(6), dp(2), dp(6), dp(2));
            GradientDrawable chip = new GradientDrawable();
            chip.setColor(Color.argb(160, 0, 0, 0));
            chip.setCornerRadius(dp(5));
            badge.setBackground(chip);
            FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
            bl.setMargins(dp(8), dp(8), 0, 0);
            card.addView(badge, bl);
        }

        GradientDrawable ring = new GradientDrawable();
        ring.setCornerRadius(dp(12));
        ring.setStroke(dp(3), Color.WHITE);
        card.setOnFocusChangeListener((v, focused) -> {
            v.setForeground(focused ? ring : null);
            v.animate().scaleX(focused ? 1.08f : 1f).scaleY(focused ? 1.08f : 1f).setDuration(150).start();
            v.setTranslationZ(focused ? dp(6) : 0);
            if (focused) {
                host.onPickFocused();
                View parent = (View) v.getParent().getParent();
                if (parent instanceof HorizontalScrollView) {
                    // The focused card lines up with the row title; cards before it scroll out of sight
                    // instead of hanging half-cut over the screen's left edge.
                    ((HorizontalScrollView) parent).smoothScrollTo(Math.max(0, v.getLeft() - dp(8)), 0);
                }
            }
        });
        card.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            ViewGroup row = (ViewGroup) v.getParent();
            int index = row.indexOfChild(v);
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP && (firstRow || !hasCards(appRow))) {
                host.focusDock();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) return focusIn(appRow, index);
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (firstRow) focusIn(allRow, index);
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) return index == 0;
            if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) return index == row.getChildCount() - 1;
            return false;
        });
        card.setOnClickListener(v -> open(p));

        if (p.image != null) {
            pictures.execute(() -> {
                Bitmap b = image(p.image);
                if (b != null) main.post(() -> {
                    if (!destroyed) art.setImageBitmap(b);
                });
            });
        }
        return card;
    }

    private static boolean hasCards(LinearLayout row) {
        return row.getChildCount() > 0 && row.getChildAt(0).isFocusable();
    }

    /** The first row's stand-in while the focused app has no picks: same height, not focusable. */
    private View placeholder(String text) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextColor(Color.argb(150, 255, 255, 255));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(CARD_H)));
        return t;
    }

    private boolean focusIn(LinearLayout row, int index) {
        if (!hasCards(row)) return true;
        row.getChildAt(Math.min(index, row.getChildCount() - 1)).requestFocus();
        return true;
    }

    /** Only ever opens the add-on itself, whatever the intent string says. */
    private void open(Pick p) {
        Intent intent = null;
        if (p.intent != null) {
            try {
                intent = Intent.parseUri(p.intent, Intent.URI_INTENT_SCHEME);
                intent.setSelector(null);
                intent.setPackage(ADDON);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                intent.removeFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION);
                ResolveInfo ri = ctx.getPackageManager().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
                if (ri == null || ri.activityInfo == null || !ADDON.equals(ri.activityInfo.packageName)) intent = null;
            } catch (Exception bad) {
                intent = null;
            }
        }
        if (intent == null) intent = ctx.getPackageManager().getLeanbackLaunchIntentForPackage(ADDON);
        if (intent == null) return;
        try {
            ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w(TAG, "open failed: " + e);
        }
    }

    private TextView title(int color) {
        TextView t = new TextView(ctx);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, dp(6), 0, dp(2));
        t.setVisibility(View.GONE);
        return t;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(ctx);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setClipChildren(false);
        r.setClipToPadding(false);
        // A screen's width of room after the last card, so every card, the last ones too, can scroll to the row's
        // start: the focus stays put at the left and no half card is left peeking in before it.
        r.setPaddingRelative(dp(8), dp(5), ctx.getResources().getDisplayMetrics().widthPixels, dp(5));
        return r;
    }

    private HorizontalScrollView scroller(LinearLayout row) {
        HorizontalScrollView s = new HorizontalScrollView(ctx);
        s.setHorizontalScrollBarEnabled(false);
        s.setOverScrollMode(View.OVER_SCROLL_NEVER);
        // Clipped at its own edges (clipToPadding), so scrolled-away cards don't show left of the
        // row. The row's start padding, pulled back by the same negative margin here, leaves room for the
        // focused card's 1.08 zoom at the left edge.
        s.setClipChildren(false);
        s.setClipToPadding(true);
        s.setPadding(0, 1, 0, 1);   // ViewGroup clips to padding only when some padding is set
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMarginStart(-dp(8));
        s.setLayoutParams(lp);
        s.setVisibility(View.GONE);
        s.addView(row);
        return s;
    }

    /** A dark colour of its own for each title, so cards without a picture still differ. */
    private static int tint(String title, float value) {
        float hue = (title == null ? 0 : (title.hashCode() & 0x7fffffff) % 360);
        return Color.HSVToColor(new float[]{hue, 0.45f, value});
    }

    private int dp(int v) {
        return Math.round(v * density);
    }
}
