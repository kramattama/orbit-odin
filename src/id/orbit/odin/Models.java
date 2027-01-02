package id.orbit.odin;

import java.util.ArrayList;
import java.util.List;

/** Shared data models for Orbit 2.0. */
public final class Models {

    public static final String TAB_ALL = "__ALL__";
    public static final String TAB_FAV = "__FAV__";
    public static final String TAB_RECENT = "__RECENT__";
    public static final String TAB_CONTINUE = "__CONTINUE__";
    public static final String TAB_UNKNOWN = "__UNKNOWN__";
    public static final String COL_PREFIX = "col:";

    public static final String SYS_ANDROID = "Android";
    public static final String SYS_EMULATOR = "Emulator";
    public static final String SYS_APP = "App";
    public static final String SYS_UNKNOWN = "Unrecognized";
    public static final String SYS_NUP = "NUP";

    public static final class SystemDef {
        public final String name;
        public final List<String> exts = new ArrayList<>();
        public final List<String> emulators = new ArrayList<>();
        public final String shortCode;
        public final String libretroDir;
        public final String gametdbCode;
        public final boolean custom;

        public SystemDef(String name, String shortCode, String extList, String emuList,
                         String libretroDir, String gametdbCode, boolean custom) {
            this.name = name;
            this.shortCode = shortCode;
            this.libretroDir = libretroDir;
            this.gametdbCode = gametdbCode;
            this.custom = custom;
            if (extList != null && !extList.trim().isEmpty()) {
                for (String e : extList.trim().toLowerCase().split("\\s+")) {
                    if (!e.isEmpty()) exts.add(e);
                }
            }
            if (emuList != null && !emuList.trim().isEmpty()) {
                for (String p : emuList.trim().split("\\s+")) {
                    if (!p.isEmpty()) emulators.add(p);
                }
            }
        }
    }

    public static final class GameEntry {
        public String id;           // stable unique key (pkg name or normalized path hash)
        public String raw;          // raw APK label or filename
        public String title;        // display title (custom override > alias > cleaned raw)
        public String pkg;          // Android package name (for apps/recomps/emulators)
        public String source;       // ROM absolute path or null for native Android apps
        public String system;       // System name (e.g. "Android", "PS2", "3DS", "Switch", "NUP")
        public String desc;         // short synopsis
        public String metaSource;   // "Wikipedia", "Libretro", "GameTDB", "SteamGridDB", "Local"
        public String wikiTitle;    // optional override title for online scraping
        public String titleId;      // Switch/NUP 16-hex title ID if detected
        public long size;           // ROM file size in bytes (0 if unknown/app)
        public boolean hasCover;    // whether cached cover file exists
        public boolean isDuplicate; // flagged by duplicate detector
        public String dupGroup;     // normalized title key for duplicates
        public int plays;           // launch count
        public long lastPlayed;     // epoch ms
        public long playtimeMs;     // total tracked playtime in ms
        public boolean favorite;
        public boolean hidden;
        public boolean loading;     // scraper currently fetching
        public boolean isSystemApp;
        public boolean missingRom;  // true if ROM file disappeared (e.g. unmounted SD)
        public String raBadge;      // RetroAchievements progress badge e.g. "14/50 · 28%"
        public String year;         // release year e.g. "2017"
        public String genre;        // e.g. "Action RPG"
        public String developer;    // e.g. "Nintendo EPD"
        public boolean isNew;       // added within last 7 days
        public List<GameEntry> versions; // merged duplicate versions when Merge Duplicates is ON

        public String coverKey() {
            String base = (title != null && !title.isEmpty()) ? title : raw;
            if (base == null) base = id;
            String n = base.toLowerCase().replaceAll("[^a-z0-9]", "");
            if (n.isEmpty()) n = id.toLowerCase().replaceAll("[^a-z0-9]", "");
            return n;
        }
    }

    public interface Pick {
        void pick(int index);
    }

    public interface Edit {
        void edit(String value);
    }

    public static final class Panel {
        public final String title;
        public final String subtitle;
        public final String[] entries;
        public final String[] badges;
        public final Pick action;
        public final Panel parent;
        public int at;
        public int first;

        public Panel(String title, String[] entries, Pick action, Panel parent) {
            this(title, null, entries, null, action, parent);
        }

        public Panel(String title, String subtitle, String[] entries, String[] badges, Pick action, Panel parent) {
            this.title = title;
            this.subtitle = subtitle;
            this.entries = entries;
            this.badges = badges;
            this.action = action;
            this.parent = parent;
        }

        public void scroll(int visibleRows) {
            if (at < 0) at = 0;
            if (at >= entries.length) at = Math.max(0, entries.length - 1);
            if (at < first) first = at;
            if (at >= first + visibleRows) first = at - visibleRows + 1;
            if (first < 0) first = 0;
        }
    }

    public static final class FocusAudit {
        public boolean supported;
        public boolean companionAlive;
        public boolean canWriteDirectly;
        public List<String> currentList = new ArrayList<>();
        public List<String> missingGames = new ArrayList<>();
    }
}
