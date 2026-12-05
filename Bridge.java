package cat.mewrm.liquid;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Tiny message board shared with the other mewrm plugins (SafeNet, Creator Kit):
 * a private preferences file that every plugin of the app can open.
 * Liquid writes its state there, and reads the crash times that SafeNet notes.
 */
final class Bridge {
    private Bridge() {}

    static final String FILE = "mewrm_bridge";
    private static final long SAFE_WINDOW = 20L * 60L * 1000L;

    private static SharedPreferences prefs() {
        Context c = Liquid.app;
        return c == null ? null : c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static void publish() {
        try {
            SharedPreferences p = prefs();
            if (p == null) return;
            String state = Guard.tripped ? "tripped" : !Cfg.on ? "off" : Cfg.safe ? "safe" : "on";
            p.edit().putString("liquid.version", Liquid.VERSION)
                .putString("liquid.state", state)
                .putInt("liquid.errors", Guard.errors)
                .putString("liquid.lastError", Guard.last)
                .putLong("liquid.time", System.currentTimeMillis())
                .apply();
        } catch (Throwable ignore) { }
    }

    /** How many app crashes SafeNet noted in the last 20 minutes (0 when SafeNet is not installed). */
    static int recentCrashes() {
        try {
            SharedPreferences p = prefs();
            if (p == null) return 0;
            String s = p.getString("safenet.crashes", "");
            if (s == null || s.length() == 0) return 0;
            long now = System.currentTimeMillis();
            int n = 0;
            for (String part : s.split(",")) {
                try {
                    long t = Long.parseLong(part.trim());
                    if (now - t >= 0 && now - t < SAFE_WINDOW) n++;
                } catch (NumberFormatException ignore) { }
            }
            return n;
        } catch (Throwable e) {
            return 0;
        }
    }
}
