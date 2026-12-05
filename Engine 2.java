package cat.mewrm.liquid;

/**
 * Pure maths: palettes, blob motion, colour helpers. No Android classes here,
 * so everything in this file is covered by the unit tests.
 */
final class Engine {
    private Engine() {}

    static final String[] PALETTE_NAMES = {
        "Океан", "Закат", "Неон", "Аврора", "Лава",
        "Ягоды", "Мята", "Монохром", "Цвет акцента", "Радуга",
        "Полночь", "Космос", "Тёмный лес", "Бордо", "Кофе", "Сумерки"
    };
    static final int PAL_ACCENT = 8;

    /** [0] = deep base colour, [1..5] = blob colours. */
    private static final int[][] PALETTES = {
        {0xFF030A18, 0xFF1E6BFF, 0xFF00B8D9, 0xFF2F3DFF, 0xFF14D6C4, 0xFF6A8CFF},
        {0xFF140608, 0xFFFF5A3C, 0xFFFF2E7E, 0xFFFFA23A, 0xFFB5179E, 0xFFFF7A59},
        {0xFF08040F, 0xFFFF2BD6, 0xFF00F0FF, 0xFF7B2BFF, 0xFF39FF88, 0xFFFFE62B},
        {0xFF030D0B, 0xFF00E39A, 0xFF2D6BFF, 0xFF9B5CFF, 0xFF00C2FF, 0xFF5CFFB0},
        {0xFF100403, 0xFFFF3B1F, 0xFFFF8A00, 0xFFD10F3A, 0xFFFFC400, 0xFF9E1B00},
        {0xFF0B0412, 0xFFB5179E, 0xFF7209B7, 0xFFF72585, 0xFF560BAD, 0xFFE056FD},
        {0xFF03100D, 0xFF2EE6A6, 0xFF1AA7A1, 0xFF7CF7C9, 0xFF1E8CFF, 0xFF9BFFD9},
        {0xFF050505, 0xFFFFFFFF, 0xFFB0B0C0, 0xFF8A8AA0, 0xFFE0E0F0, 0xFF6A6A7A},
        {0xFF050505, 0xFF888888, 0xFF888888, 0xFF888888, 0xFF888888, 0xFF888888}, // filled from accent
        {0xFF050509, 0xFFFF3B3B, 0xFFFFD21F, 0xFF2BE36B, 0xFF1FC8FF, 0xFFA05CFF},
        // dark themes: deep base, soft low-key blobs
        {0xFF02040C, 0xFF16286E, 0xFF0E1A4A, 0xFF1F3A8A, 0xFF0A1236, 0xFF2A2F7A},
        {0xFF05030C, 0xFF3A1E7A, 0xFF1B1F5E, 0xFF5A2A8C, 0xFF0F2A5C, 0xFF2B1459},
        {0xFF020A06, 0xFF0F4A2A, 0xFF0A3320, 0xFF1A5C3A, 0xFF123D2E, 0xFF0C5A4A},
        {0xFF0A0305, 0xFF5C0F26, 0xFF3D0A1A, 0xFF7A1632, 0xFF2A0712, 0xFF6B1A3A},
        {0xFF0A0604, 0xFF5A3A24, 0xFF3E2718, 0xFF7A5030, 0xFF2A1A10, 0xFF6B4A32},
        {0xFF080A12, 0xFF3A4A6B, 0xFF2A3350, 0xFF5A4A7A, 0xFF1E2640, 0xFF4A5C80}
    };

    static final String[] MOTION_NAMES = {
        "Плавание", "Дыхание", "Волны", "Вихрь",
        "Орбиты", "Лава-лампа", "Отскок", "Наклон телефона"
    };
    static final int MOTION_BREATH = 1, MOTION_TILT = 7;

    static final String[] FPS_NAMES = {"15 — экономно", "30 — по умолчанию", "60 — плавно"};
    static final String[] BASE_NAMES = {"Чёрный (AMOLED)", "Глубокий — цвет палитры", "Графит"};
    static final String[] PROFILE_NAMES = {"Как везде", "Стеклянные карточки", "Не трогать"};
    static final String[] BANNER_NAMES = {"Плавный переход", "Без обработки"};

    static int fpsOf(int choice) { return choice == 0 ? 15 : choice == 2 ? 60 : 30; }

    // ------------------------------------------------------------ palettes

    static int clampInt(int v, int lo, int hi) { return v < lo ? lo : v > hi ? hi : v; }
    static float clampF(float v, float lo, float hi) { return v < lo ? lo : v > hi ? hi : v; }

