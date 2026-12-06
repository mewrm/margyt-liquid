package cat.mewrm.liquid;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import java.util.WeakHashMap;

/**
 * Looks at a background drawable of unknown type by drawing a small copy of it:
 * is it one solid colour, and how round are its corners. This catches the colour-state,
 * Material and wrapped drawables that plain type checks cannot read.
 */
final class Probe {
    private Probe() {}

    static final class Result {
        final boolean solid;
        final int colour;      // opaque ARGB when solid
        final float corner;    // estimated corner radius in px of the real view, 0 = square
        final int mid;         // colour sampled in the middle (diagnostics)
        final int how;         // 0 = not drawn, 1 = drawn from a copy, 2 = drawn from the original
        final float[] radii;   // measured radius of each corner at real size: TL, TR, BR, BL (px), or null
        Result(boolean solid, int colour, float corner) { this(solid, colour, corner, 0, 0, null); }
        Result(boolean solid, int colour, float corner, int mid, int how, float[] radii) {
            this.solid = solid; this.colour = colour; this.corner = corner; this.mid = mid; this.how = how; this.radii = radii;
        }
    }

    private static final Result NONE = new Result(false, 0, 0f);
    private static final int PW = 64;
    private static Bitmap bmp;
    private static Canvas canvas;
    private static final WeakHashMap<Drawable, Result> CACHE = new WeakHashMap<Drawable, Result>();
    static int budget;                       // probes left in this scan pass
    static int bigBudget;                    // extra probes kept for big panels, so a busy feed cannot starve them

    private static boolean similar(int a, int b) {
        return Math.abs(((a >> 24) & 255) - ((b >> 24) & 255)) <= 3
            && Math.abs(((a >> 16) & 255) - ((b >> 16) & 255)) <= 3
            && Math.abs(((a >> 8) & 255) - ((b >> 8) & 255)) <= 3
            && Math.abs((a & 255) - (b & 255)) <= 3;
    }

    /** Never throws. w and h are the size of the view the drawable belongs to. */
    static Result of(Drawable d, int w, int h) {
        if (d == null || w <= 0 || h <= 0) return NONE;
        Result hit = CACHE.get(d);
        if (hit != null) return hit;
        if (budget > 0) budget--;
        else if (bigBudget > 0 && (long) w * h > 350000L) bigBudget--;
        else return NONE;
        Result r = NONE;
        try {
            Drawable c = null;
            try {
                Drawable.ConstantState st = d.getConstantState();
                if (st != null) c = st.newDrawable().mutate();
            } catch (Throwable ignore) { c = null; }
            if (c != null) r = sample(c, w, h, 1);
            if (!r.solid) {
                // no constant state, or the copy drew nothing: borrow the original for a moment
                Rect keep = new Rect(d.getBounds());
                try {
                    Result o = sample(d, w, h, 2);
                    if (o.solid || r.how == 0) r = o;
                } finally {
                    try { d.setBounds(keep); } catch (Throwable ignore) { }
                }
            }
        } catch (Throwable e) {
            r = NONE;
        }
        CACHE.put(d, r);
        return r;
    }

    private static Result sample(Drawable c, int w, int h, int how) {
        try {
            int ph = Engine.clampInt(Math.round(PW * (float) h / w), 8, 192);
            if (bmp == null) {
                bmp = Bitmap.createBitmap(PW, 192, Bitmap.Config.ARGB_8888);
                canvas = new Canvas(bmp);
            }
            bmp.eraseColor(0);
            c.setBounds(0, 0, PW, ph);
            c.draw(canvas);
            int mid = bmp.getPixel(PW / 2, ph / 2);
            boolean solid = (mid >>> 24) >= 0xE6;
            int[][] pts = {{PW / 4, ph / 4}, {PW * 3 / 4, ph / 4}, {PW / 4, ph * 3 / 4},
                           {PW * 3 / 4, ph * 3 / 4}, {PW / 2, ph / 4}, {PW / 2, ph * 3 / 4}};
            for (int[] p : pts) {
                if (!solid) break;
                if (!similar(mid, bmp.getPixel(p[0], p[1]))) solid = false;
            }
            float corner = 0f;
            float[] radii = null;
            if (solid) {
                radii = corners(c, w, h);
                corner = Math.max(Math.max(radii[0], radii[1]), Math.max(radii[2], radii[3]));
            }
            return new Result(solid, 0xFF000000 | (mid & 0xFFFFFF), corner, mid, how, radii);
        } catch (Throwable e) {
            return NONE;
        }
    }

    private static final int CS = 96;           // side of the window that looks at one corner
    private static Bitmap cbmp;
    private static Canvas ccanvas;

    /**
     * Radius of every corner, measured with the drawable at its REAL size (some shapes have a fixed radius, so a
     * scaled-down copy would look far rounder than it is). Looks at one CS x CS window per corner and finds where the
     * diagonal first becomes opaque: for a round corner of radius r that happens at 0.293 * r.
     */
    private static float[] corners(Drawable c, int w, int h) {
        float[] out = new float[4];
        try {
            if (cbmp == null) {
                cbmp = Bitmap.createBitmap(CS, CS, Bitmap.Config.ARGB_8888);
                ccanvas = new Canvas(cbmp);
            }
            int lim = Math.min(CS, Math.min(w, h) / 2);
            for (int k = 0; k < 4; k++) {
                boolean right = k == 1 || k == 2, bottom = k == 2 || k == 3;
                cbmp.eraseColor(0);
                c.setBounds(0, 0, w, h);
                int save = ccanvas.save();
                ccanvas.translate(right ? -(w - CS) : 0f, bottom ? -(h - CS) : 0f);
                c.draw(ccanvas);
                ccanvas.restoreToCount(save);
                int d = 0;
                while (d < lim) {
                    int px = right ? CS - 1 - d : d, py = bottom ? CS - 1 - d : d;
                    if ((cbmp.getPixel(px, py) >>> 24) >= 128) break;
                    d++;
                }
                out[k] = d <= 0 ? 0f : (d >= lim ? lim : Math.min(lim, (d + 0.5f) / 0.293f));
            }
        } catch (Throwable e) {
            return new float[4];
        }
        return out;
    }

    static void newPass() { budget = 48; bigBudget = 16; }
}
