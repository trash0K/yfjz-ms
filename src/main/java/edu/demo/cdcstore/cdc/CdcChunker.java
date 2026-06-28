package edu.demo.cdcstore.cdc;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

public final class CdcChunker {
    public static final int MIN_CHUNK = 8 * 1024;
    public static final int AVG_CHUNK = 64 * 1024;
    public static final int MAX_CHUNK = 256 * 1024;
    private static final int WINDOW = 48;
    private static final long BASE = 257L;
    private static final long MASK = AVG_CHUNK - 1L;

    private final byte[] window = new byte[WINDOW];
    private int windowPos;
    private int windowSize;
    private long hash;
    private final long basePow;

    public CdcChunker() {
        long pow = 1;
        for (int i = 0; i < WINDOW - 1; i++) {
            pow *= BASE;
        }
        this.basePow = pow;
    }

    public byte[] nextChunk(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(AVG_CHUNK);
        int value;
        while ((value = in.read()) != -1) {
            int b = value & 0xff;
            out.write(b);
            roll(b);
            int size = out.size();
            if (size >= MIN_CHUNK && (((hash & MASK) == 0) || size >= MAX_CHUNK)) {
                return out.toByteArray();
            }
        }
        return out.size() == 0 ? null : out.toByteArray();
    }

    private void roll(int b) {
        if (windowSize < WINDOW) {
            window[windowPos] = (byte) b;
            windowPos = (windowPos + 1) % WINDOW;
            windowSize++;
            hash = hash * BASE + b;
            return;
        }
        int old = window[windowPos] & 0xff;
        window[windowPos] = (byte) b;
        windowPos = (windowPos + 1) % WINDOW;
        hash = (hash - old * basePow) * BASE + b;
    }
}
