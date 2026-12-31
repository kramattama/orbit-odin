package id.orbit.odin;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Zero-asset, ultra-low-latency synthesized console UI sound engine (44.1 kHz PCM).
 * Generates warm, non-fatiguing Switch/PS5-inspired chimes, clicks, swooshes,
 * and harmonic launch chords directly into memory buffers (~100 KB RAM total).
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
    private static final float[] VOL_GAIN = { 0.28f, 0.55f, 0.85f }; // Low, Medium, High

    private final Prefs prefs;
    private final short[][] bank = new short[10][];
    private final ExecutorService audioPool = Executors.newSingleThreadExecutor();
    private final AudioAttributes attrs;
    private final AudioFormat format;
    private long lastNavMs = 0L;
    private boolean flipNav = false;

    public Sfx(Prefs prefs) {
        this.prefs = prefs;
        this.attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        this.format = new AudioFormat.Builder()
                .setSampleRate(SAMPLE_RATE)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build();

        // Synthesize crisp warm waveforms off the UI thread
        audioPool.submit(this::buildBank);
    }

    private void buildBank() {
        // Subtle glassy wood-tick navigation pair (slightly detuned for organic scrolling)
        bank[NAV] = synthPluck(520f, 380f, 0.042f, 0.52f);
        bank[NAV_ALT] = synthPluck(560f, 410f, 0.042f, 0.50f);

        // Airy rising dual-tone tab switch
        bank[TAB] = synthChord(new float[]{440f, 660f}, new float[]{540f, 810f}, 0.085f, 0.36f, 0.08f);

        // Warm ascending confirmation chime
        bank[SELECT] = synthArp(new float[]{587.33f, 880.0f}, 0.036f, 0.09f, 0.42f);

        // Soft descending gentle pop (Back / Close)
        bank[BACK] = synthPluck(420f, 220f, 0.075f, 0.45f);

        // Sparkling favorite ON arpeggio (D5 -> F#5 -> A5 -> D6)
        bank[FAV_ON] = synthArp(new float[]{587.33f, 739.99f, 880.0f, 1174.66f}, 0.038f, 0.14f, 0.34f);

        // Muted soft single tone for unfavorite
        bank[FAV_OFF] = synthPluck(490f, 310f, 0.068f, 0.34f);

        // Tactile crisp UI switch (Shelf/Grid, toggles)
        bank[TOGGLE] = synthClickSweep(720f, 460f, 0.048f, 0.42f);

        // Smooth panel open swoosh + chime
        bank[PANEL_OPEN] = synthChord(new float[]{330f, 495f}, new float[]{392f, 587f}, 0.11f, 0.30f, 0.18f);

        // Rich warm launch chord (F# major-ish shimmering fifth + subtle sub-bass)
        bank[LAUNCH] = synthLaunchChord();
    }

    public void play(int id) {
        if (!prefs.isSfx()) return;
        if (id < 0 || id >= bank.length) return;

        // Avoid audio pile-up on super fast stick holds
        int actual = id;
        if (id == NAV) {
            long now = System.currentTimeMillis();
            if (now - lastNavMs < 36L) return;
            lastNavMs = now;
            actual = flipNav ? NAV_ALT : NAV;
            flipNav = !flipNav;
        }

        final int soundId = actual;
        final float gain = VOL_GAIN[Math.max(0, Math.min(2, prefs.getSfxVolume()))];
        audioPool.submit(() -> {
            short[] pcm = bank[soundId];
            if (pcm == null) return;
            try {
                int byteLen = pcm.length * 2;
                AudioTrack track = new AudioTrack.Builder()
                        .setAudioAttributes(attrs)
                        .setAudioFormat(format)
                        .setBufferSizeInBytes(Math.max(byteLen, AudioTrack.getMinBufferSize(
                                SAMPLE_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)))
                        .setTransferMode(AudioTrack.MODE_STATIC)
                        .build();
                track.setVolume(gain);
                track.write(pcm, 0, pcm.length);
                track.play();
                // Wait briefly for static clip to finish before releasing safely
                long ms = Math.max(20L, (pcm.length * 1000L) / SAMPLE_RATE + 25L);
                Thread.sleep(ms);
                track.stop();
                track.release();
            } catch (Exception ignored) {}
        });
    }

    public void shutdown() {
        audioPool.shutdownNow();
    }

    private static short[] synthPluck(float fStart, float fEnd, float sec, float amp) {
        int n = Math.round(SAMPLE_RATE * sec);
        short[] out = new short[n];
        double phase = 0.0;
        for (int i = 0; i < n; i++) {
            float t = (float) i / n;
            float env = (float) (Math.min(1f, t / 0.06f) * Math.exp(-t * 5.8f));
            float freq = fStart + (fEnd - fStart) * t;
            phase += 2.0 * Math.PI * freq / SAMPLE_RATE;
            double s = Math.sin(phase) * 0.8 + Math.sin(phase * 2.0) * 0.2;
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
            float env = (float) (Math.min(1f, t / 0.04f) * Math.exp(-t * 7.2f));
            float freq = fStart + (fEnd - fStart) * (t * t);
            phase += 2.0 * Math.PI * freq / SAMPLE_RATE;
            double s = Math.sin(phase) + Math.sin(phase * 2.5) * 0.18;
            out[i] = clamp(s * env * amp * 0.85);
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
            float env = (float) (Math.min(1f, t / 0.14f) * Math.pow(1f - t, 1.8));
            double sum = 0.0;
            for (int k = 0; k < fStart.length; k++) {
                float freq = fStart[k] + (fEnd[k] - fStart[k]) * t;
                ph[k] += 2.0 * Math.PI * freq / SAMPLE_RATE;
                sum += Math.sin(ph[k]) / fStart.length;
            }
            // Tiny airy breath layer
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
                float env = (float) (Math.min(1f, t / 0.05f) * Math.exp(-t * 4.8f));
                ph += 2.0 * Math.PI * freq / SAMPLE_RATE;
                buf[start + i] += (Math.sin(ph) * 0.85 + Math.sin(ph * 2.0) * 0.15) * env * amp;
            }
        }
        for (int i = 0; i < totalN; i++) out[i] = clamp(buf[i]);
        return out;
    }

    private static short[] synthLaunchChord() {
        float sec = 0.30f;
        int n = Math.round(SAMPLE_RATE * sec);
        short[] out = new short[n];
        float[] freqs = { 146.83f, 293.66f, 440.0f, 587.33f, 739.99f };
        double[] ph = new double[freqs.length];
        for (int i = 0; i < n; i++) {
            float t = (float) i / n;
            float env = (float) (Math.min(1f, t / 0.09f) * Math.exp(-t * 4.2f));
            double sum = 0.0;
            for (int k = 0; k < freqs.length; k++) {
                float f = freqs[k] * (1f + 0.012f * t);
                ph[k] += 2.0 * Math.PI * f / SAMPLE_RATE;
                double w = (k == 0) ? 0.30 : (k <= 2 ? 0.22 : 0.14);
                sum += Math.sin(ph[k]) * w;
            }
            out[i] = clamp(sum * env * 0.65);
        }
        return out;
    }

    private static short clamp(double v) {
        int s = (int) Math.round(Math.max(-1.0, Math.min(1.0, v)) * 32767.0);
        return (short) s;
    }
}
