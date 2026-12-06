package cat.mewrm.liquid;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Shake the phone (when enabled) and get a text description of the screen for the author. */
final class Diag {
    private Diag() {}

    private static final int MAX_LINES = 1600;

    /** Snapshot after ten seconds, so there is time to open the screen that looks wrong. */
    static void later() {
        toast(Liquid.app, "Liquid: снимок через 10 секунд, открой нужный экран");
        Scan.later(new Runnable() { @Override public void run() { Diag.run(); } }, 10000L);
    }

    static void run() {
        try {
            Activity a = Scan.current == null ? null : Scan.current.get();
            String text = build(a);
            String name = "liquid-snapshot-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date()) + ".txt";
            boolean saved = save(a, name, text);
            try { if (Liquid.pc != null) Liquid.pc.copyText(text.length() > 60000 ? text.substring(0, 60000) : text); }
            catch (Throwable ignore) { }
            toast(a, saved ? "Liquid: снимок в Загрузках (" + name + "), текст скопирован"
                           : "Liquid: снимок скопирован в буфер обмена");
        } catch (Throwable e) {
            Guard.fail("diag", e);
        }
    }

    private static void toast(Context c, String s) {
        try {
            Context t = c != null ? c : Liquid.app;
            if (t != null) Toast.makeText(t, s, Toast.LENGTH_LONG).show();
        } catch (Throwable ignore) { }
    }

    private static boolean save(Context c, String name, String text) {
        Context ctx = c != null ? c : Liquid.app;
        if (ctx == null || Build.VERSION.SDK_INT < 29) return false;
        try {
            ContentResolver cr = ctx.getContentResolver();
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            cv.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
            Uri u = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (u == null) return false;
            OutputStream os = cr.openOutputStream(u);
            if (os == null) return false;
            try { os.write(text.getBytes("UTF-8")); } finally { os.close(); }
            return true;
        } catch (Throwable e) {
            Liquid.log("diag save: " + e);
            return false;
        }
    }

    static String build(Activity a) {
        StringBuilder sb = new StringBuilder(32768);
        Probe.budget = 600;
        sb.append("Liquid ").append(Liquid.VERSION).append(" snapshot\n");
        sb.append("device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
          .append(", android ").append(Build.VERSION.SDK_INT).append('\n');
        if (a != null) {
            sb.append("activity: ").append(a.getClass().getName()).append('\n');
            sb.append("package: ").append(a.getPackageName()).append('\n');
        }
        sb.append("settings: on=").append(Cfg.on).append(" palette=").append(Cfg.palette)
          .append(" motion=").append(Cfg.motion).append(" power=").append(Cfg.power)
          .append(" speed=").append(Cfg.speed).append(" size=").append(Cfg.size)
          .append(" count=").append(Cfg.count).append(" fps=").append(Cfg.fps)
          .append(" base=").append(Cfg.base).append(" bars=").append(Cfg.bars)
          .append(" sheets=").append(Cfg.sheets).append(" glass=").append(Cfg.glass)
          .append(" profile=").append(Cfg.profile).append(" banner=").append(Cfg.banner)
          .append(" fade=").append(Cfg.fade).append('\n');
        sb.append("guard: errors=").append(Guard.errors).append(" tripped=").append(Guard.tripped)
          .append(" safeMode=").append(Cfg.safe).append(" crashes20min=").append(Bridge.recentCrashes())
          .append(" last=").append(Guard.last)
          .append(" repairs=").append(Scan.repairs).append(" lastRepair=").append(Scan.lastRepair).append('\n');
        if (a != null) {
            Scan.Hook h = Scan.hooks.get(a);
            if (h == null) sb.append("hook: none, reason: ").append(Scan.skipped.get(a) == null ? "not attached yet or Liquid off" : Scan.skipped.get(a)).append('\n');
            else sb.append("hook: wallInstalled=").append(h.installed).append(" profileId=").append(h.profileId)
                   .append(" large=").append(h.lastLarge).append(" changed=").append(h.lastChanged)
                   .append(" banner=").append(h.lastBanner).append(" feed=").append(h.lastFeed).append('\n');
            View d = a.getWindow().getDecorView();
            sb.append("\n== activity window ").append(d.getWidth()).append('x').append(d.getHeight()).append('\n');
            int[] n = {0};
            dump(d, 0, sb, n);
        }
        {
            List<View> roots = Scan.windowRoots();
            for (View r : roots) {
                if (r == null) continue;
                if (Scan.isKnownDecor(r) || Scan.windowType(r) == 1) continue;
                sb.append("\n== other window type=").append(Scan.windowType(r)).append(" ctx=").append(r.getContext() == null ? "null" : r.getContext().getClass().getName()).append(' ').append(r.getClass().getName()).append(' ')
                  .append(r.getWidth()).append('x').append(r.getHeight()).append('\n');
                int[] n = {0};
                dump(r, 0, sb, n);
            }
        }
        return sb.toString();
    }

    private static String idName(View v) {
        int id = v.getId();
        if (id == View.NO_ID || id == 0) return "";
        try { return "#" + v.getResources().getResourceEntryName(id); }
        catch (Throwable e) { return "#" + Integer.toHexString(id); }
    }

    private static String bgText(View v) {
        Drawable bg = v.getBackground();
        if (bg == null) return "";
        String s = " bg=" + bg.getClass().getSimpleName();
        if (bg instanceof ColorDrawable) s += String.format("(#%08X)", ((ColorDrawable) bg).getColor());
        if (!(bg instanceof ColorDrawable) && !Scan.ours.containsKey(bg) && v.getWidth() > 0) {
            Probe.Result pr = Probe.of(bg, v.getWidth(), v.getHeight());
            if (pr.solid) s += String.format(" probe=#%08X corner=%d", pr.colour, Math.round(pr.corner))
                + (pr.radii == null ? "" : String.format(" r=%d/%d/%d/%d", Math.round(pr.radii[0]), Math.round(pr.radii[1]), Math.round(pr.radii[2]), Math.round(pr.radii[3])));
            else if (v.getWidth() >= 200 && v.getHeight() >= 100) s += String.format(" noprobe how=%d mid=#%08X", pr.how, pr.mid);
        }
        if (Scan.ours.containsKey(bg)) {
            Drawable o = Scan.saved.get(v);
            s += " [LIQUID, was " + (o == null ? "?" : o.getClass().getSimpleName()
                + (o instanceof ColorDrawable ? String.format("(#%08X)", ((ColorDrawable) o).getColor()) : "")) + "]";
        }
        return s;
    }

    private static void dump(View v, int depth, StringBuilder sb, int[] count) {
        if (v == null || depth > 40 || count[0] >= MAX_LINES) return;
        count[0]++;
        int[] loc = new int[2];
        try { v.getLocationInWindow(loc); } catch (Throwable ignore) { }
        for (int i = 0; i < depth && i < 24; i++) sb.append(' ');
        sb.append(v.getClass().getName()).append(idName(v))
          .append(' ').append(v.getWidth()).append('x').append(v.getHeight())
          .append('@').append(loc[0]).append(',').append(loc[1]);
        if (v.getVisibility() != View.VISIBLE) sb.append(" vis=").append(v.getVisibility());
        sb.append(bgText(v)).append('\n');
        if (v instanceof ViewGroup && v.getVisibility() == View.VISIBLE) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) dump(g.getChildAt(i), depth + 1, sb, count);
        }
    }
}
