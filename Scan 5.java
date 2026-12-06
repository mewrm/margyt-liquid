package cat.mewrm.liquid;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Shader;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import android.widget.ImageView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Finds the opaque dark layers of a window and swaps them for the moving background.
 *
 * Activity windows: the wallpaper becomes the window background. Dark layers that cover the whole window
 * turn transparent, big panels get a clipped copy of the same picture, small cards become frosted glass.
 * Dialogs, popups and bottom sheets: a big dark body gets its own wallpaper cut to its corners.
 */
final class Scan {
    private Scan() {}

    static final int ID_UNKNOWN = -2;
    private static final String[] SKIP_WORDS = {"live", "record", "recorder", "camera", "detail", "shoot"};
    private static final String[] NO_PROBE = {"Bitmap", "NinePatch", "Vector", "Image", "Gif", "Animat", "Movie", "Picture", "Lottie"};

    // originals of every view we touched, and the drawables we put there
    static final WeakHashMap<View, Drawable> saved = new WeakHashMap<View, Drawable>();
    static final WeakHashMap<Drawable, Boolean> ours = new WeakHashMap<Drawable, Boolean>();
    static final WeakHashMap<Activity, Hook> hooks = new WeakHashMap<Activity, Hook>();
    static final WeakHashMap<Activity, String> skipped = new WeakHashMap<Activity, String>();
    static final WeakHashMap<View, DlgHook> dialogs = new WeakHashMap<View, DlgHook>();
    private static final HashMap<Class<?>, Method[]> FILL = new HashMap<Class<?>, Method[]>();
    static WeakReference<Activity> current;
    private static boolean rootsBroken;
    private static Handler handler;
    private static boolean ticking;
    private static int tickNo;
    private static int knownCrashes = -1;

    // ------------------------------------------------------------ lifecycle

    static boolean excluded(Activity a) {
        String n = a.getClass().getName();
        if (n.contains("cat.narezany")) return true;       // margy t's own screens stay untouched
        return Engine.hasWord(n, SKIP_WORDS);
    }

    static boolean isProfileActivity(Activity a) {
        return Engine.hasWord(a.getClass().getName(), "profile");
    }

    private static boolean floating(Activity a) {
        try {
            // only real floating windows are skipped: many TikTok screens are "translucent" for the swipe-back
            // animation and are full screens all the same
            TypedArray ta = a.getTheme().obtainStyledAttributes(new int[]{android.R.attr.windowIsFloating});
            boolean r = ta.getBoolean(0, false);
            ta.recycle();
            return r;
        } catch (Throwable e) { return false; }
    }

    static void attach(Activity a) {
        if (!Cfg.on || a == null || skipped.containsKey(a)) return;
        if (excluded(a)) { skipped.put(a, "excluded by name"); return; }
        if (floating(a)) { skipped.put(a, "floating window"); return; }
        Hook h = hooks.get(a);
        if (h == null) {
            View decor = a.getWindow().getDecorView();
            if (decor == null) return;
            h = new Hook(a, decor);
            hooks.put(a, h);
            decor.getViewTreeObserver().addOnGlobalLayoutListener(h);
        }
        h.request(0);
    }

    static void resumed(Activity a) {
        current = new WeakReference<Activity>(a);
        Clock.I.resume();
    }

    static void paused() { Clock.I.pause(); }

    /** Put everything back exactly as the app had it. */
    static void restoreAll() {
        ArrayList<Map.Entry<View, Drawable>> list = new ArrayList<Map.Entry<View, Drawable>>(saved.entrySet());
        for (Map.Entry<View, Drawable> e : list) {
            View v = e.getKey();
            if (v == null) continue;
            try {
                Drawable now = v.getBackground();
                if (now != null && ours.containsKey(now)) v.setBackground(e.getValue());
            } catch (Throwable ignore) { }
        }
        saved.clear();
        for (Map.Entry<Activity, Hook> e : new ArrayList<Map.Entry<Activity, Hook>>(hooks.entrySet())) {
            if (e.getValue() != null) e.getValue().uninstall();
        }
        Clock.I.clear();
    }

