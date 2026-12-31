package id.orbit.odin;

/**
 * Theme palette & layout resolver for Orbit 3.0.
 * Supports 5 themes (Orbit Slate, Pure OLED, Midnight Blue, Daylight Light, High Contrast)
 * and 3 Hero layout presets (Classic Shelf, Cinematic Fullscreen, Compact Split).
 */
public final class ThemeEngine {
    public static final int THEME_ORBIT = 0;
    public static final int THEME_OLED = 1;
    public static final int THEME_MIDNIGHT = 2;
    public static final int THEME_LIGHT = 3;
    public static final int THEME_HIGH_CONTRAST = 4;

    public static final int LAYOUT_CLASSIC = 0;
    public static final int LAYOUT_CINEMATIC = 1;
    public static final int LAYOUT_COMPACT = 2;

    public int bgBase;
    public int bgCard;
    public int bgPanel;
    public int inkMain;
    public int inkMuted;
    public int scrimLeftAlpha;
    public int scrimRightAlpha;
    public boolean isLight;
    public int defaultAccent;

    public void apply(int theme) {
        isLight = false;
        scrimLeftAlpha = 232;
        scrimRightAlpha = 140;
        defaultAccent = 0xFFFFD373;
        switch (theme) {
            case THEME_OLED:
                bgBase = 0xFF000000;
                bgCard = 0xFF10131A;
                bgPanel = 0xFA06080C;
                inkMain = 0xFFF7F8FA;
                inkMuted = 0xFF9AA5B6;
                break;
            case THEME_MIDNIGHT:
                bgBase = 0xFF071021;
                bgCard = 0xFF11203B;
                bgPanel = 0xFA0B162C;
                inkMain = 0xFFF2F6FF;
                inkMuted = 0xFF93A9C9;
                defaultAccent = 0xFF79CAFF;
                break;
            case THEME_LIGHT:
                isLight = true;
                bgBase = 0xFFF1F4F9;
                bgCard = 0xFFFFFFFF;
                bgPanel = 0xFAFFFFFF;
                inkMain = 0xFF141B29;
                inkMuted = 0xFF536078;
                scrimLeftAlpha = 238;
                scrimRightAlpha = 185;
                defaultAccent = 0xFFD98200;
                break;
            case THEME_HIGH_CONTRAST:
                bgBase = 0xFF000000;
                bgCard = 0xFF141414;
                bgPanel = 0xFF000000;
                inkMain = 0xFFFFFFFF;
                inkMuted = 0xFFE5E5E5;
                scrimLeftAlpha = 248;
                scrimRightAlpha = 210;
                defaultAccent = 0xFFFFEA00;
                break;
            case THEME_ORBIT:
            default:
                bgBase = 0xFF0C1018;
                bgCard = 0xFF182130;
                bgPanel = 0xFA101622;
                inkMain = 0xFFF2F4F8;
                inkMuted = 0xFF99A4B8;
                break;
        }
    }
}
