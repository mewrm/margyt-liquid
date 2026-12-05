package cat.mewrm.liquid;

import cat.narezany.margyt.plugin.PluginContext;

/** Settings: registered once with margy t, read back into plain fields. */
final class Cfg {
    private Cfg() {}

    static final String ON = "liquid_on", PALETTE = "liquid_palette", MOTION = "liquid_motion",
        POWER = "liquid_power", SPEED = "liquid_speed", SIZE = "liquid_size", COUNT = "liquid_count",
        FPS = "liquid_fps", BASE = "liquid_base", BARS = "liquid_bars", FREEZE_FEED = "liquid_freeze_feed",
        SAVER = "liquid_saver", PROFILE = "liquid_profile", BANNER = "liquid_banner", FADE = "liquid_fade",
        GLASS = "liquid_glass", SHEETS = "liquid_sheets", DIAG = "liquid_diag";

    static boolean on = true, bars = true, freezeFeed = false, saver = true, sheets = true, diag = false;
    static int palette = 0, motion = 0, power = 5, speed = 4, size = 5, count = 5, fps = 1, base = 1,
        profile = 1, banner = 0, fade = 5, glass = 6;
    static int accent = 0xFF3D8BFF;

    static void register(PluginContext c) {
        c.addSettingsSection("Liquid — живые обои");
        c.addSettingsToggle("Включить Liquid", "Плывущие цветные пятна вместо чёрного фона", ON, true);
        c.addSettingsChoice("Цвета", "Набор красок. «Цвет акцента» берёт цвет из настроек margy t", PALETTE, Engine.PALETTE_NAMES, 0);
        c.addSettingsChoice("Движение", "«Наклон телефона» — пятна перетекают, когда ты наклоняешь экран", MOTION, Engine.MOTION_NAMES, 0);
        c.addSettingsSlider("Яркость", "Насколько яркие пятна", POWER, 1, 10, 5);
        c.addSettingsSlider("Скорость", "Как быстро плывут пятна", SPEED, 1, 10, 4);
        c.addSettingsSlider("Размер пятен", "Мелкие и резкие или огромные и мягкие", SIZE, 1, 10, 5);
        c.addSettingsSlider("Количество пятен", "Больше пятен — богаче, но чуть тяжелее", COUNT, 2, 8, 5);
        c.addSettingsChoice("Фон под пятнами", "Что видно между пятнами", BASE, Engine.BASE_NAMES, 1);

        c.addSettingsSection("Где показывать");
        c.addSettingsToggle("Обои по бокам видео", "Пятна на месте чёрных полос у видео", BARS, true);
        c.addSettingsToggle("Окна и комментарии", "Нижние окна и диалоги тоже получают обои", SHEETS, true);
        c.addSettingsSlider("Прозрачность карточек", "Матовое стекло: больше — прозрачнее", GLASS, 1, 10, 6);

        c.addSettingsSection("Профиль");
        c.addSettingsChoice("Профиль", "Стеклянные карточки сохраняют читаемость блоков", PROFILE, Engine.PROFILE_NAMES, 1);
        c.addSettingsChoice("Баннер профиля", "Если у профиля есть баннер, он плавно переходит в фон", BANNER, Engine.BANNER_NAMES, 0);
        c.addSettingsSlider("Мягкость перехода", "Высота затухания у нижнего края баннера", FADE, 1, 10, 5);

        c.addSettingsSection("Батарея");
        c.addSettingsChoice("Кадров в секунду", "Меньше кадров — меньше нагрузка", FPS, Engine.FPS_NAMES, 1);
        c.addSettingsToggle("Замирать в ленте", "Пока смотришь ленту, обои стоят на месте", FREEZE_FEED, false);
        c.addSettingsToggle("Замирать при экономии заряда", "Когда включён режим экономии", SAVER, true);

        c.addSettingsSection("Для разработчика");
        c.addSettingsToggle("Снимок экрана по встряске", "Встряхни телефон — в Загрузки сохранится описание экрана для автора", DIAG, false);
    }

    static void load(PluginContext c) {
        on = c.getBoolean(ON, true);
        palette = Engine.clampInt(c.getInt(PALETTE, 0), 0, Engine.PALETTE_NAMES.length - 1);
        motion = Engine.clampInt(c.getInt(MOTION, 0), 0, Engine.MOTION_NAMES.length - 1);
        power = Engine.clampInt(c.getInt(POWER, 5), 1, 10);
        speed = Engine.clampInt(c.getInt(SPEED, 4), 1, 10);
        size = Engine.clampInt(c.getInt(SIZE, 5), 1, 10);
        count = Engine.clampInt(c.getInt(COUNT, 5), 2, 8);
        base = Engine.clampInt(c.getInt(BASE, 1), 0, 2);
        bars = c.getBoolean(BARS, true);
        sheets = c.getBoolean(SHEETS, true);
        glass = Engine.clampInt(c.getInt(GLASS, 6), 1, 10);
        profile = Engine.clampInt(c.getInt(PROFILE, 1), 0, 2);
        banner = Engine.clampInt(c.getInt(BANNER, 0), 0, 1);
        fade = Engine.clampInt(c.getInt(FADE, 5), 1, 10);
        fps = Engine.clampInt(c.getInt(FPS, 1), 0, 2);
        freezeFeed = c.getBoolean(FREEZE_FEED, false);
        saver = c.getBoolean(SAVER, true);
        diag = c.getBoolean(DIAG, false);
        try { accent = c.accentColour() | 0xFF000000; } catch (Throwable ignore) { }
    }
}