    static void rescanAll() {
        for (Map.Entry<Activity, Hook> e : new ArrayList<Map.Entry<Activity, Hook>>(hooks.entrySet())) {
            if (e.getValue() != null) e.getValue().request(0);
        }
        for (Map.Entry<View, DlgHook> e : new ArrayList<Map.Entry<View, DlgHook>>(dialogs.entrySet())) {
            if (e.getValue() != null) e.getValue().request(0);
        }
    }

    // ------------------------------------------------------------ ticker

    private static final Runnable TICK = new Runnable() {
        @Override public void run() {
            try { if (Cfg.on) tick(); } catch (Throwable e) { Guard.fail("tick", e); }
            if (ticking && handler != null) handler.postDelayed(this, 700);
        }
    };

    /** A slow heartbeat: finds windows that appeared without any event and re-checks the current screen. */
    /** Runs something on the main thread after a delay. */
    static void later(Runnable r, long ms) {
        try {
            if (handler == null) handler = new Handler(Looper.getMainLooper());
            handler.postDelayed(r, ms);
        } catch (Throwable e) { Guard.fail("later", e); }
    }

    static void startTicker() {
        if (ticking) return;
        try {
            if (handler == null) handler = new Handler(Looper.getMainLooper());
            ticking = true;
            handler.postDelayed(TICK, 700);
            handler.postDelayed(VERIFY, 300);
        } catch (Throwable e) { ticking = false; }
    }

    static void stopTicker() {
        ticking = false;
        if (handler != null) { handler.removeCallbacks(TICK); handler.removeCallbacks(VERIFY); }
    }

    // ------------------------------------------------------- self-repair

    private static final Runnable VERIFY = new Runnable() {
        @Override public void run() {
            try { if (Cfg.on && Clock.I.isResumed()) verify(); } catch (Throwable e) { Guard.fail("verify", e); }
            if (ticking && handler != null) handler.postDelayed(this, 150);
        }
    };
    static int repairs;
    static String lastRepair = "-";

    /** The app likes to set its own background again (touch, drag, theme change): notice within 150 ms and convert again. */
    private static void verify() {
        if (saved.isEmpty()) return;
        ArrayList<View> bad = null;
        for (View v : new ArrayList<View>(saved.keySet())) {
            if (v == null || !v.isAttachedToWindow()) continue;
            Drawable now = v.getBackground();
            if (now != null && ours.containsKey(now)) continue;
            if (bad == null) bad = new ArrayList<View>();
            bad.add(v);
        }
        if (bad == null) return;
        for (View v : bad) {
            saved.remove(v);                          // one report per reset; the scan puts it back if it converts again
            repairs++;
            lastRepair = v.getClass().getSimpleName() + " " + v.getWidth() + "x" + v.getHeight();
            requestFor(v.getRootView());
        }
    }

    private static void requestFor(View root) {
        if (root == null) return;
        for (Hook h : new ArrayList<Hook>(hooks.values())) {
            if (h != null && h.decorRef.get() == root) { h.request(0); return; }
        }
        DlgHook d = dialogs.get(root);
        if (d != null) d.request(0);
    }

    private static void tick() {
        if (!Clock.I.isResumed()) return;
        tickNo++;
        poll();
        if (tickNo % 2 == 0 && current != null) {
            Activity a = current.get();
            Hook h = a == null ? null : hooks.get(a);
            if (h != null) h.request(0);
        }
        if (tickNo % 6 == 0) {
            int n = Bridge.recentCrashes();
            if (knownCrashes < 0) {
                knownCrashes = n;                      // first look: just remember, nothing to undo
            } else if (n != knownCrashes) {
                knownCrashes = n;
                if (Liquid.pc != null) Cfg.load(Liquid.pc);
                Clock.I.resetLevel();
                Bridge.publish();
                restoreAll();
                rescanAll();
            }
        }
    }

