package id.orbit.odin;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Ambient menu Background Music (BGM) player.
 * Scans /sdcard/Orbit/bgm/ for .mp3, .ogg, .m4a, .flac, .wav files and plays them
 * with smooth fade-in on resume and fade-out when launching games or pausing.
 */
public final class BgmPlayer {
    private static final float[] VOL_MAP = { 0.16f, 0.34f, 0.58f };

    private final Prefs prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<File> tracks = new ArrayList<>();
    private MediaPlayer mp = null;
    private int idx = 0;
    private float curVol = 0f;
    private boolean fadingOut = false;

    private final Runnable fadeTick = new Runnable() {
        @Override public void run() {
            if (mp == null) return;
            float target = fadingOut ? 0f : targetVol();
            float step = fadingOut ? 0.06f : 0.035f;
            if (Math.abs(curVol - target) <= step) {
                curVol = target;
                applyVol(curVol);
                if (fadingOut) {
                    try { mp.pause(); } catch (Exception ignored) {}
                }
                return;
            }
            curVol += (target > curVol) ? step : -step;
            applyVol(curVol);
            ui.postDelayed(this, 45L);
        }
    };

    public BgmPlayer(Context ctx, Prefs prefs) {
        this.prefs = prefs;
        reloadTracks();
    }

    public static File bgmDir() {
        File d = new File(Environment.getExternalStorageDirectory(), "Orbit/bgm");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public int reloadTracks() {
        tracks.clear();
        File[] files = bgmDir().listFiles();
        if (files != null) {
            for (File f : files) {
                if (!f.isFile()) continue;
                String n = f.getName().toLowerCase(Locale.US);
                if (n.endsWith(".mp3") || n.endsWith(".ogg") || n.endsWith(".m4a")
                        || n.endsWith(".flac") || n.endsWith(".wav")) {
                    tracks.add(f);
                }
            }
        }
        Collections.shuffle(tracks);
        idx = 0;
        return tracks.size();
    }

    public int trackCount() { return tracks.size(); }

    public String currentTrackName() {
        if (tracks.isEmpty()) return "";
        return tracks.get(idx % tracks.size()).getName();
    }

    public void onResume() {
        if (!prefs.isBgmEnabled()) return;
        if (tracks.isEmpty()) reloadTracks();
        if (tracks.isEmpty()) return;
        fadingOut = false;
        ui.removeCallbacks(fadeTick);
        if (mp == null) {
            startCurrent();
        } else {
            try {
                if (!mp.isPlaying()) mp.start();
                ui.post(fadeTick);
            } catch (Exception e) {
                startCurrent();
            }
        }
    }

    public void onPause() {
        if (mp == null) return;
        fadingOut = true;
        ui.removeCallbacks(fadeTick);
        ui.post(fadeTick);
    }

    public void refreshVolume() {
        if (!prefs.isBgmEnabled()) {
            stop();
            return;
        }
        if (mp == null) onResume();
        else {
            fadingOut = false;
            ui.removeCallbacks(fadeTick);
            ui.post(fadeTick);
        }
    }

    public void nextTrack() {
        if (tracks.isEmpty()) return;
        idx = (idx + 1) % tracks.size();
        startCurrent();
    }

    private void startCurrent() {
        releasePlayer();
        if (tracks.isEmpty() || !prefs.isBgmEnabled()) return;
        try {
            File f = tracks.get(idx % tracks.size());
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build());
            mp.setDataSource(f.getAbsolutePath());
            mp.setLooping(tracks.size() == 1);
            mp.setOnPreparedListener(p -> {
                curVol = 0f;
                applyVol(0f);
                p.start();
                fadingOut = false;
                ui.removeCallbacks(fadeTick);
                ui.post(fadeTick);
            });
            mp.setOnCompletionListener(p -> {
                if (tracks.size() > 1) nextTrack();
            });
            mp.setOnErrorListener((p, w, e) -> {
                if (tracks.size() > 1) nextTrack();
                return true;
            });
            mp.prepareAsync();
        } catch (Exception ignored) {
            releasePlayer();
        }
    }

    private float targetVol() {
        return VOL_MAP[Math.max(0, Math.min(2, prefs.getBgmVolume()))];
    }

    private void applyVol(float v) {
        try {
            if (mp != null) mp.setVolume(v, v);
        } catch (Exception ignored) {}
    }

    public void stop() {
        ui.removeCallbacks(fadeTick);
        releasePlayer();
    }

    private void releasePlayer() {
        if (mp != null) {
            try { mp.stop(); } catch (Exception ignored) {}
            try { mp.release(); } catch (Exception ignored) {}
            mp = null;
        }
    }
}
