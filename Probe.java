package cat.mewrm.liquid;

import android.graphics.Bitmap;
import android.graphics.Canvas;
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
        Result(boolean solid, int colour, float corner) { this.solid = solid; this.colour = colour; this.corner = corner; }
    }

    private static final Result NONE = new Result(false, 0, 0f);
    private static final int PW = 64;
    private static Bitmap bmp;
    private static Canvas canvas;
    private static final WeakHashMap<Drawable, Result> CACHE = new WeakHashMap<Drawable, Result>();
    static int budget;                       // probes left in this scan pass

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
        if (budget <= 0) return NONE;
        budget--;
        Result r = NONE;
        try {
            Drawable.ConstantState st = d.getConstantState();
            if (st != null) {
                Drawable c = st.newDrawable().mutate();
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
                if (solid) {
                    int x0 = 0;
                    while (x0 < PW / 2 && (bmp.getPixel(x0, 0) >>> 24) < 128) x0++;
                    corner = x0 * (float) w / PW;
                }
                r = new Result(solid, 0xFF000000 | (mid & 0xFFFFFF), corner);
            }
        } catch (Throwable e) {
            r = NONE;
        }
        CACHE.put(d, r);
        return r;
    }

    static void newPass() { budget = 24; }
}
