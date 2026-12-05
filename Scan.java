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
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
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
 * Finds the opaque dark layers of a window and swaps them for the wallpaper.
 *
 * Activity windows: the wallpaper becomes the window background and the dark layers
 * above it become transparent (big surfaces, strips) or frosted glass (cards).
 * Dialogs and bottom sheets: the dark sheet gets its own wallpaper, cut to its corners.
 */
final class Scan {
    private Scan() {}

    private static final String[] SKIP_ACTIVITY = {"cat.narezany", "detail", "live", "record", "camera", "shoot"};
    static final int ID_UNKNOWN = -2;

    // originals of every view we touched, and the drawables we put there
    static final WeakHashMap<View, Drawable> saved = new WeakHashMap<View, Drawable>();
    static final WeakHashMap<Drawable, Boolean> ours = new WeakHashMap<Drawable, Boolean>();
    static final WeakHashMap<Activity, Hook> hooks = new WeakHashMap<Activity, Hook>();
    static final WeakHashMap<View, DlgHook> dialogs = new WeakHashMap<View, DlgHook>();
    private static final HashMap<Class<?>, Method[]> FILL = new HashMap<Class<?>, Method[]>();
    static WeakReference<Activity> current;
    private static boolean rootsBroken;
    private static long pollAt;

    // ------------------------------------------------------------ lifecycle

    static boolean excluded(Activity a) {
        String n = a.getClass().getName().toLowerCase();
        for (String s : SKIP_ACTIVITY) if (n.contains(s)) return true;
        return false;
    }

    static boolean isProfileActivity(Activity a) {
        return a.getClass().getName().toLowerCase().contains("profile");
    }

    private static boolean floating(Activity a) {
        try {
            TypedArray ta = a.getTheme().obtainStyledAttributes(
                new int[]{android.R.attr.windowIsFloating, android.R.attr.windowIsTranslucent});
            boolean r = ta.getBoolean(0, false) || ta.getBoolean(1, false);
            ta.recycle();
            return r;
        } catch (Throwable e) { return false; }
    }