    /** Returns 6 colours: base + 5 blob colours. Never null, never shorter than 6. */
    static int[] palette(int idx, int accent) {
        idx = clampInt(idx, 0, PALETTES.length - 1);
        int[] p = PALETTES[idx].clone();
        if (idx == PAL_ACCENT) {
            float[] hsv = rgbToHsv(accent);
            if (hsv[1] < 0.15f) hsv[1] = 0.15f;      // grey accent stays grey-ish but not dead
            if (hsv[2] < 0.55f) hsv[2] = 0.55f;
            p[0] = hsvToRgb(hsv[0], Math.min(1f, hsv[1]), 0.06f);
            p[1] = hsvToRgb(hsv[0], hsv[1], clampF(hsv[2], 0.7f, 1f));
            p[2] = hsvToRgb(hsv[0] + 24f, hsv[1], clampF(hsv[2], 0.7f, 1f));
            p[3] = hsvToRgb(hsv[0] - 24f, hsv[1], clampF(hsv[2] * 0.9f, 0.6f, 1f));
            p[4] = hsvToRgb(hsv[0], hsv[1] * 0.55f, 1f);
            p[5] = hsvToRgb(hsv[0] + 48f, hsv[1], clampF(hsv[2], 0.7f, 1f));
        }
        return p;
    }

    /** Base colour under the blobs: 0 black, 1 palette deep colour, 2 graphite. */
    static int baseColour(int baseChoice, int[] pal) {
        if (baseChoice == 0) return 0xFF000000;
        if (baseChoice == 2) return 0xFF0E0E12;
        return pal[0];
    }

    static int withAlpha(int rgb, int a) { return (clampInt(a, 0, 255) << 24) | (rgb & 0xFFFFFF); }

    static float[] rgbToHsv(int c) {
        float r = ((c >> 16) & 255) / 255f, g = ((c >> 8) & 255) / 255f, b = (c & 255) / 255f;
        float mx = Math.max(r, Math.max(g, b)), mn = Math.min(r, Math.min(g, b)), d = mx - mn;
        float h;
        if (d == 0f) h = 0f;
        else if (mx == r) h = 60f * (((g - b) / d) % 6f);
        else if (mx == g) h = 60f * (((b - r) / d) + 2f);
        else h = 60f * (((r - g) / d) + 4f);
        if (h < 0f) h += 360f;
        return new float[]{h, mx == 0f ? 0f : d / mx, mx};
    }

    static int hsvToRgb(float h, float s, float v) {
        h = h % 360f;
        if (h < 0f) h += 360f;
        s = clampF(s, 0f, 1f);
        v = clampF(v, 0f, 1f);
        float c = v * s, x = c * (1f - Math.abs((h / 60f) % 2f - 1f)), m = v - c;
        float r, g, b;
        if (h < 60f) { r = c; g = x; b = 0; }
        else if (h < 120f) { r = x; g = c; b = 0; }
        else if (h < 180f) { r = 0; g = c; b = x; }
        else if (h < 240f) { r = 0; g = x; b = c; }
        else if (h < 300f) { r = x; g = 0; b = c; }
        else { r = c; g = 0; b = x; }
        int R = Math.round((r + m) * 255f), G = Math.round((g + m) * 255f), B = Math.round((b + m) * 255f);
        return 0xFF000000 | (clampInt(R, 0, 255) << 16) | (clampInt(G, 0, 255) << 8) | clampInt(B, 0, 255);
    }

    // ------------------------------------------------------------- motion

    private static final float GOLD = 2.3999632f; // golden angle, radians

    private static float tri(float x) { // triangle wave 0..1..0, period 1
        x = x - (float) Math.floor(x);
        return x < 0.5f ? x * 2f : 2f - x * 2f;
    }

    /** Anchor point of blob i out of n, spread by the golden angle: x,y in 0..1. */
    static void anchor(int i, int n, float[] out) {
        float a = i * GOLD;
        float r = 0.18f + 0.30f * ((i + 0.5f) / Math.max(1, n));
        out[0] = 0.5f + r * (float) Math.cos(a) * 1.05f;
        out[1] = 0.5f + r * (float) Math.sin(a) * 1.25f;
    }

