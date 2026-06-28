package edu.demo.cdcstore.engine;

import edu.demo.cdcstore.cache.LruBlockCache;
import edu.demo.cdcstore.cdc.CdcChunker;
import edu.demo.cdcstore.gc.GarbageCollector;
import edu.demo.cdcstore.metadata.MetadataDb;
import edu.demo.cdcstore.model.ChunkMeta;
import edu.demo.cdcstore.model.GcResult;
import edu.demo.cdcstore.model.GlobalStats;
import edu.demo.cdcstore.model.StatsResult;
import edu.demo.cdcstore.model.StoreResult;
import edu.demo.cdcstore.model.StoredChunk;
import edu.demo.cdcstore.storage.LocalBlockStore;
import edu.demo.cdcstore.storage.ObjectStore;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

public final class DedupStore implements AutoCloseable {
    private final Path repo;
    private final ObjectStore objectStore;
    private final MetadataDb db;
    private final LruBlockCache cache;

    private DedupStore(Path repo, MetadataDb db, int cacheBlocks) throws IOException {
        this.repo = repo;
        this.objectStore = new LocalBlockStore(repo);
        this.db = db;
        this.cache = new LruBlockCache(cacheBlocks);
    }

    public static DedupStore open(Path repo, int cacheBlocks) throws IOException, SQLException {
        Files.createDirectories(repo);
        return new DedupStore(repo, MetadataDb.open(repo.resolve("metadata.sqlite")), cacheBlocks);
    }

    public StoreResult store(Path input) throws Exception {
        long started = System.nanoTime();
        List<ChunkMeta> manifest = new ArrayList<>();
        long uploadedBytes = 0;
        int newChunks = 0;
        long fileBytes = 0;

        db.begin();
        try (InputStream in = new BufferedInputStream(Files.newInputStream(input), 1024 * 1024)) {
            CdcChunker chunker = new CdcChunker();
            byte[] chunk;
            while ((chunk = chunker.nextChunk(in)) != null) {
                String hash = sha256Hex(chunk);
                boolean existed = db.chunkExists(hash);
                if (!existed) {
                    objectStore.put(hash, chunk);
                    db.insertChunk(hash, chunk.length, objectStore.relativePath(hash));
                    uploadedBytes += chunk.length;
                    newChunks++;
                }
                manifest.add(new ChunkMeta(hash, chunk.length));
                fileBytes += chunk.length;
            }

            String root = rootHash(manifest);
            if (!db.rootExists(root)) {
                db.insertRoot(root, fileBytes, manifest.size(), Instant.now());
                for (int i = 0; i < manifest.size(); i++) {
                    ChunkMeta entry = manifest.get(i);
                    db.insertManifestChunk(root, i, entry.hash(), entry.size());
                    db.incrementRef(entry.hash());
                }
            }
            db.commit();
            db.recordStore(fileBytes, uploadedBytes, manifest.size(), elapsedSeconds(started));
            return new StoreResult(root, fileBytes, manifest.size(), newChunks, uploadedBytes);
        } catch (Exception e) {
            db.rollback();
            throw e;
        }
    }

    public void fetch(String rootHash, Path output) throws Exception {
        long started = System.nanoTime();
        List<ChunkMeta> manifest = db.loadManifest(rootHash);
        if (manifest.isEmpty() && !db.rootExists(rootHash)) {
            throw new IllegalArgumentException("unknown root hash: " + rootHash);
        }
        if (output.getParent() != null) {
            Files.createDirectories(output.getParent());
        }
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(output), 1024 * 1024)) {
            for (ChunkMeta chunk : manifest) {
                out.write(readBlock(chunk.hash()));
            }
        }
        db.recordFetch(manifest.stream().mapToLong(ChunkMeta::size).sum(), elapsedSeconds(started));
    }

    public StatsResult stats(Path input) throws Exception {
        int chunks = 0;
        int known = 0;
        long bytes = 0;
        long knownBytes = 0;
        try (InputStream in = new BufferedInputStream(Files.newInputStream(input), 1024 * 1024)) {
            CdcChunker chunker = new CdcChunker();
            byte[] chunk;
            while ((chunk = chunker.nextChunk(in)) != null) {
                chunks++;
                bytes += chunk.length;
                String hash = sha256Hex(chunk);
                if (db.chunkExists(hash)) {
                    known++;
                    knownBytes += chunk.length;
                }
            }
        }
        GlobalStats global = db.globalStats();
        return new StatsResult(chunks, bytes, known, knownBytes, global.logicalBytes(), global.physicalBytes(), global.chunkRows());
    }

    public GcResult gc() throws Exception {
        return new GarbageCollector(db, objectStore).collect();
    }

    public String metrics() throws SQLException {
        return db.metrics();
    }

    private byte[] readBlock(String hash) throws Exception {
        byte[] cached = cache.get(hash);
        if (cached != null) {
            return cached;
        }
        StoredChunk stored = db.getChunk(hash);
        if (stored == null) {
            throw new IOException("missing chunk metadata: " + hash);
        }
        byte[] data = objectStore.get(hash);
        String actual = sha256Hex(data);
        if (!actual.equals(hash)) {
            throw new IOException("chunk checksum mismatch: " + hash);
        }
        cache.put(hash, data);
        return data;
    }

    private static String rootHash(List<ChunkMeta> manifest) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (ChunkMeta chunk : manifest) {
            digest.update(chunk.hash().getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            digest.update((byte) ':');
            digest.update(Long.toString(chunk.size()).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            digest.update((byte) '\n');
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    static String sha256Hex(byte[] data) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private static double elapsedSeconds(long started) {
        return (System.nanoTime() - started) / 1_000_000_000.0;
    }

    @Override
    public void close() throws Exception {
        objectStore.close();
        db.close();
    }
}