    // -------------------------------------------------------------- hooks

    /** Per activity: debounced re-scan on layout changes. */
    static final class Hook implements ViewTreeObserver.OnGlobalLayoutListener, Runnable {
        final WeakReference<Activity> act;
        final WeakReference<View> decorRef;
        Wall wall;
        Drawable windowOrig;
        boolean installed;
        int profileId = ID_UNKNOWN;
        boolean queued;
        long lastRun;
        Fade fade;
        WeakReference<View> fadeOn;
        boolean fadeAsLayer;
        // numbers for the diagnostic snapshot
        int lastLarge, lastChanged;
        String lastBanner = "-", lastFeed = "-";

        Hook(Activity a, View decor) {
            act = new WeakReference<Activity>(a);
            decorRef = new WeakReference<View>(decor);
        }

        void request(long delay) {
            View d = decorRef.get();
            if (d == null || queued) return;
            queued = true;
            d.postDelayed(this, delay);
        }

        @Override public void onGlobalLayout() {
            if (queued) return;
            long since = System.currentTimeMillis() - lastRun;
            request(since > 160 ? 40 : 160 - since);
        }

        @Override public void run() {
            queued = false;
            lastRun = System.currentTimeMillis();
            Activity a = act.get();
            View d = decorRef.get();
            if (a == null || d == null || !Cfg.on) return;
            try { scanActivity(this, a, d); } catch (Throwable e) { Guard.fail("scan", e); }
        }

        void uninstall() {
            Activity a = act.get();
            View d = decorRef.get();
            if (installed && a != null && d != null && d.getBackground() == wall) {
                try { a.getWindow().setBackgroundDrawable(windowOrig); } catch (Throwable ignore) { }
            }
            installed = false;
            dropFade();
            wall = null;
        }

        void dropFade() {
            if (fade != null && fadeOn != null) {
                View v = fadeOn.get();
                if (v != null) {
                    try {
                        if (fadeAsLayer) {
                            Drawable o = saved.get(v);
                            Drawable now = v.getBackground();
                            if (o != null && now != null && ours.containsKey(now)) v.setBackground(o);
                        } else {
                            v.getOverlay().remove(fade);
                        }
                    } catch (Throwable ignore) { }
                }
            }
            fade = null;
            fadeOn = null;
            fadeAsLayer = false;
        }
    }

    /** Per dialog / popup / bottom sheet window. */
    static final class DlgHook implements ViewTreeObserver.OnGlobalLayoutListener, Runnable {
        final WeakReference<View> rootRef;
        boolean queued;
        long lastRun;

        DlgHook(View root) { rootRef = new WeakReference<View>(root); }

        void request(long delay) {
            View d = rootRef.get();
            if (d == null || queued) return;
            queued = true;
            d.postDelayed(this, delay);
        }

        @Override public void onGlobalLayout() {
            if (queued) return;
            long since = System.currentTimeMillis() - lastRun;
            request(since > 160 ? 40 : 160 - since);
        }

        @Override public void run() {
            queued = false;
            lastRun = System.currentTimeMillis();
            View r = rootRef.get();
            if (r == null || !Cfg.on || !Cfg.sheets) return;
            try { scanSheet(r); } catch (Throwable e) { Guard.fail("sheet", e); }
        }
    }

    // ------------------------------------------------------------ scanning

    private static final class Ctx {
        int w, h;
        float dp;
        boolean sheet, profileAct;
        int profileId;
        int large, changed;
        boolean inFeed;
        View feed;
        View banner;
        int bannerH, bannerTop;
        boolean bannerIsBg;
        final List<View> scrims = new ArrayList<View>();
        final int[] loc = new int[2];
    }

    private static boolean isFeedPager(View v) {
        Class<?> k = v.getClass();
        for (int i = 0; i < 4 && k != null && k != Object.class; i++, k = k.getSuperclass()) {
            if (k.getName().endsWith("VerticalViewPager")) return true;
        }
        return false;
    }

