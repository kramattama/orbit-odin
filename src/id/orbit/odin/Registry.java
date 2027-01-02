package id.orbit.odin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Built-in system registry (70+ platforms), emulator mappings, and
 * curated clean titles/aliases for popular Android native ports & recomps
 * (tailored for Odin 2 libraries while working on any Android handheld).
 */
public final class Registry {

    public static final String PEANUTS_PKG = "dev.nxnative.android.peanuts";
    public static final String PEANUTS_LAUNCH = "dev.nxnative.android.peanuts.Launch";

    // Emulator package detection regex
    public static final Pattern EMU_PATTERN = Pattern.compile(
            "(^|[. _-])(emulator|emulators|emu|armsx2|ppsspp(gold)?|lime3ds|azahar|citra(_emu)?|"
            + "retroarch[^. ]*|duckstation|aethersx2|nethersx2|egggame|haku_x|flycast|drastic|"
            + "yakumo|dolphin(emu|mmjr2?)?|cemu|melon(ds)?|winlator[^. ]*|yuzu|eden_emulator|"
            + "ryujinx|sudachi|suyu|skyline|vita3k|lemonade|mupen64plus[^. ]*|mame4droid|"
            + "redream|scummvm|myboy|myoldboy|pizzaboy|classicboy|snes9x[^. ]*|nesoid|mdemu|"
            + "fceux|gbaemu|mgba|lemuroid|epsxe|fpse|yabasanshiro[^. ]*|playps2|pcsx2|dosbox[^. ]*|"
            + "getemuhub)([. _-]|$)",
            Pattern.CASE_INSENSITIVE);

    // Native port / recomp package detection regex
    public static final Pattern NATIVE_PORT_PATTERN = Pattern.compile(
            ".*(recomp|nx2a|nx2android|witcher3native|dsrnative|burnout|twilitrealm|"
            + "pokemonds|pokedaisy|gt4revisited|gt4r|xgowther|matteljv|pocketnative|"
            + "botwrecomp|acnhrecomp|mhgurecomp|nfsmwrecomp|dusklight).*",
            Pattern.CASE_INSENSITIVE);

    // Package label keywords indicating a game
    public static final Pattern GAME_LABEL_PATTERN = Pattern.compile(
            ".*(recomp|native|game|racing|rpg|legend|zelda|pokemon|mario|burnout|"
            + "dark\\s*souls|drakengard|god\\s*hand|god\\s*eater|witcher|hogwarts|"
            + "digimon|trails|monster\\s*hunter|gran\\s*turismo|need\\s*for\\s*speed|"
            + "animal\\s*crossing|dusklight|uno).*",
            Pattern.CASE_INSENSITIVE);

    // Skip DLC / Update NSPs and irrelevant files
    public static final Pattern UPDATE_DLC_PATTERN = Pattern.compile(
            ".*(\\b(update|dlc|patchdata)\\b|_dlc|\\[0[0-9a-f]{12}800\\]|v[0-9]{5,}\\.nsp).*",
            Pattern.CASE_INSENSITIVE);

    // Skip utility/asset subdirectories while scanning ROMs
    public static final Pattern SKIP_DIR_PATTERN = Pattern.compile(
            "^(android|romfs|exefs|bios|.*bios.*|cache|updates?|dlc|.*dlcs?\\)|ark.*|"
            + "psp-update.*|savedata|saves?|textures|shaders|mods|firmware|.*-work|data|obb|"
            + "themes|logs?|skins?|cheats?|drivers?|peanuts|pack|direct|covers|ciso|finalspeed|"
            + "psvita|winlator|installers?|tools?|utils?|utilities|backups?)$",
            Pattern.CASE_INSENSITIVE);

    // Auto-scan root folder candidates
    public static final Pattern AUTO_ROOT_PATTERN = Pattern.compile(
            "^(download|pc|roms?|games?|retro|emulation|emulators?|retroarch|is[oa]s?|"
            + "consoles?|ps[1234p]|switch|nintendo|3ds|nds|snes|gba|arcade)$",
            Pattern.CASE_INSENSITIVE);

