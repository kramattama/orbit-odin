package id.orbit.odin;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.SoundPool;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Ultra-low-latency polyphonic console UI sound engine using SoundPool + USAGE_GAME.
 * Routes through STREAM_MUSIC (not muted STREAM_SYSTEM) so sounds are always audible
 * on handhelds like Odin 2 even when system/ring volume is muted.
 */
public final class Sfx {
    public static final int NAV = 0;
    public static final int NAV_ALT = 1;
    public static final int TAB = 2;
    public static final int SELECT = 3;
    public static final int BACK = 4;
    public static final int FAV_ON = 5;
    public static final int FAV_OFF = 6;
    public static final int TOGGLE = 7;
    public static final int LAUNCH = 8;
    public static final int PANEL_OPEN = 9;

    private static final int SAMPLE_RATE = 44100;
    private static final float[] VOL_GAIN = { 0.45f, 0.78f, 1.0f }; // Soft, Medium, Loud

    private final Prefs prefs;
    private final SoundPool pool;
    private final int[] soundIds = new int[10];
    private final boolean[] loaded = new boolean[10];
    private long lastNavMs = 0L;
    private boolean flipNav = false;

    public Sfx(Context ctx, Prefs prefs) {
        this.prefs = prefs;
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        this.pool = new SoundPool.Builder()
                .setMaxStreams(6)
                .setAudioAttributes(attrs)
                .build();
        this.pool.setOnLoadCompleteListener((sp, sampleId, status) -> {
            if (status == 0) {
                for (int i = 0; i < soundIds.length; i++) {
                    if (soundIds[i] == sampleId) loaded[i] = true;
                }
            }
        });

        File dir = new File(ctx.getCacheDir(), "sfx_v2");
        boolean fresh = !dir.exists();
        if (fresh) dir.mkdirs();

        new Thread(() -> {
            try {
                writeAndLoad(dir, NAV, "nav.wav", fresh, () -> synthPluck(620f, 430f, 0.048f, 0.78f));
                writeAndLoad(dir, NAV_ALT, "nav_alt.wav", fresh, () -> synthPluck(670f, 470f, 0.048f, 0.75f));
                writeAndLoad(dir, TAB, "tab.wav", fresh, () -> synthChord(new float[]{466.16f, 698.46f}, new float[]{587.33f, 880f}, 0.095f, 0.62f, 0.08f));
                writeAndLoad(dir, SELECT, "select.wav", fresh, () -> synthArp(new float[]{587.33f, 880.0f}, 0.036f, 0.11f, 0.68f));
                writeAndLoad(dir, BACK, "back.wav", fresh, () -> synthPluck(460f, 240f, 0.085f, 0.70f));
                writeAndLoad(dir, FAV_ON, "fav_on.wav", fresh, () -> synthArp(new float[]{587.33f, 739.99f, 880.0f, 1174.66f}, 0.038f, 0.16f, 0.56f));
                writeAndLoad(dir, FAV_OFF, "fav_off.wav", fresh, () -> synthPluck(520f, 330f, 0.075f, 0.58f));
                writeAndLoad(dir, TOGGLE, "toggle.wav", fresh, () -> synthClickSweep(800f, 480f, 0.055f, 0.68f));
                writeAndLoad(dir, PANEL_OPEN, "panel.wav", fresh, () -> synthChord(new float[]{349.23f, 523.25f}, new float[]{440f, 659.25f}, 0.12f, 0.54f, 0.14f));
                writeAndLoad(dir, LAUNCH, "launch.wav", fresh, Sfx::synthLaunchChord);
            } catch (Exception ignored) {}
        }, "orbit-sfx-init").start();
    }

    private interface Gen { short[] make(); }

    private void writeAndLoad(File dir, int slot, String filename, boolean fresh, Gen gen) {
        try {
            File f = new File(dir, filename);
            if (fresh || !f.exists() || f.length() < 100) {
                writeWav(f, gen.make());
            }
            soundIds[slot] = pool.load(f.getAbsolutePath(), 1);
        } catch (Exception ignored) {}
    }

    public void play(int id) {
        if (!prefs.isSfx()) return;
        if (id < 0 || id >= soundIds.length) return;

        int actual = id;
        if (id == NAV) {
            long now = System.currentTimeMillis();
            if (now - lastNavMs < 38L) return;
            lastNavMs = now;
            actual = flipNav ? NAV_ALT : NAV;
            flipNav = !flipNav;
        }

        if (!loaded[actual] || soundIds[actual] == 0) return;
        float vol = VOL_GAIN[Math.max(0, Math.min(2, prefs.getSfxVolume()))];
        try {
            pool.play(soundIds[actual], vol, vol, 1, 0, 1.0f);
        } catch (Exception ignored) {}
    }

    public void shutdown() {
        try { pool.release(); } catch (Exception ignored) {}
    }