    private static int colourOf(Drawable d) {
        return d instanceof ColorDrawable ? ((ColorDrawable) d).getColor() : 0;
    }

    static void scanActivity(Hook h, Activity a, View decor) {
        int w = decor.getWidth(), hh = decor.getHeight();
        if (w <= 0 || hh <= 0) return;
        boolean profileAct = isProfileActivity(a);
        if (profileAct && Cfg.profile == 2) { h.uninstall(); return; }

        if (h.profileId == ID_UNKNOWN) {
            int id = 0;
            try { id = a.getResources().getIdentifier("t7i", "id", a.getPackageName()); } catch (Throwable ignore) { }
            h.profileId = id;
        }
        // the app replaced our window background with its own: forget the install
        if (h.installed && decor.getBackground() != h.wall) h.installed = false;

        Probe.newPass();
        Ctx x = new Ctx();
        x.w = w;
        x.h = hh;
        x.dp = a.getResources().getDisplayMetrics().density;
        x.profileId = h.profileId;
        x.profileAct = profileAct;
        walk(decor, x, false, profileAct, 0);
        hideScrims(x);

        Drawable bg = decor.getBackground();
        boolean darkBg = bg instanceof ColorDrawable && Engine.isDarkSolid(colourOf(bg));
        boolean bgOk = bg == null || bg == h.wall || darkBg;
        boolean wantWall = bgOk && (x.large > 0 || h.installed || darkBg);
        if (wantWall && !h.installed) {
            if (h.wall == null) h.wall = new Wall(Wall.WINDOW, null, null);
            h.windowOrig = bg;
            a.getWindow().setBackgroundDrawable(h.wall);
            h.installed = true;
            Clock.I.add(h.wall);
            Clock.I.update();
        }
        h.lastLarge = x.large;
        h.lastChanged = x.changed;

        if (h.installed && h.wall != null) {
            boolean feedShown = x.feed != null && x.feed.isShown() && x.feed.getWidth() > w * 0.5f;
            h.wall.flat = feedShown && !Cfg.bars;
            h.wall.frozen = feedShown && Cfg.freezeFeed;
            h.lastFeed = x.feed == null ? "-" : (feedShown ? "visible" : "hidden");
            applyBanner(h, x);
        }
        if (Cfg.sheets) poll();
    }

    // ---------------------------------------------------------- banner

    private static boolean bitmapLike(Drawable d) {
        if (d == null) return false;
        String n = d.getClass().getSimpleName();
        return n.contains("Bitmap") || n.contains("Animat") || n.contains("Gif") || n.contains("Image")
            || n.contains("Picture") || n.contains("NinePatch");
    }

    private static void checkBanner(View v, Ctx x, boolean inProfile) {
        if (Cfg.banner != 0 || x.sheet) return;
        if (v.getAlpha() < 0.5f) return;
        boolean known = inProfile || x.profileAct;
        boolean media = (v instanceof ImageView && ((ImageView) v).getDrawable() != null)
            || v instanceof TextureView || v instanceof SurfaceView
            || customLeaf(v);
        boolean bgPicture = !media && !(v instanceof ImageView) && bitmapLike(v.getBackground())
            && !ours.containsKey(v.getBackground());
        if (!media && !bgPicture) return;
        v.getLocationInWindow(x.loc);
        int w = v.getWidth(), hh = v.getHeight();
        if (!Engine.looksLikeBanner(x.loc[1], w, hh, x.w, x.h)) return;
        // the profile page has no id we can rely on: outside a known profile the picture must start at the very top
        if (!known && x.loc[1] > x.h * 0.06f) return;
        if (hh > x.bannerH) { x.banner = v; x.bannerH = hh; x.bannerTop = x.loc[1]; x.bannerIsBg = bgPicture; }
    }

