package edu.demo.cdcstore.gc;

import edu.demo.cdcstore.metadata.MetadataDb;
import edu.demo.cdcstore.model.GcResult;
import edu.demo.cdcstore.model.StoredChunk;
import edu.demo.cdcstore.storage.ObjectStore;

public final class GarbageCollector {
    private final MetadataDb db;
    private final ObjectStore objectStore;

    public GarbageCollector(MetadataDb db, ObjectStore objectStore) {
        this.db = db;
        this.objectStore = objectStore;
    }

    public GcResult collect() throws Exception {
        long removedBytes = 0;
        int removed = 0;
        for (StoredChunk chunk : db.unreferencedChunks()) {
            objectStore.delete(chunk.relativePath());
            db.deleteChunk(chunk.hash());
            removed++;
            removedBytes += chunk.size();
        }
        return new GcResult(removed, removedBytes);
    }
}