    // Curated clean titles keyed by normalized package OR normalized raw title
    public static final Map<String, String> CLEAN_TITLES = new HashMap<>();
    // Curated Wikipedia article overrides keyed by normalized clean title
    public static final Map<String, String> WIKI_ALIASES = new HashMap<>();
    // Curated Libretro / GameTDB system override for native ports that represent console classics
    public static final Map<String, String> PORT_COVER_SYSTEM = new HashMap<>();

    static {
        // Odin 2 popular Android recomps & native ports
        title("com.botwrecomp.android", "The Legend of Zelda: Breath of the Wild", "The Legend of Zelda: Breath of the Wild", "Switch");
        title("botwrecompandroid", "The Legend of Zelda: Breath of the Wild", "The Legend of Zelda: Breath of the Wild", "Switch");
        title("io.github.acnhrecomp", "Animal Crossing: New Horizons", "Animal Crossing: New Horizons", "Switch");
        title("animalcrossing", "Animal Crossing: New Horizons", "Animal Crossing: New Horizons", "Switch");
        title("acnhrecomp", "Animal Crossing: New Horizons", "Animal Crossing: New Horizons", "Switch");
        title("com.dsrnative.app", "Dark Souls Remastered", "Dark Souls Remastered", "Switch");
        title("darksoulsremastered", "Dark Souls Remastered", "Dark Souls Remastered", "Switch");
        title("darksoulsrem", "Dark Souls Remastered", "Dark Souls Remastered", "Switch");
        title("com.pdg3android.xgowther2102", "Drakengard 3", "Drakengard 3", "PS3");
        title("drakengard3", "Drakengard 3", "Drakengard 3", "PS3");
        title("org.gt4revisited.gt4r", "Gran Turismo 4", "Gran Turismo 4", "PS2");
        title("gt4revisited", "Gran Turismo 4", "Gran Turismo 4", "PS2");
        title("dev.twilitrealm.dusk", "The Legend of Zelda: Twilight Princess", "The Legend of Zelda: Twilight Princess", "GameCube");
        title("dusklight", "The Legend of Zelda: Twilight Princess", "The Legend of Zelda: Twilight Princess", "GameCube");
        title("dev.ess.witcher3native", "The Witcher 3: Wild Hunt", "The Witcher 3: Wild Hunt", "Switch");
        title("witcher3nativeghostedition", "The Witcher 3: Wild Hunt", "The Witcher 3: Wild Hunt", "Switch");
        title("com.xerenge.burnout", "Burnout Revenge", "Burnout Revenge", "PS2");
        title("burnout3takedown", "Burnout 3: Takedown", "Burnout 3: Takedown", "PS2");
        title("io.github.nfsmwrecomp", "Need for Speed: Most Wanted", "Need for Speed: Most Wanted (2005 video game)", "PS2");
        title("nfsmw", "Need for Speed: Most Wanted", "Need for Speed: Most Wanted (2005 video game)", "PS2");
        title("com.mhgu.recomp", "Monster Hunter Generations Ultimate", "Monster Hunter Generations", "Switch");
        title("io.github.morerokk.mhgurecomp", "Monster Hunter Generations Ultimate", "Monster Hunter Generations", "Switch");
        title("mhgurecomp", "Monster Hunter Generations Ultimate", "Monster Hunter Generations", "Switch");
        title("mhgu", "Monster Hunter Generations Ultimate", "Monster Hunter Generations", "Switch");
        title("mhriseportludashi", "Monster Hunter Rise", "Monster Hunter Rise", "Switch");
        title("godeater3portantutu", "God Eater 3", "God Eater 3", "Switch");
        title("godhand", "God Hand", "God Hand", "PS2");
        title("hotwheelsunleashed2turbocharged", "Hot Wheels Unleashed 2: Turbocharged", "Hot Wheels Unleashed 2: Turbocharged", "Switch");
        title("mariokart8deluxe", "Mario Kart 8 Deluxe", "Mario Kart 8", "Switch");
        title("trailsinthesky1stchapter", "Trails in the Sky 1st Chapter", "The Legend of Heroes: Trails in the Sky", "Switch");
        title("pokmonlegendsza", "Pokémon Legends: Z-A", "Pokémon Legends: Z-A", "Switch");
        title("pokemonalphasapphire", "Pokémon Alpha Sapphire", "Pokémon Omega Ruby and Alpha Sapphire", "3DS");
        title("com.matteljv.uno", "UNO", "Uno (video game)", "Android");
        title("uno", "UNO", "Uno (video game)", "Android");
        title("com.pokedaisy.app", "PokeDaisy", "Pokémon", "Android");
        title("org.nx2a.t010062e01fe0c000", "Digimon Story: Time Stranger", "Digimon Story: Time Stranger", "Switch");
        title("digimonstorytimestranger", "Digimon Story: Time Stranger", "Digimon Story: Time Stranger", "Switch");

        // Switch title ID mappings (verified against actual Odin 2 pack/game.tsv metadata!)
        title("01007ef00011e000", "The Legend of Zelda: Breath of the Wild", "The Legend of Zelda: Breath of the Wild", "Switch");
        title("0100152000022000", "Mario Kart 8 Deluxe", "Mario Kart 8", "Switch");
        title("0100000011d90000", "Pokémon Legends: Arceus", "Pokémon Legends: Arceus", "Switch");
        title("01006bb00c6f0800", "The Legend of Zelda: Link's Awakening", "The Legend of Zelda: Link's Awakening (2019 video game)", "Switch");
        title("01002c9022770000", "Trails in the Sky 1st Chapter", "The Legend of Heroes: Trails in the Sky", "Switch");
        title("0100f43008c44000", "Pokémon Legends: Z-A", "Pokémon Legends: Z-A", "Switch");
        title("0100f7e00c70e000", "Hogwarts Legacy", "Hogwarts Legacy", "Switch");
        title("010062e01fe0c000", "Digimon Story: Time Stranger", "Digimon Story: Time Stranger", "Switch");
        title("0100f2c0115b6000", "The Legend of Zelda: Tears of the Kingdom", "The Legend of Zelda: Tears of the Kingdom", "Switch");
        title("hogwartslegacy", "Hogwarts Legacy", "Hogwarts Legacy", "Switch");
        title("pokmonlegendsza", "Pokémon Legends: Z-A", "Pokémon Legends: Z-A", "Switch");
        title("pokemonlegendsza", "Pokémon Legends: Z-A", "Pokémon Legends: Z-A", "Switch");
        title("thelegendofzeldabreathofthewild", "The Legend of Zelda: Breath of the Wild", "The Legend of Zelda: Breath of the Wild", "Switch");
    }