    /** A view of the app's own class (not a plain android one) that draws something by itself: a banner player, a lottie, a custom image. */
    private static boolean customLeaf(View v) {
        if (v instanceof ViewGroup || v instanceof android.widget.TextView) return false;
        String n = v.getClass().getName();
        return !n.startsWith("android.") && !n.startsWith("androidx.");
    }

    /** Dark gradient shades that the app lays over the banner: ours replaces them with a smooth fade. */
    private static void hideScrims(Ctx x) {
        if (x.banner == null || x.scrims.isEmpty()) return;
        int bannerBottom = x.bannerTop + x.bannerH;
        for (View v : x.scrims) {
            Drawable bg = v.getBackground();
            if (bg == null || ours.containsKey(bg)) continue;
            v.getLocationInWindow(x.loc);
            int bottom = x.loc[1] + v.getHeight();
            if (bottom < bannerBottom - x.bannerH / 4) continue;       // a shade that ends well inside the picture stays
            Drawable rep = clear();
            saved.put(v, bg);
            ours.put(rep, Boolean.TRUE);
            v.setBackground(rep);
            x.changed++;
        }
    }

    private static void noteScrim(View v, Ctx x) {
        if (Cfg.banner != 0 || x.sheet || x.scrims.size() >= 6) return;
        if (!(v.getBackground() instanceof GradientDrawable) || ours.containsKey(v.getBackground())) return;
        if (v instanceof ViewGroup) return;
        int w = v.getWidth(), hh = v.getHeight();
        if (w < x.w * 0.85f || hh < x.h * 0.08f || hh > x.h * 0.40f) return;
        v.getLocationInWindow(x.loc);
        if (x.loc[1] > x.h * 0.06f) return;
        x.scrims.add(v);
    }

    private static void applyBanner(Hook h, Ctx x) {
        View b = x.banner;
        if (b == null || Cfg.banner != 0) {
            if (h.wall != null) h.wall.setBanner(null);
            h.dropFade();
            h.lastBanner = "-";
            return;
        }
        h.wall.setBanner(b);
        View old = h.fadeOn == null ? null : h.fadeOn.get();
        if (h.fade == null || old != b) {
            h.dropFade();
            h.fade = new Fade();
            h.fadeOn = new WeakReference<View>(b);
            if (x.bannerIsBg) {
                // picture is the view's own background: put the fade into the background, under the children
                Drawable orig = b.getBackground();
                LayerDrawable layer = new LayerDrawable(new Drawable[]{orig, h.fade});
                saved.put(b, orig);
                ours.put(layer, Boolean.TRUE);
                b.setBackground(layer);
                h.fadeAsLayer = true;
            } else {
                b.getOverlay().add(h.fade);
                h.fadeAsLayer = false;
            }
        }
        int bw = b.getWidth(), bh = b.getHeight();
        int fh = Engine.fadeHeight(bh, Cfg.fade);
        h.fade.base = h.wall.baseColour();
        h.fade.fadeH = fh;
        if (!h.fadeAsLayer) h.fade.setBounds(0, 0, bw, bh);
        h.fade.invalidateSelf();
        h.lastBanner = (bw + "x" + bh) + (x.bannerIsBg ? " bg" : " view") + " " + b.getClass().getSimpleName() + " fade=" + fh;
    }

    // ------------------------------------------------------------- walk

