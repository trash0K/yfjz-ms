package edu.demo.cdcstore.metadata;

import edu.demo.cdcstore.model.ChunkMeta;
import edu.demo.cdcstore.model.GlobalStats;
import edu.demo.cdcstore.model.StoredChunk;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public final class MetadataDb implements AutoCloseable {
    private final Connection connection;

    private MetadataDb(Connection connection) throws SQLException {
        this.connection = connection;
        init();
    }

    public static MetadataDb open(Path path) throws SQLException {
        return new MetadataDb(DriverManager.getConnection("jdbc:sqlite:" + path.toAbsolutePath()));
    }

    private void init() throws SQLException {
        try (Statement st = connection.createStatement()) {
            st.execute("PRAGMA journal_mode=WAL");
            st.execute("PRAGMA synchronous=NORMAL");
            st.execute("""
                    CREATE TABLE IF NOT EXISTS chunks (
                      hash TEXT PRIMARY KEY,
                      size INTEGER NOT NULL,
                      ref_count INTEGER NOT NULL DEFAULT 0,
                      path TEXT NOT NULL,
                      created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS roots (
                      root_hash TEXT PRIMARY KEY,
                      file_size INTEGER NOT NULL,
                      chunk_count INTEGER NOT NULL,
                      created_at TEXT NOT NULL
                    )
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS manifest_chunks (
                      root_hash TEXT NOT NULL,
                      position INTEGER NOT NULL,
                      chunk_hash TEXT NOT NULL,
                      size INTEGER NOT NULL,
                      PRIMARY KEY(root_hash, position),
                      FOREIGN KEY(root_hash) REFERENCES roots(root_hash),
                      FOREIGN KEY(chunk_hash) REFERENCES chunks(hash)
                    )
                    """);
            st.execute("""
                    CREATE TABLE IF NOT EXISTS counters (
                      name TEXT PRIMARY KEY,
                      value REAL NOT NULL DEFAULT 0
                    )
                    """);
        }
    }

    public void begin() throws SQLException {
        connection.setAutoCommit(false);
    }

    public void commit() throws SQLException {
        connection.commit();
        connection.setAutoCommit(true);
    }

    public void rollback() throws SQLException {
        connection.rollback();
        connection.setAutoCommit(true);
    }

    public boolean chunkExists(String hash) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT 1 FROM chunks WHERE hash=?")) {
            ps.setString(1, hash);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public boolean rootExists(String root) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT 1 FROM roots WHERE root_hash=?")) {
            ps.setString(1, root);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public void insertChunk(String hash, long size, String relativePath) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("INSERT INTO chunks(hash,size,path) VALUES(?,?,?)")) {
            ps.setString(1, hash);
            ps.setLong(2, size);
            ps.setString(3, relativePath);
            ps.executeUpdate();
        }
    }

    public void incrementRef(String hash) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("UPDATE chunks SET ref_count=ref_count+1 WHERE hash=?")) {
            ps.setString(1, hash);
            ps.executeUpdate();
        }
    }

    public void insertRoot(String root, long fileSize, int chunkCount, Instant createdAt) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("INSERT INTO roots(root_hash,file_size,chunk_count,created_at) VALUES(?,?,?,?)")) {
            ps.setString(1, root);
            ps.setLong(2, fileSize);
            ps.setInt(3, chunkCount);
            ps.setString(4, createdAt.toString());
            ps.executeUpdate();
        }
    }

    public void insertManifestChunk(String root, int position, String hash, long size) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("INSERT INTO manifest_chunks(root_hash,position,chunk_hash,size) VALUES(?,?,?,?)")) {
            ps.setString(1, root);
            ps.setInt(2, position);
            ps.setString(3, hash);
            ps.setLong(4, size);
            ps.executeUpdate();
        }
    }

    public List<ChunkMeta> loadManifest(String root) throws SQLException {
        List<ChunkMeta> chunks = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement("SELECT chunk_hash,size FROM manifest_chunks WHERE root_hash=? ORDER BY position")) {
            ps.setString(1, root);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    chunks.add(new ChunkMeta(rs.getString(1), rs.getLong(2)));
                }
            }
        }
        return chunks;
    }

    public StoredChunk getChunk(String hash) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT hash,size,path FROM chunks WHERE hash=?")) {
            ps.setString(1, hash);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return new StoredChunk(rs.getString(1), rs.getLong(2), rs.getString(3));
            }
        }
    }

    public GlobalStats globalStats() throws SQLException {
        long logical = scalarLong("SELECT COALESCE(SUM(file_size),0) FROM roots");
        long physical = scalarLong("SELECT COALESCE(SUM(size),0) FROM chunks");
        long chunkRows = scalarLong("SELECT COUNT(*) FROM chunks");
        return new GlobalStats(logical, physical, chunkRows);
    }

    public List<StoredChunk> unreferencedChunks() throws SQLException {
        List<StoredChunk> chunks = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement("SELECT hash,size,path FROM chunks WHERE ref_count=0")) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    chunks.add(new StoredChunk(rs.getString(1), rs.getLong(2), rs.getString(3)));
                }
            }
        }
        return chunks;
    }

    public void deleteChunk(String hash) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("DELETE FROM chunks WHERE hash=? AND ref_count=0")) {
            ps.setString(1, hash);
            ps.executeUpdate();
        }
    }

    public void recordStore(long logicalBytes, long uploadedBytes, int chunks, double seconds) throws SQLException {
        addCounter("store_operations_total", 1);
        addCounter("store_logical_bytes_total", logicalBytes);
        addCounter("store_uploaded_bytes_total", uploadedBytes);
        addCounter("store_chunks_total", chunks);
        addCounter("store_seconds_total", seconds);
    }

    public void recordFetch(long bytes, double seconds) throws SQLException {
        addCounter("fetch_operations_total", 1);
        addCounter("fetch_bytes_total", bytes);
        addCounter("fetch_seconds_total", seconds);
    }

    public String metrics() throws SQLException {
        StringBuilder out = new StringBuilder();
        GlobalStats stats = globalStats();
        out.append("# TYPE cdc_logical_bytes gauge\ncdc_logical_bytes ").append(stats.logicalBytes()).append('\n');
        out.append("# TYPE cdc_physical_bytes gauge\ncdc_physical_bytes ").append(stats.physicalBytes()).append('\n');
        out.append("# TYPE cdc_chunks gauge\ncdc_chunks ").append(stats.chunkRows()).append('\n');
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT name,value FROM counters ORDER BY name")) {
            while (rs.next()) {
                out.append("# TYPE cdc_").append(rs.getString(1)).append(" counter\n");
                out.append("cdc_").append(rs.getString(1)).append(' ').append(rs.getDouble(2)).append('\n');
            }
        }
        return out.toString();
    }

    private long scalarLong(String sql) throws SQLException {
        try (Statement st = connection.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getLong(1) : 0;
        }
    }

    private void addCounter(String name, double delta) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("""
                INSERT INTO counters(name,value) VALUES(?,?)
                ON CONFLICT(name) DO UPDATE SET value=value+excluded.value
                """)) {
            ps.setString(1, name);
            ps.setDouble(2, delta);
            ps.executeUpdate();
        }
    }

    @Override
    public void close() throws SQLException {
        connection.close();
    }
}
