package cat.mewrm.liquid;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.PowerManager;
import android.view.Choreographer;

import java.util.ArrayList;

/** One shared frame clock for every wall, plus the accelerometer (tilt and shake). */
final class Clock implements Choreographer.FrameCallback, SensorEventListener {
    static final Clock I = new Clock();

    private final ArrayList<Wall> walls = new ArrayList<Wall>();
    private Context app;
    private boolean running;
    private int resumed;
    private long last;
    private float t;
    private float tx, ty, targetX, targetY;
    private boolean sensing;
    private long lastShake, shakeFirst;
    private long saverCheck, lastPoll;
    private boolean saverOn;

    private Clock() { }

    void init(Context c) { if (app == null && c != null) app = c.getApplicationContext(); }

    void add(Wall w) { if (!walls.contains(w)) walls.add(w); }

    void clear() {
        walls.clear();
        stopAll();
    }

    /** Activity became visible / hidden. */
    void resume() { resumed++; update(); }

    void pause() { if (resumed > 0) resumed--; update(); }

    void resetResumed() { resumed = 0; }

    /** Re-evaluate after a settings change or when walls appear. */
    void update() {
        boolean want = Cfg.on && resumed > 0 && !walls.isEmpty();
        if (want && !running) {
            running = true;
            last = 0;
            try { Choreographer.getInstance().postFrameCallback(this); } catch (Throwable e) { running = false; }
        } else if (!want && running) {
            running = false;
            try { Choreographer.getInstance().removeFrameCallback(this); } catch (Throwable ignore) { }
        }
        boolean needSensor = Cfg.on && resumed > 0
            && (Cfg.motion == Engine.MOTION_TILT || Cfg.diag);
        if (needSensor && !sensing) startSensor();
        else if (!needSensor && sensing) stopSensor();
    }

    private void stopAll() {
        running = false;
        try { Choreographer.getInstance().removeFrameCallback(this); } catch (Throwable ignore) { }
        stopSensor();
    }

    private void startSensor() {
        if (app == null) return;
        try {
            SensorManager sm = (SensorManager) app.getSystemService(Context.SENSOR_SERVICE);
            if (sm == null) return;
            Sensor s = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (s == null) return;
            sensing = sm.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME);
        } catch (Throwable e) { sensing = false; }
    }

    private void stopSensor() {
        if (!sensing || app == null) { sensing = false; return; }
        try {
            SensorManager sm = (SensorManager) app.getSystemService(Context.SENSOR_SERVICE);
            if (sm != null) sm.unregisterListener(this);
        } catch (Throwable ignore) { }
        sensing = false;
    }

    private boolean powerSave(long now) {
        if (!Cfg.saver || app == null) return false;
        if (now - saverCheck > 2000000000L) {
            saverCheck = now;
            try {
                PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
                saverOn = pm != null && pm.isPowerSaveMode();
            } catch (Throwable e) { saverOn = false; }
        }
        return saverOn;
    }

    @Override public void doFrame(long nanos) {
        if (!running) return;
        try {
            Choreographer.getInstance().postFrameCallback(this);
            long gap = 1000000000L / Engine.fpsOf(Cfg.fps);
            if (last != 0 && nanos - last < gap - 3000000L) return;
            float dt = last == 0 ? 0f : (nanos - last) / 1e9f;
            if (dt > 0.1f) dt = 0.1f;
            last = nanos;
            t += dt * Engine.speedFactor(Cfg.speed);
            tx += (targetX - tx) * 0.12f;
            ty += (targetY - ty) * 0.12f;
            if (nanos - lastPoll > 450000000L) { lastPoll = nanos; Scan.poll(true); }
            boolean hold = powerSave(nanos);
            for (int i = walls.size() - 1; i >= 0; i--) {
                Wall w = walls.get(i);
                if (w.getCallback() == null && w.hasDrawn()) { walls.remove(i); continue; }
                w.tiltX = tx;
                w.tiltY = ty;
                if (w.frozen || hold) {
                    if (!w.hasDrawn()) w.tick(t);
                } else {
                    w.tick(t);
                }
            }
            if (walls.isEmpty()) update();
        } catch (Throwable e) {
            Liquid.log("clock: " + e);
        }
    }

    @Override public void onSensorChanged(SensorEvent e) {
        try {
            float x = e.values[0], y = e.values[1], z = e.values[2];
            if (Cfg.motion == Engine.MOTION_TILT) {
                targetX = Engine.clampF(-x / 9.8f, -1f, 1f);
                targetY = Engine.clampF((7.0f - y) / 5.0f, -1f, 1f);
            }
            if (Cfg.diag) {
                double g = Math.sqrt(x * x + y * y + z * z);
                if (g > 26.0) {
                    long now = System.currentTimeMillis();
                    if (now - lastShake < 150) return;
                    if (shakeFirst != 0 && now - shakeFirst < 1400) {
                        shakeFirst = 0;
                        lastShake = now;
                        Diag.run();
                    } else {
                        shakeFirst = now;
                        lastShake = now;
                    }
                }
            }
        } catch (Throwable ex) {
            Liquid.log("sensor: " + ex);
        }
    }

    @Override public void onAccuracyChanged(Sensor s, int accuracy) { }
}