    private static void walk(View v, Ctx x, boolean inFeed, boolean inProfile, int depth) {
        if (v == null || depth > 60 || v.getVisibility() != View.VISIBLE) return;
        if (x.profileId > 0 && v.getId() == x.profileId) inProfile = true;
        if (!inFeed && isFeedPager(v)) {
            inFeed = true;
            x.feed = v;
            if (!Cfg.bars) return;                 // leave the feed alone when bars are off
        }
        if (inProfile && Cfg.profile == 2) return;  // "do not touch"
        if (!inFeed && depth > 0) { checkBanner(v, x, inProfile); noteScrim(v, x); }
        if (v instanceof SurfaceView || v instanceof TextureView) return;

        x.inFeed = inFeed;
        if (depth > 0) convert(v, x, inProfile);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            int n = g.getChildCount();
            for (int i = 0; i < n; i++) walk(g.getChildAt(i), x, inFeed, inProfile, depth + 1);
        }
    }

    // ---------------------------------------------------- background swap

    /** A dark opaque fill found in a drawable. */
    private static final class Solid {
        final int colour;
        final float[] radii;       // exact corner radii, or null
        final float corner;        // estimated uniform radius when radii is null
        Solid(int colour, float[] radii, float corner) { this.colour = colour; this.radii = radii; this.corner = corner; }

        float[] radiiOrUniform() {
            if (radii != null) return radii;
            if (corner > 0.5f) return new float[]{corner, corner, corner, corner, corner, corner, corner, corner};
            return null;
        }
        boolean rounded() { return radii != null || corner > 0.5f; }
    }

    private static void convert(View v, Ctx x, boolean inProfile) {
        Drawable bg = v.getBackground();
        if (bg == null || ours.containsKey(bg)) return;
        int w = v.getWidth(), h = v.getHeight();
        if (w <= 0 || h <= 0 || Math.min(w, h) < x.dp * 4f) return;
        // video overlays in the feed are never dark panels: only plain colour fills there, no probing
        if (x.inFeed && !(bg instanceof ColorDrawable)) return;
        int kind = Engine.kind((long) w * h, (long) x.w * x.h, x.sheet);
        // pictures and avatars keep their look, but a big picture view with a black fill behind it (chat wallpaper) is a wall
        if (v instanceof ImageView && kind == Engine.KIND_GLASS) return;
        Drawable rep = swap(bg, v, w, h, kind, x.sheet, inProfile);
        if (rep == bg) return;
        saved.put(v, bg);
        ours.put(rep, Boolean.TRUE);
        v.setBackground(rep);
        x.changed++;
        if (kind == Engine.KIND_SURFACE) x.large++;
    }

    private static Drawable clear() { return new ColorDrawable(0); }

    private static Drawable swap(Drawable d, View v, int w, int h, int kind, boolean sheet, boolean inProfile) {
        if (d instanceof LayerDrawable) {
            if (Build.VERSION.SDK_INT < 23) return d;
            Drawable.ConstantState st = d.getConstantState();
            if (st == null) return d;
            LayerDrawable copy = (LayerDrawable) st.newDrawable().mutate();
            boolean any = false;
            for (int i = 0; i < copy.getNumberOfLayers(); i++) {
                if (copy.getId(i) == android.R.id.mask) continue;
                Drawable l = copy.getDrawable(i);
                if (l == null || l instanceof LayerDrawable) continue;
                Drawable r = leaf(l, v, w, h, kind, sheet, inProfile);
                if (r != l) { copy.setDrawable(i, r); any = true; }
            }
            return any ? copy : d;
        }
        return leaf(d, v, w, h, kind, sheet, inProfile);
    }

    private static Drawable leaf(Drawable d, View v, int w, int h, int kind, boolean sheet, boolean inProfile) {
        Solid s = solid(d, w, h);
        if (s == null) return d;
        if (kind == Engine.KIND_SURFACE) return clear();
        if (kind == Engine.KIND_PANEL) {
            float[] r = s.radiiOrUniform();
            return sheet ? newWall(Wall.LOCAL, r, null) : newWall(Wall.CLIPPED, r, v);
        }
        // small things: strips fade away (or turn to glass in the profile), cards become frosted glass
        boolean strip = !s.rounded() && d instanceof ColorDrawable;
        if (strip && !(inProfile && Cfg.profile == 1)) return clear();
        int gc = Engine.glassColour(s.colour, Cfg.glass);
        if (d instanceof ColorDrawable) return new ColorDrawable(gc);
        if (d instanceof GradientDrawable) {
            Drawable.ConstantState st = d.getConstantState();
            if (st != null) {
                GradientDrawable copy = (GradientDrawable) st.newDrawable().mutate();
                copy.setColor(gc);
                return copy;
            }
        }
        GradientDrawable g = new GradientDrawable();
        g.setColor(gc);
        float[] r = s.radiiOrUniform();
        if (r != null) g.setCornerRadii(r);
        return g;
    }

    private static Wall newWall(int mode, float[] radii, View anchor) {
        Wall w = new Wall(mode, radii, anchor);
        Clock.I.add(w);
        Clock.I.update();
        return w;
    }

    /** Reads a drawable that is one dark opaque colour; null for everything else. */
    private static Solid solid(Drawable d, int w, int h) {
        if (d instanceof ColorDrawable) {
            int c = ((ColorDrawable) d).getColor();
            return Engine.isDarkSolid(c) ? new Solid(c, null, 0f) : null;
        }
        if (d instanceof GradientDrawable) {
            if (Build.VERSION.SDK_INT < 24) return null;
            GradientDrawable g = (GradientDrawable) d;
            ColorStateList cs = g.getColor();
            if (cs == null) return null;
            int c = cs.getDefaultColor();
            if (!Engine.isDarkSolid(c)) return null;
            float[] r = g.getCornerRadii();
            if (r == null) {
                float one = g.getCornerRadius();
                if (one > 0f) r = new float[]{one, one, one, one, one, one, one, one};
            }
            return new Solid(c, r, 0f);
        }
        String cn = d.getClass().getSimpleName();
        for (String bad : NO_PROBE) if (cn.contains(bad)) return null;
        Integer fill = fillColour(d);
        Probe.Result pr = Probe.of(d, w, h);
        if (fill != null) {
            if (!Engine.isDarkSolid(fill)) return null;
            return new Solid(fill, pr.solid ? eight(pr.radii) : null, pr.corner);
        }
        if (pr.solid && Engine.isDarkSolid(pr.colour)) return new Solid(pr.colour, eight(pr.radii), pr.corner);
        return null;
    }

    /** TL, TR, BR, BL radii as the eight numbers Android wants; null when every corner is square. */
    private static float[] eight(float[] r) {
        if (r == null || r.length < 4) return null;
        if (r[0] < 0.5f && r[1] < 0.5f && r[2] < 0.5f && r[3] < 0.5f) return null;
        return new float[]{r[0], r[0], r[1], r[1], r[2], r[2], r[3], r[3]};
    }

    /** Material shape drawables expose their fill by getFillColor() (found by reflection, they may be renamed). */
    private static Integer fillColour(Drawable d) {
        try {
            Class<?> k = d.getClass();
            Method[] m = FILL.get(k);
            if (m == null) {
                try {
                    Method g = k.getMethod("getFillColor");
                    m = g.getReturnType() == ColorStateList.class ? new Method[]{g} : new Method[0];
                } catch (Throwable e) { m = new Method[0]; }
                FILL.put(k, m);
            }
            if (m.length == 0) return null;
            Object o = m[0].invoke(d);
            if (o instanceof ColorStateList) return ((ColorStateList) o).getDefaultColor();
        } catch (Throwable ignore) { }
        return null;
    }

    // -------------------------------------------------------- dialogs

    static Activity activityOf(Context c) {
        for (int i = 0; i < 8 && c != null; i++) {
            if (c instanceof Activity) return (Activity) c;
            if (!(c instanceof ContextWrapper)) return null;
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    static List<View> windowRoots() {
        if (rootsBroken) return new ArrayList<View>();
        try {
            Class<?> k = Class.forName("android.view.WindowManagerGlobal");
            Object g = k.getMethod("getInstance").invoke(null);
            Field f = k.getDeclaredField("mViews");
            f.setAccessible(true);
            Object o = f.get(g);
            if (o instanceof List) return new ArrayList<View>((List<View>) o);
        } catch (Throwable e) {
            rootsBroken = true;
            Liquid.log("windows: " + e);
        }
        return new ArrayList<View>();
    }

    /** Type of the window a root view belongs to: 1 = activity, 2 = dialog, 1000+ = popups; -1 when unknown. */
    static int windowType(View r) {
        try {
            ViewGroup.LayoutParams lp = r.getLayoutParams();
            if (lp instanceof WindowManager.LayoutParams) return ((WindowManager.LayoutParams) lp).type;
        } catch (Throwable ignore) { }
        return -1;
    }

    /** True when the view is the decor of an activity we already know about. */
    static boolean isKnownDecor(View r) {
        try {
            for (Hook h : new ArrayList<Hook>(hooks.values())) {
                if (h != null && h.decorRef.get() == r) return true;
            }
            for (Activity a : new ArrayList<Activity>(skipped.keySet())) {
                if (a != null && a.getWindow() != null && a.getWindow().getDecorView() == r) return true;
            }
            Activity cur = current == null ? null : current.get();
            return cur != null && cur.getWindow() != null && cur.getWindow().getDecorView() == r;
        } catch (Throwable e) {
            return false;
        }
    }

    /** The activity behind a root view, found through its context or the content view's context. */
    static Activity ownerOf(View r) {
        Activity a = activityOf(r.getContext());
        if (a != null) return a;
        try {
            View content = r.findViewById(android.R.id.content);
            if (content != null) return activityOf(content.getContext());
        } catch (Throwable ignore) { }
        return null;
    }

    /**
     * Looks at every window of the app: attaches activities that were already open when the plugin started,
     * and finds dialogs, popups and bottom sheets so they can be hooked. Dialogs belong to whichever
     * activity is in front, because their own context cannot always be traced back to it.
     */
    static void poll() {
        if (!Cfg.on) return;
        try {
            Activity front = current == null ? null : current.get();
            for (View r : windowRoots()) {
                if (r == null || !r.isAttachedToWindow()) continue;
                if (isKnownDecor(r)) continue;
                int type = windowType(r);
                if (type == 1) {                                   // an activity window we have not hooked yet
                    Activity a = ownerOf(r);
                    if (a != null && !hooks.containsKey(a)) attach(a);
                    continue;
                }
                boolean dialogLike = type == 2 || (type >= 1000 && type < 2000);
                if (!dialogLike || !Cfg.sheets) continue;
                if (front == null || !hooks.containsKey(front)) continue;
                DlgHook dh = dialogs.get(r);
                if (dh == null) {
                    dh = new DlgHook(r);
                    dialogs.put(r, dh);
                    r.getViewTreeObserver().addOnGlobalLayoutListener(dh);
                    dh.request(0);
                }
            }
        } catch (Throwable e) {
            Guard.fail("poll", e);
        }
    }

    static void scanSheet(View root) {
        int w = root.getWidth(), h = root.getHeight();
        if (w <= 0 || h <= 0) return;
        Probe.newPass();
        Ctx x = new Ctx();
        x.w = w;
        x.h = h;
        x.sheet = true;
        x.dp = root.getResources().getDisplayMetrics().density;
        walk(root, x, false, false, 0);
    }

    // ------------------------------------------------------- banner fade

    /** Gradient on the lower edge of the banner picture, into the wallpaper's base colour. */
    static final class Fade extends Drawable {
        int base = 0xFF000000;
        int fadeH = 1;
        private final Paint p = new Paint();
        private int sh = -1, sc;

        @Override public void draw(Canvas c) {
            int w = getBounds().width(), h = getBounds().height();
            int fh = Math.min(fadeH, h);
            if (w <= 0 || fh <= 0) return;
            if (sh != fh || sc != base) {
                p.setShader(new LinearGradient(0f, 0f, 0f, fh, Engine.withAlpha(base, 0), base, Shader.TileMode.CLAMP));
                sh = fh;
                sc = base;
            }
            int save = c.save();
            c.translate(getBounds().left, getBounds().top + h - fh);
            c.drawRect(0f, 0f, w, fh, p);
            c.restoreToCount(save);
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
