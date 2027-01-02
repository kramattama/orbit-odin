package id.orbit.odin;

import java.util.HashMap;
import java.util.Map;

/**
 * Lightweight multi-language string registry.
 * Default language is English ("en"); Bahasa Indonesia ("id") is built-in.
 */
public final class Strings {
    public static final String LANG_EN = "en";
    public static final String LANG_ID = "id";
    public static final String LANG_MS = "ms";
    public static final String LANG_ES = "es";
    public static final String LANG_JA = "ja";

    private static volatile String lang = LANG_EN;
    private static final Map<String, String> EN = new HashMap<>();
    private static final Map<String, String> ID = new HashMap<>();
    private static final Map<String, String> MS = new HashMap<>();
    private static final Map<String, String> ES = new HashMap<>();
    private static final Map<String, String> JA = new HashMap<>();

    static {
        // Tabs & Navigation
        p("tab_all", "All", "Semua");
        p("tab_fav", "Favorites", "Favorit");
        p("tab_recent", "Recent", "Terakhir");
        p("tab_continue", "Continue", "Lanjut Main");
        p("tab_unplayed", "Unplayed", "Belum Dimainkan");
        p("tab_missing_cover", "No Cover", "Tanpa Cover");
        p("tab_hidden", "Hidden", "Tersembunyi");
        p("tab_unknown", "Unrecognized", "Belum Dikenali");

        // Primary actions & Footer
        p("play", "Play", "Main");
        p("favorite", "Favorite", "Favorit");
        p("unfavorite", "Unfavorite", "Hapus Favorit");
        p("fav_added", "Added to favorites", "Ditambahkan ke favorit");
        p("fav_removed", "Removed from favorites", "Dihapus dari favorit");
        p("details", "Details", "Detail");
        p("settings", "Settings", "Pengaturan");
        p("grid", "Grid", "Kisi");
        p("shelf", "Shelf", "Rak");
        p("back", "Back", "Kembali");
        p("select", "Select", "Pilih");
        p("save", "Save", "Simpan");
        p("cancel", "Cancel", "Batal");
        p("close", "Close", "Tutup");
        p("yes", "Yes", "Ya");
        p("no", "No", "Tidak");
        p("ok", "OK", "OK");
        p("delete", "Delete", "Hapus");
        p("edit", "Edit", "Edit");
        p("none", "None", "Tidak ada");
        p("on", "On", "Aktif");
        p("off", "Off", "Nonaktif");
        p("auto", "Auto", "Otomatis");
        p("custom", "Custom", "Kustom");
        p("search", "Search", "Cari");
        p("sort", "Sort", "Urutkan");
        p("random", "Random", "Acak");

        // Empty states
        p("empty_all", "No games found", "Belum ada game");
        p("empty_fav", "No favorites yet", "Belum ada favorit");
        p("empty_recent", "No play history yet", "Belum ada riwayat");
        p("empty_cat", "No games in ", "Belum ada game di ");
        p("empty_search", "No matching games", "Tidak ada game yang cocok");
        p("scanning", "Scanning library…", "Memindai koleksi…");
        p("scan_done", "Library updated · ", "Koleksi diperbarui · ");
        p("scan_failed", "Scan failed", "Gagal memindai");

        // Sorts
        p("sort_title", "Title A–Z", "Judul A–Z");
        p("sort_recent", "Last Played", "Terakhir dibuka");
        p("sort_plays", "Most Played", "Sering dibuka");
        p("sort_playtime", "Most Time", "Waktu main terbanyak");
        p("sort_size", "ROM Size", "Ukuran ROM");
        p("sort_fav", "Favorites First", "Favorit dahulu");
        p("sort_system", "System", "Sistem");

        // Hero & Metadata
        p("plays_suffix", " plays", " kali dibuka");
        p("play_single", "1 play", "1 kali dibuka");
        p("never_played", "Never played", "Belum pernah dibuka");
        p("dup_badge", "DUP", "DUP");
        p("no_desc", "Press Y for details or fetch info online.", "Tekan Y untuk detail atau unduh info online.");
        p("total_time", "Played ", "Dimainkan ");

        // Quick Filters & Collections
        p("quick_filter", "Quick filter", "Filter cepat");
        p("filter_all", "All items", "Semua item");
        p("filter_fav", "Favorites only", "Favorit saja");
        p("filter_unplayed", "Unplayed", "Belum dimainkan");
        p("filter_no_cover", "Missing cover", "Tanpa cover");
        p("filter_duplicates", "Duplicates", "Duplikat");
        p("collections", "Collections", "Koleksi");
        p("new_collection", "New collection", "Koleksi baru");
        p("collection_name", "Collection name", "Nama koleksi");
        p("add_to_collection", "Add to collection", "Tambah ke koleksi");
        p("remove_from_collection", "Remove from collection", "Hapus dari koleksi");
        p("manage_collections", "Manage collections", "Kelola koleksi");
        p("collection_empty_hint", "Empty name cancels", "Kosongkan untuk batal");
        p("collection_created", "Collection created", "Koleksi dibuat");
        p("collection_deleted", "Collection deleted", "Koleksi dihapus");
        p("delete_collection_q", "Delete collection?", "Hapus koleksi?");

        // Settings menu
        p("s_language", "Language", "Bahasa");
        p("s_appearance", "Appearance & layout", "Tampilan & tata letak");
        p("s_controls", "Controls & feedback", "Kontrol & umpan balik");
        p("s_scrape_batch", "Fetch missing covers & info", "Unduh cover & info kurang");
        p("s_scrape_settings", "Scraper & SteamGridDB", "Scraper & SteamGridDB");
        p("s_collections", "Collections & playlists", "Koleksi & daftar putar");
        p("s_duplicates", "Manage duplicates", "Kelola duplikat");
        p("s_focus", "Exclude key focus (Odin 2)", "Exclude key focus (Odin 2)");
        p("s_rescan", "Rescan library", "Pindai ulang koleksi");
        p("s_systems", "Systems & emulators", "Sistem & emulator");
        p("s_add_system", "Add system / device", "Tambah sistem / perangkat");
        p("s_add_folder", "Add ROM folder", "Tambah folder ROM");
        p("s_manage_folders", "Manage extra folders", "Kelola folder tambahan");
        p("s_sys_apps", "System apps", "Aplikasi sistem");
        p("s_hidden", "Hidden items", "Item tersembunyi");
        p("s_backup", "Backup & restore", "Cadangkan & pulihkan");
        p("s_launcher", "Default home launcher", "Launcher utama (Home)");
        p("s_ota", "Check for updates (OTA)", "Cek pembaruan (OTA)");
        p("s_ota_auto", "Auto-check updates", "Cek update otomatis");
        p("ota_checking", "Checking GitHub for updates…", "Memeriksa pembaruan di GitHub…");
        p("ota_uptodate", "Orbit is up to date · v", "Orbit sudah terbaru · v");
        p("ota_available", "Update available: v", "Pembaruan tersedia: v");
        p("ota_downloading", "Downloading update", "Mengunduh pembaruan");
        p("ota_install_now", "Download & Install", "Unduh & Pasang");
        p("ota_later", "Later", "Nanti");
        p("ota_need_perm", "Allow 'Install unknown apps' for Orbit", "Izinkan 'Pasang aplikasi tidak dikenal' untuk Orbit");
        p("ota_failed", "Update check failed", "Gagal memeriksa pembaruan");
        p("s_about", "About & data", "Tentang & data");

        // v2.3.0 features
        p("s_insights", "Playtime insights", "Statistik waktu main");
        p("s_tabs", "Tab order & visibility", "Urutan & tampilan tab");
        p("s_bgm", "Menu BGM music", "Musik latar menu (BGM)");
        p("s_bgm_vol", "BGM volume", "Volume BGM");
        p("s_bgm_next", "Skip track", "Lagu berikutnya");
        p("s_bgm_hint", "Drop .mp3/.ogg files in /sdcard/Orbit/bgm/", "Taruh file .mp3/.ogg di /sdcard/Orbit/bgm/");
        p("s_wallpaper", "Custom wallpaper", "Wallpaper kustom");
        p("s_wallpaper_clear", "Clear wallpaper", "Hapus wallpaper");
        p("s_font_scale", "Text size", "Ukuran teks");
        p("s_idle_saver", "Idle battery saver", "Hemat baterai saat diam");
        p("s_eco_mode", "Power saver mode", "Mode hemat daya");
        p("eco_auto", "Auto (≤20%)", "Otomatis (≤20%)");
        p("eco_on", "Always On", "Selalu aktif");
        p("eco_off", "Off", "Nonaktif");
        p("s_ra", "RetroAchievements", "RetroAchievements");
        p("s_ra_user", "RA username", "Username RA");
        p("s_ra_key", "RA Web API key", "API key Web RA");
        p("s_ra_sync", "Sync achievements now", "Sinkronkan pencapaian");
        p("s_ra_synced", "RA synced · ", "RA tersinkron · ");
        p("s_web", "Wi-Fi Web Manager", "Web Manager Wi-Fi");
        p("s_web_on", "Start Web Manager", "Aktifkan Web Manager");
        p("s_web_off", "Stop Web Manager", "Matikan Web Manager");
        p("s_web_running", "Open in PC browser: ", "Buka di browser PC: ");
        p("s_kiosk", "Kiosk / PIN lock", "Mode Kiosk / PIN");
        p("kiosk_set", "Set 4-digit PIN (empty to disable)", "Atur PIN 4 digit (kosong untuk nonaktif)");
        p("kiosk_enter", "Enter PIN to unlock Settings", "Masukkan PIN untuk membuka Pengaturan");
        p("kiosk_wrong", "Wrong PIN", "PIN salah");
        p("kiosk_saved", "Kiosk PIN updated", "PIN Kiosk diperbarui");
        p("d_cover_picker", "Browse online covers (picker)", "Pilih cover online (galeri)");
        p("d_verify_rom", "Verify ROM file", "Verifikasi file ROM");
        p("d_delete_rom", "Delete ROM file", "Hapus file ROM");
        p("d_delete_rom_q", "Permanently delete this ROM file?", "Hapus permanen file ROM ini?");
        p("d_rom_ok", "ROM verified OK", "File ROM valid & tersedia");
        p("d_rom_missing", "ROM file missing!", "File ROM tidak ditemukan!");
        p("d_rom_deleted", "ROM deleted", "File ROM dihapus");
        p("d_media_gallery", "Screenshots / preview", "Galeri screenshot / preview");
        p("d_media_none", "Place images or .mp4 in /sdcard/Orbit/media/", "Taruh gambar atau .mp4 di /sdcard/Orbit/media/");
        p("picker_searching", "Searching online covers…", "Mencari kandidat cover…");
        p("picker_none", "No online covers found", "Tidak ada cover ditemukan");
        p("scrape_failed_list", "Failed scrapes", "Cover gagal diunduh");
        p("tab_move_up", "Move to front", "Pindahkan ke depan");
        p("tab_toggle_vis", "Toggle show / hide", "Tampilkan / sembunyikan");
        p("font_small", "Compact", "Kecil");
        p("font_normal", "Normal", "Normal");
        p("font_large", "Large", "Besar");
        p("s_permission", "Enable file access", "Aktifkan akses file");

        // Appearance options
        p("a_cover_fit", "Cover framing", "Bingkai cover");
        p("fit_smart", "Smart crop (top-biased)", "Crop pintar (fokus atas)");
        p("fit_contain", "Fit whole cover", "Pas seluruh cover");
        p("fit_fill", "Center crop", "Crop tengah");
        p("a_card_ratio", "Card shape", "Bentuk kartu");
        p("ratio_portrait", "Portrait (2:3)", "Potret (2:3)");
        p("ratio_square", "Square (1:1)", "Persegi (1:1)");
        p("ratio_wide", "Wide (16:9)", "Lebar (16:9)");
        p("a_card_size", "Card size", "Ukuran kartu");
        p("size_compact", "Compact", "Ringkas");
        p("size_normal", "Normal", "Normal");
        p("size_large", "Large", "Besar");
        p("a_theme", "Theme preset", "Preset tema");
        p("theme_orbit", "Orbit Slate", "Orbit Slate");
        p("theme_oled", "Pure OLED", "OLED Hitam");
        p("theme_midnight", "Midnight Blue", "Biru Malam");
        p("a_accent", "Accent color", "Warna aksen");
        p("accent_dynamic", "Match cover", "Ikuti cover");
        p("accent_amber", "Amber", "Amber");
        p("accent_mint", "Mint", "Mint");
        p("accent_sky", "Sky", "Biru");
        p("accent_lavender", "Lavender", "Lavender");
        p("accent_coral", "Coral", "Coral");
        p("accent_hex", "Custom #RRGGBB", "Warna HEX sendiri");
        p("a_backdrop", "Blurred cover backdrop", "Latar cover blur");
        p("a_badges", "Show platform badges", "Tampilkan badge platform");
        p("a_show_storage", "Show storage in header", "Tampilkan sisa penyimpanan");
        p("a_motion", "Animation style", "Gaya animasi");
        p("motion_dynamic", "Dynamic", "Dinamis");
        p("motion_minimal", "Minimal", "Minimal");
        p("motion_off", "Off", "Mati");

        // Controls
        p("c_swap_ab", "Swap A and B buttons", "Tukar tombol A dan B");
        p("c_haptics", "D-pad haptic feedback", "Getaran halus D-pad");
        p("c_sfx", "UI sound effects", "Efek suara UI");
        p("c_sfx_vol", "Sound volume", "Volume suara");
        p("vol_low", "Soft", "Pelan");
        p("vol_med", "Medium", "Sedang");
        p("vol_high", "Loud", "Kencang");
        p("c_repeat", "Hold repeat speed", "Kecepatan tahan");
        p("speed_relaxed", "Relaxed", "Santai");
        p("speed_normal", "Normal", "Normal");
        p("speed_fast", "Fast", "Cepat");
        p("c_guide", "Controller guide", "Panduan kontrol");
        p("guide_body",
                "D-pad / Left Stick    Navigate\n"
                + "Right Stick           Jump page\n"
                + "L1 / R1               Switch tab\n"
                + "L2 / R2               Sort / Search\n"
                + "L3                    Category picker\n"
                + "R3                    Random game\n"
                + "SELECT                Shelf / Grid\n"
                + "START                 Settings\n"
                + "A                     Play / Select\n"
                + "B                     Back / Close\n"
                + "X                     Toggle Favorite\n"
                + "Y                     Game Details",
                "D-pad / Stik kiri     Navigasi\n"
                + "Stik kanan            Lompat halaman\n"
                + "L1 / R1               Ganti kategori\n"
                + "L2 / R2               Urutkan / Cari\n"
                + "L3                    Daftar kategori\n"
                + "R3                    Game acak\n"
                + "SELECT                Rak / Kisi\n"
                + "START                 Pengaturan\n"
                + "A                     Main / Pilih\n"
                + "B                     Kembali / Tutup\n"
                + "X                     Favorit\n"
                + "Y                     Detail game");

        // Scraper
        p("sc_auto", "Auto-fetch missing info & covers", "Unduh otomatis info & cover");
        p("sc_sources", "Metadata sources", "Sumber metadata");
        p("sc_sources_desc", "Wikipedia + Libretro Thumbnails + GameTDB + optional SteamGridDB", "Wikipedia + Libretro Thumbnails + GameTDB + opsional SteamGridDB");
        p("sc_sgdb_key", "SteamGridDB API key", "API key SteamGridDB");
        p("sc_sgdb_hint", "Paste SteamGridDB key (empty to disable)", "Tempel API key SteamGridDB (kosong untuk nonaktif)");
        p("sc_sgdb_saved", "SteamGridDB key saved", "API key SteamGridDB disimpan");
        p("sc_batch_missing", "Download missing covers only", "Unduh cover yang belum ada");
        p("sc_batch_all", "Refresh all covers & metadata", "Segarkan semua cover & info");
        p("sc_batch_running", "Fetching covers ", "Mengunduh cover ");
        p("sc_batch_done", "Fetch complete · updated ", "Selesai · diperbarui ");
        p("sc_batch_none", "Every game already has a cover", "Semua game sudah memiliki cover");
        p("sc_batch_cancel", "Stop batch download", "Hentikan unduhan massal");
        p("sc_rate_limit", "Rate-limited by server, backing off…", "Dibatasi server, menunggu sebentar…");

        // Details dialog / menu
        p("d_play", "Play game", "Mainkan game");
        p("d_edit_title", "Edit title", "Ubah judul");
        p("d_edit_desc", "Edit description", "Ubah deskripsi");
        p("d_change_system", "Change system", "Ubah sistem");
        p("d_emulator", "Emulator for this game", "Emulator game ini");
        p("d_sys_emulator", "Default emulator for ", "Emulator default ");
        p("d_fetch_online", "Fetch cover & info online", "Unduh cover & info online");
        p("d_wiki_query", "Search / Wikipedia title", "Ubah kata kunci / artikel Wikipedia");
        p("d_local_cover", "Choose local cover image", "Pilih cover lokal");
        p("d_reset_cover", "Reset cover to default", "Reset cover ke bawaan");
        p("d_framing", "Cover framing for this game", "Bingkai cover game ini");
        p("d_collection", "Manage collections", "Atur koleksi");
        p("d_peanuts", "Peanuts Native options", "Opsi Peanuts Native");
        p("d_peanut_id", "Peanuts Title ID (16 hex)", "Title ID Peanuts (16 heksadesimal)");
        p("d_peanut_mode", "Launch mode", "Mode peluncuran");
        p("d_peanut_auto", "Open .nup in Peanuts", "Buka .nup di Peanuts");
        p("d_peanut_app", "Open app only", "Buka aplikasi saja");
        p("d_reset_stats", "Reset play stats", "Reset statistik main");
        p("d_hide", "Hide from library", "Sembunyikan dari koleksi");
        p("d_unhide", "Unhide game", "Tampilkan kembali");
        p("d_open_emu_only", "Open emulator only", "Buka emulator saja");
        p("d_send_rom", "Launch ROM directly", "Kirim ROM langsung");
        p("d_custom_activity", "Custom Android Activity", "Activity Android khusus");
        p("d_activity_hint", "Activity class name · blank for auto", "Nama kelas Activity · kosong untuk otomatis");
        p("d_cover_saved", "Cover updated", "Cover diperbarui");
        p("d_cover_failed", "Could not read image", "Gambar tidak bisa dibaca");
        p("d_launch_failed", "Unable to launch directly", "Tidak bisa membuka langsung");
        p("d_nup_missing", "NUP file not available", "Berkas NUP tidak tersedia");

        // Backup & Restore
        p("b_export", "Export backup to /sdcard/Orbit/backup", "Ekspor cadangan ke /sdcard/Orbit/backup");
        p("b_import", "Restore backup from /sdcard/Orbit/backup", "Pulihkan dari /sdcard/Orbit/backup");
        p("b_export_ok", "Backup exported · ", "Cadangan disimpan · ");
        p("b_export_fail", "Backup export failed", "Gagal mengekspor cadangan");
        p("b_import_ok", "Backup restored · ", "Cadangan dipulihkan · ");
        p("b_import_fail", "No valid backup found", "Cadangan tidak ditemukan / tidak valid");
        p("b_covers_suffix", " covers", " cover");

        // Focus (Odin 2)
        p("f_status_prefix", "Status: ", "Status: ");
        p("f_connected", "Companion connected", "Pendamping terhubung");
        p("f_waiting", "Waiting for ADB companion", "Menunggu pendamping ADB");
        p("f_missing_count", "Missing from list: ", "Belum masuk daftar: ");
        p("f_all_covered", "All installed games included", "Semua game terinstal sudah terdaftar");
        p("f_apply_direct", "Sync directly on device", "Sinkronkan langsung di perangkat");
        p("f_apply_ok", "EXCLUDE_KEY_FOCUS_LIST updated", "EXCLUDE_KEY_FOCUS_LIST diperbarui");
        p("f_apply_need_perm", "Grant Modify System Settings permission first", "Izinkan Ubah Pengaturan Sistem terlebih dahulu");
        p("f_export_script", "Export Orbit-Focus.ps1 to /sdcard/Orbit/", "Ekspor Orbit-Focus.ps1 ke /sdcard/Orbit/");
        p("f_script_saved", "Script saved to /sdcard/Orbit/Orbit-Focus.ps1", "Skrip disimpan di /sdcard/Orbit/Orbit-Focus.ps1");
        p("f_toggle_auto", "Auto-sync request", "Permintaan sinkron otomatis");
        p("f_view_missing", "View missing packages", "Lihat paket yang belum terdaftar");
        p("f_not_supported", "EXCLUDE_KEY_FOCUS_LIST not found on this device", "Fitur Exclude key focus tidak ditemukan di perangkat ini");

        // Folders / Systems
        p("folder_none", "No extra folders added", "Belum ada folder tambahan");
        p("folder_use", "✓ Use this folder", "✓ Gunakan folder ini");
        p("folder_remove", "Remove extra folder", "Lepas folder tambahan");
        p("folder_added", "Folder added", "Folder ditambahkan");
        p("sys_search", "Search systems", "Cari sistem");
        p("sys_name_hint", "System / device name", "Nama sistem / perangkat");
        p("sys_ext_hint", "ROM extensions separated by space", "Ekstensi ROM tanpa titik, pisahkan spasi");
        p("sys_saved", "System saved. Rescan to apply.", "Sistem tersimpan. Pindai ulang untuk menerapkan.");

        // Duplicates / Hidden
        p("dup_none", "No duplicate entries detected", "Tidak ada entri duplikat terdeteksi");
        p("dup_header", "Duplicate candidates", "Kandidat duplikat");
        p("dup_tap_hide", "Tap an entry to hide or open details", "Ketuk entri untuk menyembunyikan atau melihat detail");
        p("hidden_none", "No hidden items", "Tidak ada item tersembunyi");
        p("hidden_unhide_all", "Unhide all items", "Tampilkan semua item");

        // Launcher mode
        p("launcher_desc", "Open Android Home app chooser to set Orbit as default launcher.", "Buka pemilih layar utama Android untuk menjadikan Orbit launcher default.");

        // About
        p("about_body",
                "Orbit 2.0 — Personal Handheld Frontend for Odin 2\n\n"
                + "Metadata sources:\n"
                + "• Wikipedia REST API (CC BY-SA summaries)\n"
                + "• Libretro Thumbnails (public box art archive)\n"
                + "• GameTDB (console cover database)\n"
                + "• SteamGridDB (optional, user API key)\n\n"
                + "ROMs and save files are never uploaded.\n"
                + "Backups are stored locally at /sdcard/Orbit/backup/.",
                "Orbit 2.0 — Frontend Handheld Pribadi untuk Odin 2\n\n"
                + "Sumber metadata:\n"
                + "• Wikipedia REST API (ringkasan CC BY-SA)\n"
                + "• Libretro Thumbnails (arsip box art publik)\n"
                + "• GameTDB (basis data cover konsol)\n"
                + "• SteamGridDB (opsional, API key sendiri)\n\n"
                + "ROM dan save tidak pernah diunggah.\n"
                + "Cadangan disimpan lokal di /sdcard/Orbit/backup/.");

        // Language picker
        p("lang_en", "English (Default)", "English (Default)");
        p("lang_id", "Bahasa Indonesia", "Bahasa Indonesia");
        p("lang_ms", "Bahasa Melayu", "Bahasa Melayu");
        p("lang_es", "Español", "Español");
        p("lang_ja", "日本語", "日本語");
        p("lang_changed", "Language set to English", "Bahasa diubah ke Bahasa Indonesia");

        // v3.0.0 strings
        p("s_merge_dup", "Merge duplicates (Version picker)", "Gabung duplikat (Pilih versi)");
        p("s_games_only", "Games only in All tab", "Hanya game di tab Semua");
        p("s_hero_layout", "Hero layout", "Tata letak Hero");
        p("layout_classic", "Classic Shelf", "Rak Klasik");
        p("layout_cinematic", "Cinematic", "Sinematik");
        p("layout_compact", "Compact Split", "Ringkas");
        p("theme_light", "Daylight Light", "Terang");
        p("theme_hc", "High Contrast", "Kontras Tinggi");
        p("s_gpu_blur", "GPU backdrop blur", "Blur latar GPU");
        p("s_auto_backup", "Daily auto-backup", "Cadangan otomatis harian");
        p("s_backup_history", "Restore dated backup", "Pulihkan cadangan bertanggal");
        p("s_remap", "Remap controller buttons", "Ubah tombol gamepad");
        p("d_launch_args", "Custom launch arguments", "Argumen peluncuran kustom");
        p("d_launch_args_hint", "key=value pairs separated by ;", "pasangan key=value dipisah ;");
        p("d_choose_version", "Choose version to launch", "Pilih versi untuk dimainkan");
        p("s_web_qr", "Scan QR to open Web Manager", "Pindai QR untuk membuka Web Manager");

        // v3.1.0 Categorized Settings Hub & New Features
        p("cat_visual", "Display & Themes", "Tampilan & Tema");
        p("cat_visual_sub", "Layout, colors, text size, wallpaper", "Tata letak, warna, ukuran teks");
        p("cat_library", "Library & Collections", "Koleksi & Pustaka");
        p("cat_library_sub", "Scan, filters, tabs, systems, folders", "Pindai, filter, tab, sistem, folder");
        p("cat_audio", "Audio & Controls", "Audio & Kontrol");
        p("cat_audio_sub", "SFX, BGM, haptics, button remap", "SFX, BGM, getaran, tombol");
        p("cat_media", "Covers & Achievements", "Cover & Pencapaian");
        p("cat_media_sub", "Batch scrape, SteamGridDB, RetroAch", "Unduh cover, SteamGridDB, RA");
        p("cat_odin", "Odin 2 & System", "Odin 2 & Sistem");
        p("cat_odin_sub", "Setup wizard, Home lock, PIN, access", "Wizard, Home, PIN, izin file");
        p("cat_data", "Data, Profiles & Web", "Data, Profil & Web");
        p("cat_data_sub", "Insights, profiles, backup, Wi-Fi", "Statistik, profil, cadangan, Wi-Fi");
        p("cat_about", "Updates & About", "Pembaruan & Tentang");
        p("cat_about_sub", "OTA update, What's New, info", "Update OTA, fitur baru, info");

        p("s_setup_wizard", "Odin 2 Setup Wizard", "Wizard Pengaturan Odin 2");
        p("s_setup_apply", "Apply all fixes now", "Terapkan semua perbaikan");
        p("s_setup_export", "Export Odin2-Setup.ps1", "Ekspor Odin2-Setup.ps1");
        p("s_setup_ok", "All Odin 2 settings applied!", "Semua pengaturan Odin 2 diterapkan!");
        p("s_setup_adb_hint", "Exported /sdcard/Orbit/Odin2-Setup.ps1 for one-time ADB grant.", "Diekspor ke /sdcard/Orbit/Odin2-Setup.ps1 untuk izin ADB sekali saja.");
        p("s_profiles", "User profiles", "Profil pemain");
        p("s_profile_new", "+ New profile", "+ Profil baru");
        p("s_profile_switched", "Active profile: ", "Profil aktif: ");
        p("s_custom_themes", "Load JSON theme", "Muat tema JSON");
        p("s_sync_dir", "Cloud / Syncthing folder", "Folder sinkronisasi / Cloud");
        p("s_sync_dir_hint", "Path e.g. /sdcard/Syncthing/Orbit", "Path mis. /sdcard/Syncthing/Orbit");
        p("s_whats_new", "What's new in v3.1.0", "Yang baru di v3.1.0");
        p("d_backup_save", "Backup game save", "Cadangkan save game");
        p("d_save_ok", "Save backed up · ", "Save dicadangkan · ");
        p("d_save_none", "No save folder detected", "Folder save tidak ditemukan");
        p("d_media_open", "Screenshots gallery", "Galeri screenshot");
        p("d_media_none_short", "No screenshots in /sdcard/Orbit/media/", "Belum ada screenshot di /sdcard/Orbit/media/");
        p("whats_new_body",
                "Orbit v3.1.0 Highlights:\n\n"
                + "• Cleaner 7-category Settings Hub with larger, easier-to-read text\n"
                + "• Full Cinematic & Compact Split Hero layouts\n"
                + "• Live .mp4 Hero video preview + Screenshot gallery\n"
                + "• GPU RenderEffect blur (Android 12+)\n"
                + "• Odin 2 One-Tap Setup Wizard & 1-Tap Save Backup\n"
                + "• Hardware telemetry (Battery °C / Watts / CPU) in Insights\n"
                + "• Multi-Profile support & custom JSON theme loader\n"
                + "• Animated R3 game roulette + NEW badge",
                "Pembaruan Orbit v3.1.0:\n\n"
                + "• Menu Pengaturan baru 7 kategori yang rapi & teks lebih besar\n"
                + "• Layout Hero Sinematik & Compact Split penuh\n"
                + "• Preview video .mp4 di latar Hero + Galeri screenshot\n"
                + "• Blur latar GPU RenderEffect (Android 12+)\n"
                + "• Wizard Pengaturan Odin 2 & 1-Tap Cadangan Save\n"
                + "• Telemetri suhu baterai/watt/CPU di Statistik\n"
                + "• Multi-Profil pemain & pemuat tema JSON kustom\n"
                + "• Animasi roulette game acak (R3) + badge NEW");

        ms("tab_all", "Semua"); ms("tab_fav", "Kegemaran"); ms("tab_recent", "Terkini"); ms("tab_continue", "Sambung");
        ms("play", "Main"); ms("favorite", "Kegemaran"); ms("details", "Butiran"); ms("settings", "Tetapan");
        ms("grid", "Grid"); ms("shelf", "Rak"); ms("back", "Kembali"); ms("select", "Pilih");
        ms("sort", "Susun"); ms("search", "Cari"); ms("s_language", "Bahasa"); ms("s_appearance", "Paparan & susun atur");
        ms("s_controls", "Kawalan & bunyi"); ms("s_backup", "Sandaran & pulih"); ms("s_ota", "Semak kemas kini (OTA)");
        ms("lang_changed", "Bahasa ditukar ke Bahasa Melayu");

        es("tab_all", "Todos"); es("tab_fav", "Favoritos"); es("tab_recent", "Recientes"); es("tab_continue", "Continuar");
        es("play", "Jugar"); es("favorite", "Favorito"); es("details", "Detalles"); es("settings", "Ajustes");
        es("grid", "Cuadrícula"); es("shelf", "Estante"); es("back", "Atrás"); es("select", "Elegir");
        es("sort", "Ordenar"); es("search", "Buscar"); es("s_language", "Idioma"); es("s_appearance", "Apariencia y diseño");
        es("s_controls", "Controles y audio"); es("s_backup", "Copia de seguridad"); es("s_ota", "Buscar actualizaciones (OTA)");
        es("lang_changed", "Idioma cambiado a Español");

        ja("tab_all", "すべて"); ja("tab_fav", "お気に入り"); ja("tab_recent", "最近"); ja("tab_continue", "つづき");
        ja("play", "プレイ"); ja("favorite", "お気に入り"); ja("details", "詳細"); ja("settings", "設定");
        ja("grid", "グリッド"); ja("shelf", "シェルフ"); ja("back", "戻る"); ja("select", "決定");
        ja("sort", "並び替え"); ja("search", "検索"); ja("s_language", "言語"); ja("s_appearance", "外観とレイアウト");
        ja("s_controls", "操作とサウンド"); ja("s_backup", "バックアップと復元"); ja("s_ota", "アップデート確認 (OTA)");
        ja("lang_changed", "言語を日本語に変更しました");
    }

