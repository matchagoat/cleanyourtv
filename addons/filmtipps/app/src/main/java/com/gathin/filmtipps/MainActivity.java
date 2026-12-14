package com.gathin.filmtipps;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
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
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The one screen: a large picture of the focused title with why it was picked and where it streams, and one row of
 * posters below. Calm and dark, one thing in focus at a time. Up reaches the two pills (which services, refresh);
 * OK on a poster opens its panel: open the streaming app, rate it, watchlist, or "not for me". Back closes the panel,
 * then the app.
 */
public class MainActivity extends Activity {

    static final int BG = 0xFF0B0B0F;
    static final int TEXT = 0xFFF5F5F7;
    static final int DIM = 0xB3F5F5F7;
    static final int FAINT = 0x66F5F5F7;
    static final int ACCENT = 0xFFFFB340;
    /** Refresh on open when the last one is older than this. */
    static final long STALE = 12L * 3600 * 1000;
    /** A Title.key() to open the panel of, as Home's rows ask (PicksProvider's open_intent). */
    public static final String EXTRA_TITLE = "com.gathin.filmtipps.TITLE";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService work = Executors.newSingleThreadExecutor();
    private Store store;
    private Engine engine;
    private Images images;
    private Apps apps;
    private SharedPreferences prefs;

    private FrameLayout root;
    private ImageView backdrop;
    private TextView heroTitle, heroMeta, heroReason, heroOverview, status, rowLabel;
    private LinearLayout heroProviders, row;
    private HorizontalScrollView rowScroll;
    private TextView pillServices, pillRefresh;
    private Panel panel;