    private static void title(String key, String clean, String wiki, String coverSys) {
        String nk = norm(key);
        CLEAN_TITLES.put(nk, clean);
        String nc = norm(clean);
        if (wiki != null && !wiki.isEmpty()) {
            WIKI_ALIASES.put(nc, wiki);
        }
        if (coverSys != null && !coverSys.isEmpty()) {
            PORT_COVER_SYSTEM.put(nc, coverSys);
        }
    }

    public static String norm(String s) {
        if (s == null) return "";
        return s.toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
    }

    public static String cleanRawTitle(String raw) {
        if (raw == null) return "";
        String t = raw.trim();
        // Strip file extension if present
        int dot = t.lastIndexOf('.');
        if (dot > 0 && t.length() - dot <= 8) {
            String ext = t.substring(dot + 1).toLowerCase(Locale.US);
            if (!ext.isEmpty() && ext.matches("[a-z0-9]+")) {
                t = t.substring(0, dot);
            }
        }
        // Remove region/version brackets and trailing version strings
        t = t.replaceAll("\\s*[\\[(].*", "");
        t = t.replaceAll("(?i)\\s+v\\d+(\\.\\d+)+$", "");
        // Handle inverted leading articles like "Legend of Zelda, The - Twilight Princess"
        t = t.replaceAll("(?i)^(.+?),\\s*(the|a|an)\\s*[-:]?\\s*", "$2 $1: ");
        t = t.replaceAll(":\\s*$", "");
        t = t.replace('_', ' ');
        t = t.replaceAll("\\s+", " ").trim();
        return t.isEmpty() ? raw.trim() : t;
    }

