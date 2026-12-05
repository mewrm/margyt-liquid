package cat.mewrm.liquid;

import android.app.Activity;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.res.Configuration;

import cat.narezany.margyt.plugin.MargyPlugin;
import cat.narezany.margyt.plugin.PluginContext;

/**
 * Liquid for margy t: moving colour instead of flat black.
 * Every hook is wrapped: an exception thrown into margy t would switch the plugin off,
 * so errors go to Guard, which switches Liquid itself off after too many.
 */
public class Liquid extends MargyPlugin {
    static final String VERSION = "1.1.0";
    static PluginContext pc;
    static Context app;
    private static boolean callbacks;

    static void log(String s) {
        try { if (pc != null) pc.log("Liquid " + s); } catch (Throwable ignore) { }
    }

    @Override public void onStart(Context c) {
        try {
            app = c == null ? null : c.getApplicationContext();
            Clock.I.init(c);
            pc = margyt();
            Cfg.register(pc);
            Cfg.load(pc);
            watchMemory();
            Bridge.publish();
            if (Cfg.on) {
                Scan.startTicker();
                Scan.poll();          // screens that were already open when the plugin started
            }
        } catch (Throwable e) {
            Guard.fail("start", e);
        }
    }

    private void watchMemory() {
        if (callbacks || app == null) return;
        try {
            app.registerComponentCallbacks(new ComponentCallbacks2() {
                @Override public void onTrimMemory(int level) {
                    try { if (level >= 10 && level < 20) Clock.I.lowMemory(); } catch (Throwable e) { Guard.fail("trim", e); }
                }
                @Override public void onLowMemory() {
                    try { Clock.I.lowMemory(); } catch (Throwable e) { Guard.fail("lowmem", e); }
                }
                @Override public void onConfigurationChanged(Configuration n) { }
            });
            callbacks = true;
        } catch (Throwable e) {
            Guard.fail("callbacks", e);
        }
    }

    @Override public void onActivityCreated(Activity a) {
        try { Scan.attach(a); } catch (Throwable e) { Guard.fail("created", e); }
    }

    @Override public void onActivityResumed(Activity a) {
        try {
            Scan.resumed(a);
            Scan.attach(a);
            Clock.I.update();
            if (Cfg.on) Scan.startTicker();
        } catch (Throwable e) { Guard.fail("resumed", e); }
    }

    @Override public void onActivityPaused(Activity a) {
        try { Scan.paused(); } catch (Throwable e) { Guard.fail("paused", e); }
    }

    @Override public void onSettingsChanged(String key) {
        try {
            if (Cfg.SNAP.equals(key)) {
                Diag.later();
                return;
            }
            Guard.reset();
            if (pc != null) Cfg.load(pc);
            Clock.I.resetLevel();
            Scan.restoreAll();
            if (Cfg.on) {
                Scan.startTicker();
                Scan.rescanAll();
                Scan.poll();
                Clock.I.update();
            } else {
                Scan.stopTicker();
            }
            Bridge.publish();
        } catch (Throwable e) { Guard.fail("settings", e); }
    }

    @Override public void onStop() {
        try {
            Scan.stopTicker();
            Scan.restoreAll();
            Clock.I.resetResumed();
            Bridge.publish();
        } catch (Throwable e) { Guard.fail("stop", e); }
    }
}
