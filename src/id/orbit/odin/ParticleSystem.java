package id.orbit.odin;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

/**
 * Zero-GC two-layer living background particle system for Orbit 3.0.
 * Combines drifting starlight specks with constellation links and soft bokeh orbs
 * that gently respond to scroll velocity.
 */
public final class ParticleSystem {
    private static final int COUNT = 34;
    private static final int STAR_LINK_COUNT = 12;

    private final float[] x = new float[COUNT];
    private final float[] y = new float[COUNT];
    private final float[] r = new float[COUNT];
    private final float[] vx = new float[COUNT];
    private final float[] vy = new float[COUNT];
    private final float[] a = new float[COUNT];
    private final boolean[] orb = new boolean[COUNT];

    public ParticleSystem() {
        for (int i = 0; i < COUNT; i++) {
            boolean isOrb = (i >= 20);
            orb[i] = isOrb;
            x[i] = (i * 0.6180339f + (isOrb ? 0.21f : 0f)) % 1f;
            y[i] = (i * 0.373f + 0.11f) % 1f;
            if (isOrb) {
                r[i] = 10f + (i % 5) * 6.5f;
                vx[i] = ((i % 2 == 0) ? 1f : -1f) * (0.008f + (i % 3) * 0.004f);
                vy[i] = -(0.014f + (i % 4) * 0.005f);
                a[i] = 0.045f + (i % 4) * 0.02f;
            } else {
                r[i] = 1.8f + (i % 4) * 1.15f;
                vx[i] = ((i % 2 == 0) ? 1f : -1f) * (0.005f + (i % 3) * 0.003f);
                vy[i] = -(0.009f + (i % 4) * 0.004f);
                a[i] = 0.16f + (i % 4) * 0.08f;
            }
        }
    }

    public void updateAndDraw(Canvas c, Paint p, int w, int h, float scale,
                              float dt, float timeSec, float scrollVel, int accent, boolean lightTheme) {
        float velBoost = Math.max(-0.22f, Math.min(0.22f, scrollVel * 0.05f));
        p.setStyle(Paint.Style.FILL);
        int coreColor = lightTheme ? 0xFF1A2233 : 0xFFFFFFFF;

        for (int i = 0; i < COUNT; i++) {
            x[i] = wrap01(x[i] + (vx[i] - velBoost * (orb[i] ? 1.4f : 0.7f)) * dt);
            y[i] = wrap01(y[i] + vy[i] * dt);
            float wave = 0.62f + 0.38f * (float) Math.sin(timeSec * (orb[i] ? 0.9f : 1.8f) + i * 1.37f);
            int col = orb[i] ? accent : mix(accent, coreColor, 0.45f);
            float px = x[i] * w;
            float py = y[i] * h;
            p.setColor(withAlpha(col, Math.round(255 * a[i] * wave * (lightTheme ? 0.65f : 1f))));
            c.drawCircle(px, py, r[i] * scale, p);
            if (orb[i]) {
                p.setColor(withAlpha(coreColor, Math.round(65 * a[i] * wave)));
                c.drawCircle(px, py, r[i] * 0.25f * scale, p);
            }
        }

        // Subtle constellation lines among first 12 starlight dots
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(1.2f * scale);
        float maxDist = 210f * scale;
        float maxD2 = maxDist * maxDist;
        for (int i = 0; i < STAR_LINK_COUNT; i++) {
            float x1 = x[i] * w, y1 = y[i] * h;
            for (int j = i + 1; j < STAR_LINK_COUNT; j++) {
                float dx = x1 - x[j] * w, dy = y1 - y[j] * h;
                float d2 = dx * dx + dy * dy;
                if (d2 < maxD2) {
                    float fade = 1f - (float) Math.sqrt(d2) / maxDist;
                    p.setColor(withAlpha(accent, Math.round(42 * fade)));
                    c.drawLine(x1, y1, x[j] * w, y[j] * h, p);
                }
            }
        }
        p.setStyle(Paint.Style.FILL);
    }

    private static float wrap01(float v) {
        v %= 1f;
        return v < 0f ? v + 1f : v;
    }

    private static int withAlpha(int c, int a) {
        return (Math.max(0, Math.min(255, a)) << 24) | (c & 0x00FFFFFF);
    }

    private static int mix(int c1, int c2, float f) {
        return Color.rgb(
                Math.round(Color.red(c1) * (1 - f) + Color.red(c2) * f),
                Math.round(Color.green(c1) * (1 - f) + Color.green(c2) * f),
                Math.round(Color.blue(c1) * (1 - f) + Color.blue(c2) * f));
    }
}