    public static String resolveTitle(String pkg, String raw, String titleId) {
        // 1. Curated Android package mapping (e.g. com.botwrecomp.android -> BOTW)
        if (pkg != null && !pkg.isEmpty()) {
            String hit = CLEAN_TITLES.get(norm(pkg));
            if (hit != null) return hit;
        }
        // 2. Actual descriptive filename/label ALWAYS wins over hardcoded Title ID guesses!
        String cleaned = cleanRawTitle(raw);
        if (cleaned != null && !cleaned.isEmpty()) {
            String hit = CLEAN_TITLES.get(norm(cleaned));
            if (hit != null) return hit;
            hit = CLEAN_TITLES.get(norm(raw));
            if (hit != null) return hit;
            if (!isGenericName(cleaned)) {
                return cleaned;
            }
        }
        // 3. Fallback to Title ID mapping only when filename is blank/generic/hex-only
        if (titleId != null && !titleId.isEmpty()) {
            String hit = CLEAN_TITLES.get(norm(titleId));
            if (hit != null) return hit;
        }
        return cleaned != null && !cleaned.isEmpty() ? cleaned : (raw == null ? "" : raw.trim());
    }

    private static boolean isGenericName(String name) {
        String n = name.trim().toLowerCase(Locale.US);
        return n.isEmpty()
                || n.matches("01[0-9a-f]{14}")
                || n.equals("base")
                || n.equals("game")
                || n.equals("rom")
                || n.equals("main")
                || n.equals("data")
                || n.equals("eboot");
    }

    public static String wikiQueryFor(Models.GameEntry g) {
        if (g.wikiTitle != null && !g.wikiTitle.trim().isEmpty()) {
            return g.wikiTitle.trim();
        }
        String alias = WIKI_ALIASES.get(norm(g.title));
        if (alias != null) return alias;
        return g.title;
    }