    static void attach(Activity a) {
        if (!Cfg.on || a == null || excluded(a) || floating(a)) return;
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
            try { scanActivity(this, a, d); } catch (Throwable e) { Liquid.log("scan: " + e); }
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
                if (v != null) { try { v.getOverlay().remove(fade); } catch (Throwable ignore) { } }
            }
            fade = null;
            fadeOn = null;
        }
    }

    /** Per dialog / bottom sheet window. */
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
            try { scanSheet(r); } catch (Throwable e) { Liquid.log("sheet: " + e); }
        }
    }

    // ------------------------------------------------------------ scanning

    private static final class Ctx {
        int w, h;
        float dp;
        boolean sheet;
        int profileId;
        int large, changed;
        View feed;
        ImageView banner;
        int bannerH;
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

        Ctx x = new Ctx();
        x.w = w;
        x.h = hh;
        x.dp = a.getResources().getDisplayMetrics().density;
        x.profileId = h.profileId;
        walk(decor, x, false, profileAct, 0);

        Drawable bg = decor.getBackground();
        boolean bgOk = bg == null || bg == h.wall
            || (bg instanceof ColorDrawable && Engine.isDarkSolid(colourOf(bg)));
        boolean wantWall = bgOk && (x.large > 0 || h.installed
            || (bg instanceof ColorDrawable && Engine.isDarkSolid(colourOf(bg))));
        if (wantWall && !h.installed) {
            if (h.wall == null) h.wall = new Wall(false, null);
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
        if (Cfg.sheets) poll(false);
    }

    private static void applyBanner(Hook h, Ctx x) {
        ImageView b = x.banner;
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
            b.getOverlay().add(h.fade);
        }
        int bw = b.getWidth(), bh = b.getHeight();
        int fh = Engine.fadeHeight(bh, Cfg.fade);
        h.fade.base = h.wall.baseColour();
        h.fade.setBounds(0, bh - fh, bw, bh);
        h.fade.invalidateSelf();
        h.lastBanner = bw + "x" + bh + " fade=" + fh;
    }

    private static void walk(View v, Ctx x, boolean inFeed, boolean inProfile, int depth) {
        if (v == null || depth > 60 || v.getVisibility() != View.VISIBLE) return;
        if (x.profileId > 0 && v.getId() == x.profileId) inProfile = true;
        if (!inFeed && isFeedPager(v)) {
            inFeed = true;
            x.feed = v;
            if (!Cfg.bars) return;                 // leave the feed alone when bars are off
        }
        if (v instanceof SurfaceView || v instanceof TextureView) return;
        if (inProfile && Cfg.profile == 2) return;  // "do not touch"

        if (depth > 0) convert(v, x, inProfile);
        if (v instanceof ImageView) {
            if (!inFeed) checkBanner((ImageView) v, x);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            int n = g.getChildCount();
            for (int i = 0; i < n; i++) walk(g.getChildAt(i), x, inFeed, inProfile, depth + 1);
        }
    }

    private static void checkBanner(ImageView iv, Ctx x) {
        if (Cfg.banner != 0 || x.sheet) return;
        if (iv.getDrawable() == null || iv.getAlpha() < 0.5f) return;
        iv.getLocationInWindow(x.loc);
        int w = iv.getWidth(), hh = iv.getHeight();
        if (!Engine.looksLikeBanner(x.loc[1], w, hh, x.w, x.h)) return;
        if (hh > x.bannerH) { x.banner = iv; x.bannerH = hh; }
    }

    // ---------------------------------------------------- background swap

    private static void convert(View v, Ctx x, boolean inProfile) {
        if (v instanceof ImageView) return;
        Drawable bg = v.getBackground();
        if (bg == null || ours.containsKey(bg)) return;
        int w = v.getWidth(), h = v.getHeight();
        if (w <= 0 || h <= 0 || Math.min(w, h) < x.dp * 4f) return;
        long area = (long) w * h, total = (long) x.w * x.h;
        boolean large = area * 100 >= total * (x.sheet ? 10 : 40);
        Drawable rep = x.sheet ? sheetBg(bg, large) : transform(bg, large, inProfile);
        if (rep == bg) return;
        saved.put(v, bg);
        ours.put(rep, Boolean.TRUE);
        v.setBackground(rep);
        x.changed++;
        if (large && !x.sheet) x.large++;
    }

    private static Drawable clear() { return new ColorDrawable(0); }

    /** Activity windows: returns the replacement, or d itself when it is none of our business. */
    private static Drawable transform(Drawable d, boolean large, boolean inProfile) {
        if (d instanceof ColorDrawable) {
            int c = ((ColorDrawable) d).getColor();
            if (!Engine.isDarkSolid(c)) return d;
            boolean glass = !large && inProfile && Cfg.profile == 1;
            return glass ? new ColorDrawable(Engine.glassColour(c, Cfg.glass)) : clear();
        }
        if (d instanceof GradientDrawable) {
            if (Build.VERSION.SDK_INT < 24) return d;
            GradientDrawable g = (GradientDrawable) d;
            ColorStateList cs = g.getColor();
            if (cs == null) return d;
            int c = cs.getDefaultColor();
            if (!Engine.isDarkSolid(c)) return d;
            if (large) return clear();
            Drawable.ConstantState st = g.getConstantState();
            if (st == null) return d;
            GradientDrawable copy = (GradientDrawable) st.newDrawable().mutate();
            copy.setColor(Engine.glassColour(c, Cfg.glass));
            return copy;
        }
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
                Drawable r = transform(l, large, inProfile);
                if (r != l) { copy.setDrawable(i, r); any = true; }
            }
            return any ? copy : d;
        }
        return shapeFill(d, large);
    }

    /** Material shape drawables (found by reflection, they may be renamed in the app). */
    private static Drawable shapeFill(Drawable d, boolean large) {
        try {
            Class<?> k = d.getClass();
            Method[] m = FILL.get(k);
            if (m == null) {
                try {
                    Method g = k.getMethod("getFillColor");
                    Method s = k.getMethod("setFillColor", ColorStateList.class);
                    m = g.getReturnType() == ColorStateList.class ? new Method[]{g, s} : new Method[0];
                } catch (Throwable e) { m = new Method[0]; }
                FILL.put(k, m);
            }
            if (m.length == 0) return d;
            Object o = m[0].invoke(d);
            if (!(o instanceof ColorStateList)) return d;
            int c = ((ColorStateList) o).getDefaultColor();
            if (!Engine.isDarkSolid(c)) return d;
            if (large) return clear();
            Drawable.ConstantState st = d.getConstantState();
            if (st == null) return d;
            Drawable copy = st.newDrawable().mutate();
            m[1].invoke(copy, ColorStateList.valueOf(Engine.glassColour(c, Cfg.glass)));
            return copy;
        } catch (Throwable e) {
            return d;
        }
    }

    /** Dialogs and sheets: a big dark body gets its own wallpaper, small things become glass. */
    private static Drawable sheetBg(Drawable d, boolean large) {
        if (large) {
            if (d instanceof ColorDrawable && Engine.isDarkSolid(((ColorDrawable) d).getColor())) {
                return newLocal(null);
            }
            if (d instanceof GradientDrawable && Build.VERSION.SDK_INT >= 24) {
                GradientDrawable g = (GradientDrawable) d;
                ColorStateList cs = g.getColor();
                if (cs != null && Engine.isDarkSolid(cs.getDefaultColor())) {
                    float[] r = g.getCornerRadii();
                    if (r == null) {
                        float one = g.getCornerRadius();
                        if (one > 0f) r = new float[]{one, one, one, one, one, one, one, one};
                    }
                    return newLocal(r);
                }
            }
        }
        return transform(d, false, false);
    }

    private static Wall newLocal(float[] radii) {
        Wall w = new Wall(true, radii);
        Clock.I.add(w);
        Clock.I.update();
        return w;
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

    /** Finds new dialog windows; called every few hundred ms from the frame clock. */
    static void poll(boolean force) {
        if (!Cfg.on || !Cfg.sheets) return;
        long now = System.currentTimeMillis();
        if (!force && now - pollAt < 450) return;
        pollAt = now;
        try {
            for (View r : windowRoots()) {
                if (r == null || !r.isAttachedToWindow()) continue;
                Context c = r.getContext();
                if (c instanceof Activity) continue;                // an activity window, not a dialog
                Activity a = activityOf(c);
                if (a == null || excluded(a) || !hooks.containsKey(a)) continue;
                DlgHook dh = dialogs.get(r);
                if (dh == null) {
                    dh = new DlgHook(r);
                    dialogs.put(r, dh);
                    r.getViewTreeObserver().addOnGlobalLayoutListener(dh);
                    dh.request(0);
                }
            }
        } catch (Throwable e) {
            Liquid.log("poll: " + e);
        }
    }

    static void scanSheet(View root) {
        int w = root.getWidth(), h = root.getHeight();
        if (w <= 0 || h <= 0) return;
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
        private final Paint p = new Paint();
        private int sh = -1, sc;

        @Override public void draw(Canvas c) {
            int w = getBounds().width(), h = getBounds().height();
            if (w <= 0 || h <= 0) return;
            if (sh != h || sc != base) {
                p.setShader(new LinearGradient(0f, 0f, 0f, h, Engine.withAlpha(base, 0), base, Shader.TileMode.CLAMP));
                sh = h;
                sc = base;
            }
            int save = c.save();
            c.translate(getBounds().left, getBounds().top);
            c.drawRect(0f, 0f, w, h, p);
            c.restoreToCount(save);
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
