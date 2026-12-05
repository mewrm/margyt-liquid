package cat.mewrm.liquid;

import cat.narezany.margyt.plugin.PluginContext;

/** Settings: registered once with margy t, read back into plain fields. */
final class Cfg {
    private Cfg() {}

    static final String ON = "liquid_on", PALETTE = "liquid_palette", MOTION = "liquid_motion",
        POWER = "liquid_power", SPEED = "liquid_speed", SIZE = "liquid_size", COUNT = "liquid_count",
        FPS = "liquid_fps", BASE = "liquid_base", BARS = "liquid_bars", FREEZE_FEED = "liquid_freeze_feed",
        SAVER = "liquid_saver", PROFILE = "liquid_profile", BANNER = "liquid_banner", FADE = "liquid_fade",
        GLASS = "liquid_glass", SHEETS = "liquid_sheets", DIAG = "liquid_diag", SAFE = "liquid_safe", SNAP = "liquid_snap";

    static boolean on = true, bars = true, freezeFeed = false, saver = true, sheets = true, diag = false,
        safeAllowed = true, safe = false;
    static int palette = 0, motion = 0, power = 5, speed = 4, size = 5, count = 5, fps = 1, base = 1,
        profile = 1, banner = 0, fade = 5, glass = 6;
    static int accent = 0xFF3D8BFF;


    // Each call is guarded on its own: if a newer or older margy t lacks one of them, the rest still work.
    private static void sec(PluginContext c, String t) { try { c.addSettingsSection(t); } catch (Throwable e) { Guard.fail("settings", e); } }
    private static void tog(PluginContext c, String t, String d, String k, boolean def) { try { c.addSettingsToggle(t, d, k, def); } catch (Throwable e) { Guard.fail("settings", e); } }
    private static void cho(PluginContext c, String t, String d, String k, String[] o, int def) { try { c.addSettingsChoice(t, d, k, o, def); } catch (Throwable e) { Guard.fail("settings", e); } }
    private static void sli(PluginContext c, String t, String d, String k, int lo, int hi, int def) { try { c.addSettingsSlider(t, d, k, lo, hi, def); } catch (Throwable e) { Guard.fail("settings", e); } }
    private static boolean gb(PluginContext c, String k, boolean def) { try { return c.getBoolean(k, def); } catch (Throwable e) { return def; } }
    private static int gi(PluginContext c, String k, int def) { try { return c.getInt(k, def); } catch (Throwable e) { return def; } }

    static void register(PluginContext c) {
        sec(c, "Liquid — текучий фон");
        tog(c, "Включить Liquid", "Плывущие цветные пятна вместо чёрного фона", ON, true);
        cho(c, "Цвета", "Набор красок. «Цвет акцента» берёт цвет из настроек margy t", PALETTE, Engine.PALETTE_NAMES, 0);
        cho(c, "Движение", "«Наклон телефона» — пятна перетекают, когда ты наклоняешь экран", MOTION, Engine.MOTION_NAMES, 0);
        sli(c, "Яркость", "Насколько яркие пятна", POWER, 1, 10, 5);
        sli(c, "Скорость", "Как быстро плывут пятна", SPEED, 1, 10, 4);
        sli(c, "Размер пятен", "Мелкие и резкие или огромные и мягкие", SIZE, 1, 10, 5);
        sli(c, "Количество пятен", "Больше пятен — богаче, но чуть тяжелее", COUNT, 2, 8, 5);
        cho(c, "Фон под пятнами", "Что видно между пятнами", BASE, Engine.BASE_NAMES, 1);

        sec(c, "Где показывать");
        tog(c, "Фон по бокам видео", "Пятна на месте чёрных полос у видео", BARS, true);
        tog(c, "Окна и комментарии", "Нижние окна и диалоги тоже получают фон", SHEETS, true);
        sli(c, "Прозрачность карточек", "Матовое стекло: больше — прозрачнее", GLASS, 1, 10, 6);

        sec(c, "Профиль");
        cho(c, "Профиль", "Стеклянные карточки сохраняют читаемость блоков", PROFILE, Engine.PROFILE_NAMES, 1);
        cho(c, "Баннер профиля", "Если у профиля есть баннер, он плавно переходит в фон", BANNER, Engine.BANNER_NAMES, 0);
        sli(c, "Мягкость перехода", "Высота затухания у нижнего края баннера", FADE, 1, 10, 5);

        sec(c, "Батарея");
        cho(c, "Кадров в секунду", "Меньше кадров — меньше нагрузка", FPS, Engine.FPS_NAMES, 1);
        tog(c, "Замирать в ленте", "Пока смотришь ленту, фон стоит на месте", FREEZE_FEED, false);
        tog(c, "Замирать при экономии заряда", "Когда включён режим экономии", SAVER, true);
        tog(c, "Безопасный режим после вылетов", "Если приложение недавно вылетало (по записям SafeNet), Liquid временно работает в облегчённом режиме", SAFE, true);

        sec(c, "Для разработчика");
        tog(c, "Снимок экрана через 10 секунд", "Переключи, потом открой проблемный экран: через 10 секунд Liquid сохранит описание экрана (в Загрузки и в буфер обмена)", SNAP, false);
        tog(c, "Снимок экрана по встряске", "Встряхни телефон — в Загрузки сохранится описание экрана для автора", DIAG, false);
    }

    static void load(PluginContext c) {
        on = gb(c, ON, true);
        palette = Engine.clampInt(gi(c, PALETTE, 0), 0, Engine.PALETTE_NAMES.length - 1);
        motion = Engine.clampInt(gi(c, MOTION, 0), 0, Engine.MOTION_NAMES.length - 1);
        power = Engine.clampInt(gi(c, POWER, 5), 1, 10);
        speed = Engine.clampInt(gi(c, SPEED, 4), 1, 10);
        size = Engine.clampInt(gi(c, SIZE, 5), 1, 10);
        count = Engine.clampInt(gi(c, COUNT, 5), 2, 8);
        base = Engine.clampInt(gi(c, BASE, 1), 0, 2);
        bars = gb(c, BARS, true);
        sheets = gb(c, SHEETS, true);
        glass = Engine.clampInt(gi(c, GLASS, 6), 1, 10);
        profile = Engine.clampInt(gi(c, PROFILE, 1), 0, 2);
        banner = Engine.clampInt(gi(c, BANNER, 0), 0, 1);
        fade = Engine.clampInt(gi(c, FADE, 5), 1, 10);
        fps = Engine.clampInt(gi(c, FPS, 1), 0, 2);
        freezeFeed = gb(c, FREEZE_FEED, false);
        saver = gb(c, SAVER, true);
        diag = gb(c, DIAG, false);
        safeAllowed = gb(c, SAFE, true);
        try { accent = c.accentColour() | 0xFF000000; } catch (Throwable ignore) { }
        safe = false;
        applySafe(safeAllowed && Bridge.recentCrashes() >= 2);
    }

    /** Light mode after crashes: lowest frame rate, fewer blobs, no dialog handling. Settings stay as the user set them. */
    static void applySafe(boolean want) {
        boolean now = want && safeAllowed;
        if (now == safe) return;
        safe = now;
        if (safe) {
            fps = 0;
            sheets = false;
            if (count > 3) count = 3;
        }
    }
}