    public static LinkedHashMap<String, Models.SystemDef> defaultSystems() {
        LinkedHashMap<String, Models.SystemDef> m = new LinkedHashMap<>();
        add(m, "PS2", "PS2", "iso chd cso bin gz",
                "come.nanodata.armsx2 com.armsx2.nightly xyz.aethersx2.android",
                "Sony - PlayStation 2", "PS2");
        add(m, "PSP", "PSP", "cso iso pbp zso",
                "org.ppsspp.ppsspp org.ppsspp.ppssppgold",
                "Sony - PlayStation Portable", "PSP");
        add(m, "Switch", "SW", "nsp xci nsz xcz nup",
                "dev.eden.eden_emulator.nightly dev.eden.eden_emulator org.yuzu.yuzu_emu org.sudachi.sudachi_emu " + PEANUTS_PKG,
                "Nintendo - Switch", "SW");
        add(m, "3DS", "3DS", "3ds cci cxi",
                "io.github.lime3ds.android org.azahar_emu.azahar io.github.azahar_emu.azahar org.citra.citra_emu",
                "Nintendo - Nintendo 3DS", "3DS");
        add(m, "GameCube", "GC", "rvz gcm gcz iso",
                "org.dolphinemu.dolphinemu org.dolphinemu.mmjr",
                "Nintendo - GameCube", "GC");
        add(m, "Wii", "WII", "wbfs wad rvz iso",
                "org.dolphinemu.dolphinemu org.dolphinemu.mmjr",
                "Nintendo - Wii", "WII");
        add(m, "Wii U", "WIIU", "wua wud wux rpx",
                "info.cemu.cemu",
                "Nintendo - Wii U", "WIIU");
        add(m, "PS1", "PS1", "cue m3u chd pbp iso",
                "com.github.stenzek.duckstation com.epsxe.ePSXe",
                "Sony - PlayStation", "PS1");
        add(m, "PS3", "PS3", "pkg", "", "Sony - PlayStation 3", "PS3");
        add(m, "PS Vita", "VITA", "vpk", "org.vita3k.emulator", "Sony - PlayStation Vita", "VITA");
        add(m, "PS4", "PS4", "pkg", "", "Sony - PlayStation 4", null);
        add(m, "Xbox", "XBX", "xbe iso", "com.rfandango.haku_x", "Microsoft - Xbox", null);
        add(m, "Xbox 360", "X360", "xex iso", "", "Microsoft - Xbox 360", null);
        add(m, "NES", "NES", "nes unif", "", "Nintendo - Nintendo Entertainment System", null);
        add(m, "Famicom Disk System", "FDS", "fds", "", "Nintendo - Family Computer Disk System", null);
        add(m, "SNES", "SNES", "sfc smc", "", "Nintendo - Super Nintendo Entertainment System", null);
        add(m, "Nintendo 64", "N64", "n64 z64 v64", "", "Nintendo - Nintendo 64", null);
        add(m, "Game Boy", "GB", "gb", "", "Nintendo - Game Boy", null);
        add(m, "Game Boy Color", "GBC", "gbc", "", "Nintendo - Game Boy Color", null);
        add(m, "Game Boy Advance", "GBA", "gba", "", "Nintendo - Game Boy Advance", null);
        add(m, "Nintendo DS", "NDS", "nds dsi",
                "org.drasticds.drastic me.magnum.melonds",
                "Nintendo - Nintendo DS", "DS");
        add(m, "Virtual Boy", "VB", "vb", "", "Nintendo - Virtual Boy", null);
        add(m, "Pokémon Mini", "PMIN", "min", "", "Nintendo - Pokemon Mini", null);
        add(m, "Master System", "SMS", "sms", "", "Sega - Master System - Mark III", null);
        add(m, "Mega Drive", "MD", "md gen smd", "", "Sega - Mega Drive - Genesis", null);
        add(m, "Sega CD", "SCD", "cue chd", "", "Sega - Mega-CD - Sega CD", null);
        add(m, "32X", "32X", "32x", "", "Sega - 32X", null);
        add(m, "Game Gear", "GG", "gg", "", "Sega - Game Gear", null);
        add(m, "Saturn", "SAT", "cue chd", "", "Sega - Saturn", null);
        add(m, "Dreamcast", "DC", "gdi cdi chd", "com.flycast.emulator", "Sega - Dreamcast", null);
        add(m, "Naomi", "NAO", "zip", "com.flycast.emulator", "Sega - Naomi", null);
        add(m, "Arcade", "ARC", "zip chd", "", "FBNeo - Arcade Games", null);
        add(m, "Neo Geo", "NG", "neo zip", "", "SNK - Neo Geo", null);
        add(m, "Neo Geo CD", "NGCD", "cue", "", "SNK - Neo Geo CD", null);
        add(m, "Neo Geo Pocket", "NGP", "ngp ngc", "", "SNK - Neo Geo Pocket Color", null);
        add(m, "PC Engine", "PCE", "pce", "", "NEC - PC Engine - TurboGrafx 16", null);
        add(m, "PC Engine CD", "PCCD", "cue chd", "", "NEC - PC Engine CD - TurboGrafx-CD", null);
        add(m, "SuperGrafx", "SGX", "sgx", "", "NEC - PC Engine SuperGrafx", null);
        add(m, "Atari 2600", "2600", "a26", "", "Atari - 2600", null);
        add(m, "Atari 5200", "5200", "a52", "", "Atari - 5200", null);
        add(m, "Atari 7800", "7800", "a78", "", "Atari - 7800", null);
        add(m, "Atari Lynx", "LYNX", "lnx", "", "Atari - Lynx", null);
        add(m, "Atari Jaguar", "JAG", "jag j64", "", "Atari - Jaguar", null);
        add(m, "Atari ST", "ST", "st stx", "", "Atari - ST", null);
        add(m, "3DO", "3DO", "iso chd", "", "The 3DO Company - 3DO", null);
        add(m, "Philips CD-i", "CDI", "chd", "", "Philips - Videopac+", null);
        add(m, "WonderSwan", "WS", "ws wsc", "", "Bandai - WonderSwan Color", null);
        add(m, "ColecoVision", "COL", "col", "", "Coleco - ColecoVision", null);
        add(m, "Intellivision", "INT", "int", "", "Mattel - Intellivision", null);
        add(m, "Vectrex", "VEC", "vec", "", "GCE - Vectrex", null);
        add(m, "Odyssey 2", "O2", "o2", "", "Magnavox - Odyssey2", null);
        add(m, "Amiga", "AMI", "adf lha", "", "Commodore - Amiga", null);
        add(m, "Commodore 64", "C64", "d64 t64 prg", "", "Commodore - 64", null);
        add(m, "MSX", "MSX", "mx1 mx2", "", "Microsoft - MSX", null);
        add(m, "ZX Spectrum", "ZX", "tzx z80", "", "Sinclair - ZX Spectrum", null);
        add(m, "Amstrad CPC", "CPC", "dsk", "", "Amstrad - CPC", null);
        add(m, "Apple II", "A2", "woz", "", null, null);
        add(m, "PC-98", "PC98", "hdm", "", null, null);
        add(m, "DOS", "DOS", "bat", "", "DOS", null);
        add(m, "Windows", "WIN", "exe", "", null, null);
        add(m, "Linux", "LNX", "appimage", "", null, null);
        add(m, "ScummVM", "SVM", "scummvm", "", "ScummVM", null);
        add(m, "PICO-8", "P8", "p8", "", "PICO-8", null);
        add(m, "J2ME", "J2ME", "jar", "", null, null);
        add(m, "N-Gage", "NGG", "ngage", "", null, null);
        add(m, "Android", "AND", "", "", null, null);
        add(m, "Emulator", "EMU", "", "", null, null);
        add(m, "App", "APP", "", "", null, null);
        return m;
    }