    private static void writeWav(File file, short[] pcm) throws Exception {
        int dataSize = pcm.length * 2;
        ByteBuffer hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        hdr.put("RIFF".getBytes("US-ASCII"));
        hdr.putInt(36 + dataSize);
        hdr.put("WAVE".getBytes("US-ASCII"));
        hdr.put("fmt ".getBytes("US-ASCII"));
        hdr.putInt(16);
        hdr.putShort((short) 1); // PCM
        hdr.putShort((short) 1); // Mono
        hdr.putInt(SAMPLE_RATE);
        hdr.putInt(SAMPLE_RATE * 2);
        hdr.putShort((short) 2);
        hdr.putShort((short) 16);
        hdr.put("data".getBytes("US-ASCII"));
        hdr.putInt(dataSize);

        ByteBuffer body = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN);
        for (short s : pcm) body.putShort(s);

        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write(hdr.array());
            fos.write(body.array());
        }
    }

    private static short[] synthPluck(float fStart, float fEnd, float sec, float amp) {
        int n = Math.round(SAMPLE_RATE * sec);
        short[] out = new short[n];
        double phase = 0.0;
        for (int i = 0; i < n; i++) {
            float t = (float) i / n;
            float env = (float) (Math.min(1f, t / 0.05f) * Math.exp(-t * 5.2f));
            float freq = fStart + (fEnd - fStart) * t;
            phase += 2.0 * Math.PI * freq / SAMPLE_RATE;
            double s = Math.sin(phase) * 0.78 + Math.sin(phase * 2.0) * 0.22;
            out[i] = clamp(s * env * amp);
        }
        return out;
    }

    private static short[] synthClickSweep(float fStart, float fEnd, float sec, float amp) {
        int n = Math.round(SAMPLE_RATE * sec);
        short[] out = new short[n];
        double phase = 0.0;
        for (int i = 0; i < n; i++) {
            float t = (float) i / n;
            float env = (float) (Math.min(1f, t / 0.04f) * Math.exp(-t * 6.5f));
            float freq = fStart + (fEnd - fStart) * (t * t);
            phase += 2.0 * Math.PI * freq / SAMPLE_RATE;
            double s = Math.sin(phase) * 0.8 + Math.sin(phase * 2.5) * 0.2;
            out[i] = clamp(s * env * amp);
        }
        return out;
    }

    private static short[] synthChord(float[] fStart, float[] fEnd, float sec, float amp, float noiseAmt) {
        int n = Math.round(SAMPLE_RATE * sec);
        short[] out = new short[n];
        double[] ph = new double[fStart.length];
        long seed = 1337L;
        for (int i = 0; i < n; i++) {
            float t = (float) i / n;
            float env = (float) (Math.min(1f, t / 0.12f) * Math.pow(1f - t, 1.6));
            double sum = 0.0;
            for (int k = 0; k < fStart.length; k++) {
                float freq = fStart[k] + (fEnd[k] - fStart[k]) * t;
                ph[k] += 2.0 * Math.PI * freq / SAMPLE_RATE;
                sum += Math.sin(ph[k]) / fStart.length;
            }
            seed = seed * 1103515245L + 12345L;
            double noise = (((seed >> 16) & 0x7FFF) / 16384.0 - 1.0) * noiseAmt * (1f - t);
            out[i] = clamp((sum + noise) * env * amp);
        }
        return out;
    }

    private static short[] synthArp(float[] notes, float stepSec, float tailSec, float amp) {
        int totalN = Math.round(SAMPLE_RATE * ((notes.length - 1) * stepSec + tailSec));
        short[] out = new short[totalN];
        double[] buf = new double[totalN];
        for (int k = 0; k < notes.length; k++) {
            int start = Math.round(k * stepSec * SAMPLE_RATE);
            int len = Math.round(tailSec * SAMPLE_RATE);
            double freq = notes[k];
            double ph = 0.0;
            for (int i = 0; i < len && (start + i) < totalN; i++) {
                float t = (float) i / len;
                float env = (float) (Math.min(1f, t / 0.04f) * Math.exp(-t * 4.5f));
                ph += 2.0 * Math.PI * freq / SAMPLE_RATE;
                buf[start + i] += (Math.sin(ph) * 0.82 + Math.sin(ph * 2.0) * 0.18) * env * amp;
            }
        }
        for (int i = 0; i < totalN; i++) out[i] = clamp(buf[i]);
        return out;
    }

    private static short[] synthLaunchChord() {
        float sec = 0.34f;
        int n = Math.round(SAMPLE_RATE * sec);
        short[] out = new short[n];
        float[] freqs = { 146.83f, 293.66f, 440.0f, 587.33f, 739.99f };
        double[] ph = new double[freqs.length];
        for (int i = 0; i < n; i++) {
            float t = (float) i / n;
            float env = (float) (Math.min(1f, t / 0.08f) * Math.exp(-t * 3.8f));
            double sum = 0.0;
            for (int k = 0; k < freqs.length; k++) {
                float f = freqs[k] * (1f + 0.012f * t);
                ph[k] += 2.0 * Math.PI * f / SAMPLE_RATE;
                double w = (k == 0) ? 0.30 : (k <= 2 ? 0.22 : 0.14);
                sum += Math.sin(ph[k]) * w;
            }
            out[i] = clamp(sum * env * 0.82);
        }
        return out;
    }

    private static short clamp(double v) {
        int s = (int) Math.round(Math.max(-1.0, Math.min(1.0, v)) * 32767.0);
        return (short) s;
    }
}