    /**
     * Position of blob i at animation time t (seconds, already multiplied by speed).
     * out[0], out[1] are fractions of the area; they stay roughly within -0.2..1.2.
     * tx, ty are the smoothed phone tilt in -1..1 (only used by MOTION_TILT).
     */
    static void place(int motion, int i, int n, float t, float tx, float ty, float[] out) {
        float ph = i * GOLD;
        float x, y;
        float[] a = new float[2];
        anchor(i, n, a);
        switch (motion) {
            case 1: // breathing: stay near the anchor, tiny sway
                x = a[0] + 0.03f * (float) Math.sin(t * 0.21f + ph);
                y = a[1] + 0.03f * (float) Math.cos(t * 0.17f + ph * 1.3f);
                break;
            case 2: { // waves: travel across, bobbing
                float u = (t * 0.045f + (float) i / Math.max(1, n));
                u = u - (float) Math.floor(u);
                x = u * 1.5f - 0.25f;
                y = 0.5f + 0.32f * (float) Math.sin(u * 6.2831855f + ph + t * 0.25f);
                break;
            }
            case 3: { // swirl around the centre
                float ang = t * 0.17f * (1f + 0.13f * i) + ph;
                float r = 0.14f + 0.34f * ((i + 0.5f) / Math.max(1, n));
                x = 0.5f + r * (float) Math.cos(ang) * 0.95f;
                y = 0.5f + r * (float) Math.sin(ang) * 1.15f;
                break;
            }
            case 4: { // orbits around own anchor
                float k = 0.42f * (1f + 0.3f * (i % 3));
                x = a[0] + 0.17f * (float) Math.cos(t * k + ph);
                y = a[1] + 0.17f * (float) Math.sin(t * k * 0.9f + ph);
                break;
            }
            case 5: // lava lamp: slow tall vertical travel
                x = a[0] + 0.07f * (float) Math.sin(t * 0.27f + ph);
                y = 0.5f + 0.62f * (float) Math.sin(t * 0.085f * (1f + 0.11f * i) + ph);
                break;
            case 6: { // bounce between the edges
                x = -0.05f + 1.1f * tri(t * 0.052f * (1f + 0.31f * (i % 3)) + ph / 6.2831855f);
                y = -0.05f + 1.1f * tri(t * 0.041f * (1f + 0.23f * ((i + 1) % 3)) + ph / 3.1415927f);
                break;
            }
            case 7: { // tilt: gentle float plus parallax lean towards the tilt
                float par = 0.5f + (float) i / Math.max(1, n);
                x = a[0] + 0.10f * (float) Math.sin(t * 0.23f + ph) + tx * 0.28f * par;
                y = a[1] + 0.10f * (float) Math.cos(t * 0.19f + ph) + ty * 0.28f * par;
                break;
            }
            default: // 0: drifting
                x = 0.5f + 0.36f * (float) Math.sin(t * 0.31f + ph * 1.3f)
                         + 0.12f * (float) Math.sin(t * 0.57f + ph * 0.7f);
                y = 0.5f + 0.36f * (float) Math.cos(t * 0.27f + ph)
                         + 0.12f * (float) Math.cos(t * 0.49f + ph * 1.9f);
        }
        out[0] = x;
        out[1] = y;
    }

    /** Radius multiplier (breathing pulses, other motions stay at 1). */
    static float pulse(int motion, int i, float t) {
        if (motion != MOTION_BREATH) return 1f;
        return 1f + 0.22f * (float) Math.sin(t * 0.7f + i * GOLD);
    }

    /** Blob radius in px for an area of w x h. size is the 1..10 slider. */
    static float radius(int size, int w, int h, int i) {
        float f = 0.5f + clampInt(size, 1, 10) * 0.1f;           // 0.6 .. 1.5
        float base = Math.max(w, h) * 0.42f * f;
        float var = 0.85f + 0.3f * (((i * 7) % 5) / 4f);          // 0.85 .. 1.15
        return Math.max(8f, base * var);
    }

    /** Centre alpha of a blob (0..255) from the brightness slider 1..10. */
    static int blobAlpha(int power) {
        float a = 0.10f + clampInt(power, 1, 10) * 0.075f;        // 0.175 .. 0.85
        return clampInt(Math.round(a * 255f), 0, 255);
    }

    /** Speed slider 1..10 -> time multiplier. */
    static float speedFactor(int speed) {
        return 0.25f + clampInt(speed, 1, 10) * 0.17f;            // 0.42 .. 1.95
    }

    // --------------------------------------------------- colour judgement

    static float luma(int argb) {
        return (0.299f * ((argb >> 16) & 255) + 0.587f * ((argb >> 8) & 255) + 0.114f * (argb & 255)) / 255f;
    }

