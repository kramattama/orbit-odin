package id.orbit.odin;

import java.nio.charset.StandardCharsets;

/**
 * Compact pure-Java QR Code generator (Versions 1..4, Byte mode, ECC Level L)
 * for displaying scannable Wi-Fi Web Manager URLs directly on Odin 2.
 */
public final class QrCode {

    // ECC-L data codewords & EC codewords per version (1..4)
    private static final int[] DATA_BYTES = { 0, 19, 34, 55, 80 };
    private static final int[] EC_BYTES   = { 0, 7, 10, 15, 20 };
    private static final int[] ALIGN_POS  = { 0, 0, 18, 22, 26 };

    private static final int[] EXP = new int[512];
    private static final int[] LOG = new int[256];
    static {
        int v = 1;
        for (int i = 0; i < 255; i++) {
            EXP[i] = v;
            LOG[v] = i;
            v <<= 1;
            if ((v & 0x100) != 0) v ^= 0x11D;
        }
        for (int i = 255; i < 512; i++) EXP[i] = EXP[i - 255];
    }

    public static boolean[][] encode(String text) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        int ver = 1;
        while (ver <= 4 && data.length + 2 > DATA_BYTES[ver]) ver++;
        if (ver > 4) ver = 4;

        int maxData = DATA_BYTES[ver];
        int ecLen = EC_BYTES[ver];
        int size = 17 + 4 * ver;
        boolean[][] m = new boolean[size][size];
        boolean[][] fn = new boolean[size][size];

        // Build bitstream: Byte mode (0100) + len (8 bits) + data + terminator + pad bytes
        byte[] cw = new byte[maxData];
        int bitPos = 0;
        bitPos = appendBits(cw, bitPos, 0b0100, 4);
        int len = Math.min(data.length, maxData - 2);
        bitPos = appendBits(cw, bitPos, len, 8);
        for (int i = 0; i < len; i++) bitPos = appendBits(cw, bitPos, data[i] & 0xFF, 8);
        bitPos = appendBits(cw, bitPos, 0, Math.min(4, maxData * 8 - bitPos));
        while ((bitPos & 7) != 0) bitPos++;
        int padIdx = 0;
        while (bitPos < maxData * 8) {
            bitPos = appendBits(cw, bitPos, (padIdx++ % 2 == 0) ? 0xEC : 0x11, 8);
        }

        // Compute Reed-Solomon EC codewords
        byte[] ec = rsCompute(cw, ecLen);
        byte[] all = new byte[maxData + ecLen];
        System.arraycopy(cw, 0, all, 0, maxData);
        System.arraycopy(ec, 0, all, maxData, ecLen);

        // Draw function patterns
        placeFinder(m, fn, 0, 0);
        placeFinder(m, fn, size - 7, 0);
        placeFinder(m, fn, 0, size - 7);
        if (ver >= 2) placeAlign(m, fn, ALIGN_POS[ver], ALIGN_POS[ver]);
        for (int i = 8; i < size - 8; i++) {
            setFn(m, fn, i, 6, (i % 2) == 0);
            setFn(m, fn, 6, i, (i % 2) == 0);
        }
        setFn(m, fn, 8, size - 8, true); // dark module
        reserveFormat(fn, size);

        // Place data bits in zig-zag columns
        int byteIdx = 0, bitMask = 7;
        boolean up = true;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right--;
            for (int step = 0; step < size; step++) {
                int y = up ? (size - 1 - step) : step;
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    if (!fn[y][x]) {
                        boolean bit = false;
                        if (byteIdx < all.length) {
                            bit = ((all[byteIdx] >> bitMask) & 1) != 0;
                            bitMask--;
                            if (bitMask < 0) { bitMask = 7; byteIdx++; }
                        }
                        // Mask pattern 0: (x + y) % 2 == 0
                        m[y][x] = bit ^ (((x + y) & 1) == 0);
                    }
                }
            }
            up = !up;
        }

        // Write format info for ECC Level L (01) + Mask 0 (000) -> 0x77C4
        int fmt = 0x77C4;
        for (int i = 0; i < 15; i++) {
            boolean bit = ((fmt >> i) & 1) != 0;
            if (i < 6) m[8][i] = bit;
            else if (i < 8) m[8][i + 1] = bit;
            else m[8][size - 15 + i] = bit;

            if (i < 8) m[size - 1 - i][8] = bit;
            else if (i < 9) m[15 - i][8] = bit;
            else m[14 - i][8] = bit;
        }
        return m;
    }

    private static int appendBits(byte[] buf, int pos, int val, int len) {
        for (int i = len - 1; i >= 0; i--) {
            if (((val >> i) & 1) != 0) buf[pos >> 3] |= (byte) (1 << (7 - (pos & 7)));
            pos++;
        }
        return pos;
    }

    private static void setFn(boolean[][] m, boolean[][] fn, int x, int y, boolean dark) {
        m[y][x] = dark;
        fn[y][x] = true;
    }

    private static void placeFinder(boolean[][] m, boolean[][] fn, int ox, int oy) {
        int s = m.length;
        for (int dy = -1; dy <= 7; dy++) {
            for (int dx = -1; dx <= 7; dx++) {
                int x = ox + dx, y = oy + dy;
                if (x < 0 || y < 0 || x >= s || y >= s) continue;
                boolean inside = dx >= 0 && dx <= 6 && dy >= 0 && dy <= 6;
                boolean dark = inside && (dx == 0 || dx == 6 || dy == 0 || dy == 6
                        || (dx >= 2 && dx <= 4 && dy >= 2 && dy <= 4));
                setFn(m, fn, x, y, dark);
            }
        }
    }

    private static void placeAlign(boolean[][] m, boolean[][] fn, int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                boolean dark = Math.max(Math.abs(dx), Math.abs(dy)) != 1;
                setFn(m, fn, cx + dx, cy + dy, dark);
            }
        }
    }

    private static void reserveFormat(boolean[][] fn, int s) {
        for (int i = 0; i <= 8; i++) {
            if (i != 6) { fn[8][i] = true; fn[i][8] = true; }
        }
        for (int i = 0; i < 8; i++) fn[8][s - 1 - i] = true;
        for (int i = 0; i < 7; i++) fn[s - 1 - i][8] = true;
    }

    private static byte[] rsCompute(byte[] data, int ecLen) {
        int[] gen = { 1 };
        for (int i = 0; i < ecLen; i++) {
            int[] next = new int[gen.length + 1];
            int factor = EXP[i];
            for (int j = 0; j < gen.length; j++) {
                next[j] ^= gen[j];
                next[j + 1] ^= gfMul(gen[j], factor);
            }
            gen = next;
        }
        int[] res = new int[ecLen];
        for (byte b : data) {
            int factor = (b & 0xFF) ^ res[0];
            System.arraycopy(res, 1, res, 0, ecLen - 1);
            res[ecLen - 1] = 0;
            for (int j = 0; j < ecLen; j++) {
                res[j] ^= gfMul(gen[j + 1], factor);
            }
        }
        byte[] out = new byte[ecLen];
        for (int i = 0; i < ecLen; i++) out[i] = (byte) res[i];
        return out;
    }

    private static int gfMul(int a, int b) {
        if (a == 0 || b == 0) return 0;
        return EXP[LOG[a] + LOG[b]];
    }
}
