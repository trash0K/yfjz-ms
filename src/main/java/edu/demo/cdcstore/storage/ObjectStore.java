package edu.demo.cdcstore.storage;

import java.io.IOException;

public interface ObjectStore extends AutoCloseable {
    void put(String hash, byte[] data) throws IOException;

    byte[] get(String hash) throws IOException;

    boolean delete(String relativePath) throws IOException;

    String relativePath(String hash);

    @Override
    void close() throws IOException;
}