    /** A solid, nearly black fill: the kind of background this plugin replaces. */
    static boolean isDarkSolid(int argb) {
        return ((argb >>> 24) >= 0xE6) && luma(argb) < 0.18f;
    }

    /** Colour of a frosted card: the original colour lifted a little, translucent. glass is 1..10. */
    static int glassColour(int original, int glass) {
        int r = (original >> 16) & 255, g = (original >> 8) & 255, b = original & 255;
        r = r + (255 - r) * 7 / 100;
        g = g + (255 - g) * 7 / 100;
        b = b + (255 - b) * 7 / 100;
        float alpha = 0.80f - clampInt(glass, 1, 10) * 0.055f;    // 0.745 .. 0.25
        return (Math.round(alpha * 255f) << 24) | (r << 16) | (g << 8) | b;
    }

    // -------------------------------------------------- layer classification

    static final int KIND_GLASS = 0, KIND_PANEL = 1, KIND_SURFACE = 2;

    /**
     * What to do with a dark opaque layer of the given area (px) in a window of the given area.
     * Whole-window surfaces turn transparent, big panels get their own copy of the wallpaper
     * (so nothing behind them shows through), small cards become frosted glass.
     * In dialogs and sheets there are no surfaces: the dimmed screen behind is not ours.
     */
    static int kind(long area, long total, boolean sheet) {
        if (total <= 0) return KIND_GLASS;
        long pct = area * 100L / total;
        if (sheet) return pct >= 10 ? KIND_PANEL : KIND_GLASS;
        if (pct >= 85) return KIND_SURFACE;
        if (pct >= 30) return KIND_PANEL;
        return KIND_GLASS;
    }

    /** Lower the frame rate one step when real frames come much slower than asked. */
    static int nextFpsChoice(int cur, float avgFrameMs, int targetFps) {
        if (cur <= 0) return 0;
        float want = 1000f / Math.max(1, targetFps);
        return avgFrameMs > want * 1.8f ? cur - 1 : cur;
    }

    // ------------------------------------------------------ class names

    /** Splits a camel-case class name into lower-case words: "UserProfileActivity" -> user, profile, activity. */
    static java.util.ArrayList<String> words(String className) {
        java.util.ArrayList<String> out = new java.util.ArrayList<String>();
        if (className == null) return out;
        int cut = Math.max(className.lastIndexOf('.'), className.lastIndexOf('$'));
        String n = className.substring(cut + 1);
        StringBuilder cur = new StringBuilder();
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            boolean upper = Character.isUpperCase(c);
            boolean prevLower = i > 0 && Character.isLowerCase(n.charAt(i - 1));
            boolean nextLower = i + 1 < n.length() && Character.isLowerCase(n.charAt(i + 1));
            boolean prevUpper = i > 0 && Character.isUpperCase(n.charAt(i - 1));
            if (cur.length() > 0 && upper && (prevLower || (prevUpper && nextLower))) {
                out.add(cur.toString().toLowerCase());
                cur.setLength(0);
            }
            if (Character.isLetterOrDigit(c)) cur.append(c);
        }
        if (cur.length() > 0) out.add(cur.toString().toLowerCase());
        return out;
    }

    static boolean hasWord(String className, String... wanted) {
        java.util.ArrayList<String> w = words(className);
        for (String x : wanted) if (w.contains(x)) return true;
        return false;
    }

    // ------------------------------------------------------------- banner

    /**
     * Does a view at (top, w, h) look like a profile banner on a screen sw x sh?
     * Wide, medium height, near the top of the window.
     */
    static boolean looksLikeBanner(int top, int w, int h, int sw, int sh) {
        if (sw <= 0 || sh <= 0) return false;
        return w >= sw * 0.85f && h >= sh * 0.10f && h <= sh * 0.46f
            && top <= sh * 0.40f && top >= -h;
    }

    /** Height in px of the soft transition at the banner's lower edge. fade is 1..10. */
    static int fadeHeight(int bannerH, int fade) {
        float f = 0.10f + clampInt(fade, 1, 10) * 0.045f;          // 0.145 .. 0.55
        return Math.max(1, Math.round(bannerH * f));
    }

    /** Blob centre y inside the free area below the banner. y01 in -0.2..1.2. */
    static float mapY(float y01, int safeTop, int h) {
        if (safeTop <= 0) return y01 * h;
        return safeTop + y01 * (h - safeTop);
    }
}
