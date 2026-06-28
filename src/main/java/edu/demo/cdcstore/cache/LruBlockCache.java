package edu.demo.cdcstore.cache;

import java.util.LinkedHashMap;
import java.util.Map;

public final class LruBlockCache {
    private final int capacity;
    private final Map<String, byte[]> blocks;

    public LruBlockCache(int capacity) {
        this.capacity = Math.max(0, capacity);
        this.blocks = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, byte[]> eldest) {
                return size() > LruBlockCache.this.capacity;
            }
        };
    }

    public synchronized byte[] get(String hash) {
        return blocks.get(hash);
    }

    public synchronized void put(String hash, byte[] data) {
        if (capacity > 0) {
            blocks.put(hash, data);
        }
    }
}