    private static void ms(String k, String v) { MS.put(k, v); }
    private static void es(String k, String v) { ES.put(k, v); }
    private static void ja(String k, String v) { JA.put(k, v); }

    public static String normalizeLang(String code) {
        if (LANG_ID.equals(code) || LANG_MS.equals(code) || LANG_ES.equals(code) || LANG_JA.equals(code)) return code;
        return LANG_EN;
    }

    private static void p(String key, String en, String id) {
        EN.put(key, en);
        ID.put(key, id);
    }

    public static void setLanguage(String code) {
        lang = normalizeLang(code);
    }

    public static String getLanguage() {
        return lang;
    }

    public static boolean isIndonesian() {
        return LANG_ID.equals(lang);
    }

    public static String t(String key) {
        Map<String, String> m = LANG_ID.equals(lang) ? ID
                : (LANG_MS.equals(lang) ? MS : (LANG_ES.equals(lang) ? ES : (LANG_JA.equals(lang) ? JA : EN)));
        String v = m.get(key);
        if (v != null) return v;
        v = EN.get(key);
        return v != null ? v : key;
    }

    public static String tabLabel(String tabKey) {
        if ("__ALL__".equals(tabKey)) return t("tab_all");
        if ("__FAV__".equals(tabKey)) return t("tab_fav");
        if ("__RECENT__".equals(tabKey)) return t("tab_recent");
        if ("__CONTINUE__".equals(tabKey)) return t("tab_continue");
        if ("__UNPLAYED__".equals(tabKey)) return t("tab_unplayed");
        if ("__NOCOVER__".equals(tabKey)) return t("tab_missing_cover");
        if ("__UNKNOWN__".equals(tabKey)) return t("tab_unknown");
        if (tabKey.startsWith("col:")) return tabKey.substring(4);
        return tabKey;
    }

    public static String formatDuration(long ms) {
        if (ms <= 0) return "";
        long mins = ms / 60000L;
        if (mins < 1) return "<1m";
        if (mins < 60) return mins + "m";
        long hrs = mins / 60;
        long rem = mins % 60;
        return rem == 0 ? (hrs + "h") : (hrs + "h " + rem + "m");
    }
}
