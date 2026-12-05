package cat.mewrm.liquid;

import android.content.Context;
import android.widget.Toast;

/**
 * Circuit breaker. An error inside Liquid must never take margy t down with it:
 * every hook catches, counts here, and after too many errors in a minute Liquid switches itself off
 * and puts everything back. Turning the plugin on again in its settings resets the counter.
 */
final class Guard {
    private Guard() {}

    static int errors;
    static boolean tripped;
    static String last = "";
    private static int recent;
    private static long windowStart;

    static void fail(String where, Throwable e) {
        try {
            long now = System.currentTimeMillis();
            if (now - windowStart > 60000L) { windowStart = now; recent = 0; }
            recent++;
            errors++;
            last = where + ": " + e;
            Liquid.log(last);
            Bridge.publish();
            if (recent >= 6 && !tripped) trip();
        } catch (Throwable ignore) { }
    }

    private static void trip() {
        tripped = true;
        Cfg.on = false;
        try { Scan.restoreAll(); } catch (Throwable ignore) { }
        try { Scan.stopTicker(); } catch (Throwable ignore) { }
        try { Clock.I.update(); } catch (Throwable ignore) { }
        try {
            Context c = Liquid.app;
            if (c != null) Toast.makeText(c, "Liquid выключил себя из-за ошибок. Включи его снова в настройках плагина", Toast.LENGTH_LONG).show();
        } catch (Throwable ignore) { }
        Bridge.publish();
    }

    static void reset() {
        tripped = false;
        recent = 0;
        windowStart = 0;
    }
}
