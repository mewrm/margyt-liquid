package cat.mewrm.liquid;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;

import java.lang.ref.WeakReference;

/**
 * The moving wallpaper. One of these is the background of a whole window, so every
 * transparent layer above it shows the same picture and nothing looks patchy.
 * A second kind (local) paints inside one view, used for bottom sheets and dialogs.
 */
final class Wall extends Drawable {
    private final boolean local;
    private final float[] radii;               // corner radii for local walls, or null
    private final Path clip = new Path();
    private final RectF clipRect = new RectF();
    private int clipW = -1, clipH = -1;

    private final Paint basePaint = new Paint();
    private final Paint[] blob = new Paint[8];
    private final Paint veil = new Paint();
    private final int[] loc = new int[2];
    private final float[] pos = new float[2];

    private int builtW = -1, builtH = -1, builtCount = -1, builtSize = -1, builtPower = -1, builtPal = -1,
        builtBase = -1, builtAccent = 0, builtVeilH = -1, builtVeilCol = 0;
    private int baseColour = 0xFF000000;

    private WeakReference<View> bannerRef;
    float time;
    float tiltX, tiltY;
    boolean frozen;
    boolean flat;                              // true: plain base colour, no blobs (feed with bars off)
    private boolean ready;

    Wall(boolean local, float[] radii) {
        this.local = local;
        this.radii = radii;
        basePaint.setStyle(Paint.Style.FILL);
        for (int i = 0; i < blob.length; i++) {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setDither(true);
            blob[i] = p;
        }
        veil.setStyle(Paint.Style.FILL);
    }

    boolean isLocal() { return local; }

    void setBanner(View v) { bannerRef = v == null ? null : new WeakReference<View>(v); }

    int baseColour() { return baseColour; }

    /** Bottom edge of the profile banner in window pixels, or 0 when there is none on screen. */
    private int safeTop() {
        if (local || bannerRef == null) return 0;
        View v = bannerRef.get();
        if (v == null || !v.isAttachedToWindow() || v.getVisibility() != View.VISIBLE) return 0;
        v.getLocationInWindow(loc);
        int bottom = loc[1] + v.getHeight();
        return bottom > 0 ? bottom : 0;
    }

    private void rebuild(int w, int h) {
        int[] pal = Engine.palette(Cfg.palette, Cfg.accent);
        baseColour = Engine.baseColour(Cfg.base, pal);
        basePaint.setColor(baseColour);
        int a = Engine.blobAlpha(Cfg.power);
        for (int i = 0; i < Cfg.count && i < blob.length; i++) {
            float r = Engine.radius(Cfg.size, w, h, i);
            int c = pal[1 + (i % 5)];
            int rgb = c & 0xFFFFFF;
            blob[i].setShader(new RadialGradient(0f, 0f, r,
                new int[]{Engine.withAlpha(rgb, a), Engine.withAlpha(rgb, Math.round(a * 0.45f)), rgb},
                new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        }
        builtW = w; builtH = h; builtCount = Cfg.count; builtSize = Cfg.size; builtPower = Cfg.power;
        builtPal = Cfg.palette; builtBase = Cfg.base; builtAccent = Cfg.accent;
    }

    private void rebuildClip(int w, int h) {
        clip.reset();
        clipRect.set(0, 0, w, h);
        if (radii != null && radii.length >= 8) clip.addRoundRect(clipRect, radii, Path.Direction.CW);
        else clip.addRect(clipRect, Path.Direction.CW);
        clipW = w; clipH = h;
    }

    @Override public void draw(Canvas c) {
        Rect b = getBounds();
        int w = b.width(), h = b.height();
        if (w <= 0 || h <= 0) return;
        if (w != builtW || h != builtH || builtCount != Cfg.count || builtSize != Cfg.size
            || builtPower != Cfg.power || builtPal != Cfg.palette || builtBase != Cfg.base
            || (Cfg.palette == Engine.PAL_ACCENT && builtAccent != Cfg.accent)) {
            rebuild(w, h);
        }
        int save = c.save();
        if (local) {
            if (radii != null) {
                if (clipW != w || clipH != h) rebuildClip(w, h);
                c.clipPath(clip);
            } else {
                c.clipRect(b);
            }
        }
        c.translate(b.left, b.top);
        c.drawRect(0f, 0f, w, h, basePaint);
        if (!flat) {
            int safe = safeTop();
            int n = Math.min(Cfg.count, blob.length);
            for (int i = 0; i < n; i++) {
                Engine.place(Cfg.motion, i, n, time, tiltX, tiltY, pos);
                float cx = pos[0] * w;
                float cy = Engine.mapY(pos[1], safe, h);
                float s = Engine.pulse(Cfg.motion, i, time);
                int s2 = c.save();
                c.translate(cx, cy);
                if (s != 1f) c.scale(s, s);
                c.drawCircle(0f, 0f, Engine.radius(Cfg.size, w, h, i), blob[i]);
                c.restoreToCount(s2);
            }
            if (safe > 0 && Cfg.banner == 0) {
                View v = bannerRef == null ? null : bannerRef.get();
                int fh = Engine.fadeHeight(v == null ? h / 4 : v.getHeight(), Cfg.fade);
                if (fh != builtVeilH || baseColour != builtVeilCol) {
                    veil.setShader(new LinearGradient(0f, 0f, 0f, fh, baseColour,
                        Engine.withAlpha(baseColour, 0), Shader.TileMode.CLAMP));
                    builtVeilH = fh; builtVeilCol = baseColour;
                }
                int s3 = c.save();
                c.translate(0f, safe);
                c.drawRect(0f, 0f, w, fh, veil);
                c.restoreToCount(s3);
            }
        }
        c.restoreToCount(save);
        ready = true;
    }

    boolean hasDrawn() { return ready; }

    void tick(float t) {
        time = t;
        invalidateSelf();
    }

    @Override public void setAlpha(int alpha) { }
    @Override public void setColorFilter(ColorFilter cf) { }
    @Override public int getOpacity() { return local && radii != null ? PixelFormat.TRANSLUCENT : PixelFormat.OPAQUE; }
}