    private List<Recommender.Pick> picks = new ArrayList<>();
    private boolean onlyMine;
    private boolean busy;
    private int focused;
    private String pendingTitle;
    private final Runnable showBackdrop = this::showBackdrop;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        store = new Store(getFilesDir());
        engine = new Engine(store);
        images = new Images(getCacheDir());
        prefs = getSharedPreferences("filmtipps", MODE_PRIVATE);
        onlyMine = prefs.getBoolean("onlyMine", false);
        pendingTitle = getIntent().getStringExtra(EXTRA_TITLE);
        build();
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        pendingTitle = intent.getStringExtra(EXTRA_TITLE);
        if (pendingTitle != null && !picks.isEmpty()) show(picks, focused);
    }

    @Override
    protected void onStart() {
        super.onStart();
        apps = new Apps(this);
        // The cached list at once, then a refresh when it is old or there is none.
        work.execute(() -> {
            List<Recommender.Pick> cached = engine.rank(onlyMine);
            main.post(() -> {
                show(cached, 0);
                boolean stale = System.currentTimeMillis() - prefs.getLong("refreshed", 0) > STALE;
                if (cached.isEmpty() || stale) refresh();
            });
        });
    }

    @Override
    protected void onDestroy() {
        work.shutdownNow();
        images.shutdown();
        super.onDestroy();
    }

    // --- layout ---

    private void build() {
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);

        backdrop = new ImageView(this);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backdrop.setAlpha(0f);
        root.addView(backdrop, match());
        // Darken toward the text on the left and toward the row at the bottom.
        View left = new View(this);
        left.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[] {0xF20B0B0F, 0xB30B0B0F, 0x000B0B0F}));
        root.addView(left, match());
        View bottom = new View(this);
        bottom.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[] {0xFF0B0B0F, 0xCC0B0B0F, 0x000B0B0F}));
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-1, dp(330), Gravity.BOTTOM);
        root.addView(bottom, bl);

        // Top: the name, and two pills on the right.
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = text(15, TEXT, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        brand.setText("Für dich");
        brand.setLetterSpacing(0.02f);
        top.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        pillServices = pill();
        pillServices.setOnClickListener(v -> toggleServices());
        top.addView(pillServices);
        pillRefresh = pill();
        pillRefresh.setText("Aktualisieren");
        pillRefresh.setOnClickListener(v -> refresh());
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-2, -2);
        pl.leftMargin = dp(10);
        top.addView(pillRefresh, pl);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        tl.setMargins(dp(48), dp(28), dp(48), 0);
        root.addView(top, tl);
        updatePills();

        // The hero: title, details, why, story, services.
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        heroTitle = text(34, TEXT, Typeface.create("sans-serif-medium", Typeface.BOLD));
        heroTitle.setMaxLines(2);
        heroTitle.setEllipsize(TextUtils.TruncateAt.END);
        hero.addView(heroTitle);
        heroMeta = text(13, DIM, Typeface.create("sans-serif", Typeface.NORMAL));
        hero.addView(heroMeta, margins(0, 6, 0, 0));
        heroReason = text(14, ACCENT, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        hero.addView(heroReason, margins(0, 12, 0, 0));
        heroOverview = text(14, DIM, Typeface.create("sans-serif-light", Typeface.NORMAL));
        heroOverview.setMaxLines(3);
        heroOverview.setEllipsize(TextUtils.TruncateAt.END);
        heroOverview.setLineSpacing(0, 1.15f);
        hero.addView(heroOverview, margins(0, 8, 0, 0));
        heroProviders = new LinearLayout(this);
        hero.addView(heroProviders, margins(0, 14, 0, 0));
        // Anchored above the row's label, so a two-line title or a long story grows upward, never into the row.
        FrameLayout.LayoutParams hl = new FrameLayout.LayoutParams(dp(470), -2, Gravity.BOTTOM);
        hl.setMargins(dp(48), 0, 0, dp(262));
        root.addView(hero, hl);

        // The row.
        rowLabel = text(13, DIM, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        rowLabel.setText("Empfehlungen");
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM);
        ll.setMargins(dp(48), 0, 0, dp(222));
        root.addView(rowLabel, ll);
        rowScroll = new HorizontalScrollView(this);
        rowScroll.setHorizontalScrollBarEnabled(false);
        rowScroll.setClipChildren(false);
        rowScroll.setClipToPadding(false);
        rowScroll.setPadding(dp(48), dp(16), dp(48), dp(16));
        row = new LinearLayout(this);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        rowScroll.addView(row);
        FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(-1, dp(200), Gravity.BOTTOM);
        rl.bottomMargin = dp(24);
        root.addView(rowScroll, rl);

        status = text(15, DIM, Typeface.create("sans-serif-light", Typeface.NORMAL));
        status.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(dp(560), -2, Gravity.CENTER);
        root.addView(status, sl);

        TextView credit = text(9, FAINT, Typeface.create("sans-serif", Typeface.NORMAL));
        credit.setText("Daten: TMDB · Streaming: JustWatch. Nicht von TMDB unterstützt oder zertifiziert.");
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        cl.setMargins(0, 0, dp(48), dp(10));
        root.addView(credit, cl);

        panel = new Panel();
        root.addView(panel.view, new FrameLayout.LayoutParams(dp(360), -1, Gravity.END));
        setContentView(root);
    }

    // --- data ---

    private void refresh() {
        if (busy) return;
        String key = store.key();
        if (key.isEmpty()) {
            setStatus("Es fehlt noch der TMDB-Schlüssel.\nAm Computer: addons/filmtipps/setup.sh --key DEIN_SCHLÜSSEL");
            return;
        }
        busy = true;
        updatePills();
        if (picks.isEmpty()) setStatus("Suche passende Filme …");
        Tmdb tmdb = new Tmdb(key, "de-DE", "DE");
        boolean mine = onlyMine;
        work.execute(() -> {
            try {
                List<Recommender.Pick> p = engine.refresh(tmdb, mine,
                        what -> main.post(() -> { if (picks.isEmpty()) setStatus(what); }));
                prefs.edit().putLong("refreshed", System.currentTimeMillis()).apply();
                prefetch();
                PicksProvider.changed(this);
                main.post(() -> {
                    busy = false;
                    updatePills();
                    show(p, focused);
                });
            } catch (Exception e) {
                main.post(() -> {
                    busy = false;
                    updatePills();
                    if (picks.isEmpty()) setStatus("Keine Verbindung zu TMDB.\n" + e.getMessage());
                    else Toast.makeText(this, "Aktualisieren ging nicht: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    /**
     * Downloads the pictures Home's rows use (PicksProvider's *_uri columns), as Home itself can't go online. Runs on
     * the refresh thread, before Home is told the list changed, and covers every pick in every service's row, not
     * only the ones this screen shows.
     */
    private void prefetch() {
        for (Recommender.Pick p : engine.rank(false)) {
            Title t = p.title;
            if (t.poster != null) Images.download(getCacheDir(), Tmdb.IMAGES + "w342" + t.poster);
            if (t.backdrop != null) Images.download(getCacheDir(), Tmdb.IMAGES + "w780" + t.backdrop);
        }
    }

    private void rerank(int keepAt) {
        boolean mine = onlyMine;
        work.execute(() -> {
            List<Recommender.Pick> p = engine.rank(mine);
            PicksProvider.changed(this);
            main.post(() -> show(p, keepAt));
        });
    }

    private void toggleServices() {
        onlyMine = !onlyMine;
        prefs.edit().putBoolean("onlyMine", onlyMine).apply();
        updatePills();
        rerank(0);
    }

    private void show(List<Recommender.Pick> list, int focusAt) {
        picks = list;
        row.removeAllViews();
        if (list.isEmpty()) {
            if (!busy) setStatus(store.key().isEmpty()
                    ? "Es fehlt noch der TMDB-Schlüssel.\nAm Computer: addons/filmtipps/setup.sh --key DEIN_SCHLÜSSEL"
                    : onlyMine ? "Bei deinen Diensten läuft gerade nichts Passendes.\nOben auf „Alle Dienste“ umschalten."
                    : "Noch keine Empfehlungen. Oben auf „Aktualisieren“.");
            clearHero();
            pillRefresh.requestFocus();
            return;
        }
        status.setVisibility(View.GONE);
        rowLabel.setText(onlyMine ? "Empfehlungen · auf deinen Diensten" : "Empfehlungen");
        for (int i = 0; i < list.size(); i++) row.addView(poster(i, list.get(i)));
        int at = Math.max(0, Math.min(focusAt, list.size() - 1));
        Recommender.Pick openNow = null;
        if (pendingTitle != null) {
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i).title.key().equals(pendingTitle)) { at = i; openNow = list.get(i); break; }
            }
            pendingTitle = null;
        }
        focused = at;
        View v = row.getChildAt(at);
        v.post(v::requestFocus);
        hero(at);
        if (openNow != null) {
            Recommender.Pick p = openNow;
            v.post(() -> panel.open(p));
        }
    }

    // --- views ---

    private View poster(int index, Recommender.Pick p) {
        FrameLayout card = new FrameLayout(this);
        card.setFocusable(true);
        card.setFocusableInTouchMode(true);
        card.setClipToOutline(true);
        card.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(10));
            }
        });
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF1C1C22);
        card.setBackground(bg);
        TextView name = text(12, DIM, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setText(p.title.name);
        name.setGravity(Gravity.CENTER);
        name.setPadding(dp(8), 0, dp(8), 0);
        card.addView(name, new FrameLayout.LayoutParams(-1, -1));
        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        card.addView(img, match());
        images.into(img, p.title.poster, "w342");
        if (p.onWatchlist) {
            View dot = new View(this);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(ACCENT);
            dot.setBackground(d);
            FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(dp(8), dp(8), Gravity.TOP | Gravity.END);
            dl.setMargins(0, dp(8), dp(8), 0);
            card.addView(dot, dl);
        }
        card.setOnFocusChangeListener((v, has) -> {
            v.animate().scaleX(has ? 1.1f : 1f).scaleY(has ? 1.1f : 1f).translationZ(has ? dp(12) : 0)
                    .setDuration(160).start();
            if (has) {
                focused = index;
                hero(index);
            }
        });
        card.setOnClickListener(v -> panel.open(picks.get(index)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(112), dp(168));
        lp.rightMargin = dp(18);
        lp.gravity = Gravity.CENTER_VERTICAL;
        card.setLayoutParams(lp);
        return card;
    }

    private void hero(int index) {
        if (index >= picks.size()) return;
        Recommender.Pick p = picks.get(index);
        Title t = p.title;
        heroTitle.setText(t.name);
        List<String> meta = new ArrayList<>();
        if (t.year > 0) meta.add(String.valueOf(t.year));
        int g = 0;
        for (String name : t.genreNames.values()) if (g++ < 2) meta.add(name);
        if (t.voteCount >= 20) meta.add(String.format(java.util.Locale.GERMANY, "★ %.1f", t.voteAverage));
        if (Title.TV.equals(t.type)) meta.add("Serie");
        heroMeta.setText(TextUtils.join("  ·  ", meta));
        heroReason.setText(p.reason);
        heroOverview.setText(t.overview);
        // A title on two lines leaves room for two lines of story, so the block keeps clear of the top bar.
        heroOverview.setMaxLines(3);
        heroTitle.post(() -> heroOverview.setMaxLines(heroTitle.getLineCount() > 1 ? 2 : 3));
        heroProviders.removeAllViews();
        List<String> mine = store.services();
        for (Provider pr : t.providers) {
            if (heroProviders.getChildCount() >= 4) break;
            boolean isMine = pr.isOneOf(mine);
            TextView chip = text(11, isMine ? BG : TEXT, Typeface.create("sans-serif-medium", Typeface.NORMAL));
            chip.setText(pr.name + (Provider.ADS.equals(pr.kind) || Provider.FREE.equals(pr.kind) ? " · gratis" : ""));
            chip.setPadding(dp(10), dp(4), dp(10), dp(4));
            GradientDrawable d = new GradientDrawable();
            d.setCornerRadius(dp(12));
            if (isMine) d.setColor(TEXT);
            else {
                d.setColor(0x1FF5F5F7);
                d.setStroke(dp(1), 0x40F5F5F7);
            }
            chip.setBackground(d);
            heroProviders.addView(chip, margins(0, 0, 8, 0));
        }
        // The picture follows a little later, so scrolling along the row stays smooth.
        main.removeCallbacks(showBackdrop);
        main.postDelayed(showBackdrop, 280);
    }

    private void showBackdrop() {
        if (focused >= picks.size()) return;
        Title t = picks.get(focused).title;
        String path = t.backdrop != null ? t.backdrop : t.poster;
        String want = path;
        backdrop.setTag(want);
        if (path == null) {
            backdrop.animate().alpha(0f).setDuration(200).start();
            return;
        }
        images.load(path, t.backdrop != null ? "w1280" : "w780", b -> {
            if (!want.equals(backdrop.getTag())) return;
            backdrop.animate().cancel();
            backdrop.setAlpha(0.35f);
            backdrop.setImageBitmap(b);
            backdrop.animate().alpha(1f).setDuration(350).start();
        });
    }

    private void clearHero() {
        heroTitle.setText("");
        heroMeta.setText("");
        heroReason.setText("");
        heroOverview.setText("");
        heroProviders.removeAllViews();
        backdrop.setAlpha(0f);
    }

    private void setStatus(String s) {
        status.setText(s);
        status.setVisibility(View.VISIBLE);
    }

    private void updatePills() {
        pillServices.setText(onlyMine ? "Nur meine Dienste" : "Alle Dienste");
        pillRefresh.setText(busy ? "Lädt …" : "Aktualisieren");
    }

    private TextView pill() {
        TextView p = text(12, TEXT, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        p.setFocusable(true);
        p.setPadding(dp(14), dp(6), dp(14), dp(6));
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(16));
        d.setColor(0x26F5F5F7);
        p.setBackground(d);
        p.setOnFocusChangeListener((v, has) -> {
            d.setColor(has ? TEXT : 0x26F5F5F7);
            ((TextView) v).setTextColor(has ? BG : TEXT);
        });
        return p;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getKeyCode() == KeyEvent.KEYCODE_BACK && panel.isOpen()) {
            panel.close();
            return true;
        }
        if (e.getAction() == KeyEvent.ACTION_DOWN && e.getKeyCode() == KeyEvent.KEYCODE_MENU && !panel.isOpen()) {
            toggleServices();
            return true;
        }
        return super.dispatchKeyEvent(e);
    }

    // --- the panel for one title ---

    private final class Panel {
        final LinearLayout view = new LinearLayout(MainActivity.this);
        final LinearLayout actions = new LinearLayout(MainActivity.this);
        final TextView title = text(22, TEXT, Typeface.create("sans-serif-medium", Typeface.BOLD));
        final TextView sub = text(12, DIM, Typeface.create("sans-serif", Typeface.NORMAL));
        Recommender.Pick pick;

        Panel() {
            view.setOrientation(LinearLayout.VERTICAL);
            view.setPadding(dp(28), dp(40), dp(28), dp(28));
            view.setBackgroundColor(0xF2141418);
            view.setVisibility(View.GONE);
            view.setTranslationX(dp(360));
            view.addView(title);
            view.addView(sub, margins(0, 6, 0, 18));
            actions.setOrientation(LinearLayout.VERTICAL);
            view.addView(actions);
        }

        boolean isOpen() {
            return view.getVisibility() == View.VISIBLE;
        }

        void open(Recommender.Pick p) {
            pick = p;
            title.setText(p.title.name);
            sub.setText(p.reason);
            actions.removeAllViews();
            View first = null;
            List<Provider> notInstalled = new ArrayList<>();
            for (Provider pr : p.title.providers) {
                String pkg = apps.packageFor(pr);
                if (pkg == null) {
                    notInstalled.add(pr);
                    continue;
                }
                View b = button("▶  In " + pr.name + " öffnen", v -> {
                    if (apps.open(pkg)) {
                        Toast.makeText(MainActivity.this, "Suche dort nach „" + p.title.name + "“",
                                Toast.LENGTH_LONG).show();
                    }
                });
                if (first == null) first = b;
            }
            if (!notInstalled.isEmpty()) {
                List<String> names = new ArrayList<>();
                for (Provider pr : notInstalled) names.add(pr.name);
                TextView also = text(12, FAINT, Typeface.create("sans-serif", Typeface.NORMAL));
                also.setText("Auch bei: " + TextUtils.join(", ", names));
                actions.addView(also, margins(4, 2, 0, 14));
            }
            Entry own = engine.entryFor(p.title);
            boolean onList = own != null && Entry.WATCHLIST.equals(own.status);
            View rate = button("Gesehen – bewerten", v -> rating());
            if (first == null) first = rate;
            button(onList ? "Von der Watchlist nehmen" : "Auf die Watchlist", v -> {
                if (onList) engine.judge(p.title, Entry.SKIP, 0);
                else engine.judge(p.title, Entry.WATCHLIST, 0);
                done(onList ? "Von der Watchlist genommen" : "Auf der Watchlist");
            });
            button("Kein Interesse", v -> {
                engine.judge(p.title, Entry.SKIP, 0);
                done("Kommt nicht mehr");
            });
            view.setVisibility(View.VISIBLE);
            view.animate().translationX(0).setDuration(200).start();
            View f = first;
            f.post(f::requestFocus);
        }

        /** Eleven steps, as in the person's own sheet: 11 is for the very best. */
        void rating() {
            actions.removeAllViews();
            TextView hint = text(13, DIM, Typeface.create("sans-serif", Typeface.NORMAL));
            hint.setText("Wie fandest du ihn?");
            actions.addView(hint, margins(4, 0, 0, 10));
            LinearLayout grid = null;
            View eight = null;
            for (int n = 1; n <= 11; n++) {
                if ((n - 1) % 4 == 0) {
                    grid = new LinearLayout(MainActivity.this);
                    actions.addView(grid, margins(0, 0, 0, 8));
                }
                int score = n;
                TextView b = pillButton(String.valueOf(n));
                b.setOnClickListener(v -> {
                    engine.judge(pick.title, Entry.SEEN, score);
                    done(score + "/10 gespeichert");
                });
                grid.addView(b, new LinearLayout.LayoutParams(dp(64), dp(44)));
                ((LinearLayout.LayoutParams) b.getLayoutParams()).rightMargin = dp(8);
                if (n == 8) eight = b;
            }
            View f = eight;
            f.post(f::requestFocus);
        }

        void done(String what) {
            Toast.makeText(MainActivity.this, what, Toast.LENGTH_SHORT).show();
            close();
            rerank(focused);
        }

        void close() {
            view.animate().translationX(dp(360)).setDuration(180)
                    .withEndAction(() -> view.setVisibility(View.GONE)).start();
            View v = focused < row.getChildCount() ? row.getChildAt(focused) : null;
            if (v != null) v.requestFocus();
        }

        View button(String label, View.OnClickListener click) {
            TextView b = pillButton(label);
            b.setGravity(Gravity.CENTER_VERTICAL);
            b.setPadding(dp(16), 0, dp(16), 0);
            b.setOnClickListener(click);
            actions.addView(b, new LinearLayout.LayoutParams(-1, dp(44)));
            ((LinearLayout.LayoutParams) b.getLayoutParams()).bottomMargin = dp(10);
            return b;
        }

        TextView pillButton(String label) {
            TextView b = text(14, TEXT, Typeface.create("sans-serif-medium", Typeface.NORMAL));
            b.setText(label);
            b.setGravity(Gravity.CENTER);
            b.setFocusable(true);
            GradientDrawable d = new GradientDrawable();
            d.setCornerRadius(dp(10));
            d.setColor(0x1FF5F5F7);
            b.setBackground(d);
            b.setOnFocusChangeListener((v, has) -> {
                d.setColor(has ? TEXT : 0x1FF5F5F7);
                ((TextView) v).setTextColor(has ? BG : TEXT);
            });
            return b;
        }
    }

    // --- small helpers ---

    private TextView text(float sp, int color, Typeface face) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(face);
        t.setIncludeFontPadding(false);
        return t;
    }

    private LinearLayout.LayoutParams margins(int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    private static FrameLayout.LayoutParams match() {
        return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