    private static void add(LinkedHashMap<String, Models.SystemDef> map,
                            String name, String shortCode, String exts, String emus,
                            String libretroDir, String gametdbCode) {
        map.put(name, new Models.SystemDef(name, shortCode, exts, emus, libretroDir, gametdbCode, false));
    }

    public static String shortBadge(String systemName, Map<String, Models.SystemDef> sysMap) {
        if (systemName == null) return "";
        Models.SystemDef d = sysMap.get(systemName);
        if (d != null && d.shortCode != null && !d.shortCode.isEmpty()) return d.shortCode;
        if (systemName.length() <= 4) return systemName.toUpperCase(Locale.US);
        return systemName.substring(0, 3).toUpperCase(Locale.US);
    }

    public static List<String> knownEmulatorPackages() {
        return Collections.unmodifiableList(Arrays.asList(
                "come.nanodata.armsx2", "com.armsx2.nightly", "xyz.aethersx2.android",
                "org.ppsspp.ppsspp", "org.ppsspp.ppssppgold",
                "dev.eden.eden_emulator.nightly", "dev.eden.eden_emulator", "org.yuzu.yuzu_emu",
                "io.github.lime3ds.android", "org.azahar_emu.azahar", "org.citra.citra_emu",
                "org.dolphinemu.dolphinemu", "info.cemu.cemu",
                "com.github.stenzek.duckstation", "com.flycast.emulator",
                "org.drasticds.drastic", "me.magnum.melonds",
                "com.rfandango.haku_x", PEANUTS_PKG, "app.getemuhub.android"
        ));
    }
}
