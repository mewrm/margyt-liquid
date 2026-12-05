package cat.mewrm.liquid;

import android.app.Activity;
import android.content.Context;

import cat.narezany.margyt.plugin.MargyPlugin;
import cat.narezany.margyt.plugin.PluginContext;

/**
 * Liquid for margy t: moving colour instead of flat black.
 * Every hook is wrapped: an exception thrown into margy t would switch the plugin off.
 */
public class Liquid extends MargyPlugin {
    static final String VERSION = "1.0.0";
    static PluginContext pc;
    static Context app;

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
        } catch (Throwable e) {
            log("start: " + e);
        }
    }

    @Override public void onActivityCreated(Activity a) {
        try { Scan.attach(a); } catch (Throwable e) { log("created: " + e); }
    }

    @Override public void onActivityResumed(Activity a) {
        try {
            Scan.resumed(a);
            Scan.attach(a);
            Clock.I.update();
        } catch (Throwable e) { log("resumed: " + e); }
    }

    @Override public void onActivityPaused(Activity a) {
        try { Scan.paused(); } catch (Throwable e) { log("paused: " + e); }
    }

    @Override public void onSettingsChanged(String key) {
        try {
            if (pc != null) Cfg.load(pc);
            Scan.restoreAll();
            if (Cfg.on) {
                Scan.rescanAll();
                Clock.I.update();
            }
        } catch (Throwable e) { log("settings: " + e); }
    }

    @Override public void onStop() {
        try {
            Scan.restoreAll();
            Clock.I.resetResumed();
        } catch (Throwable e) { log("stop: " + e); }
    }
}
