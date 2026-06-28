package edu.demo.cdcstore.storage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class LocalBlockStore implements ObjectStore {
    private final Path repo;
    private final Path blockDir;

    public LocalBlockStore(Path repo) throws IOException {
        this.repo = repo;
        this.blockDir = repo.resolve("blocks");
        Files.createDirectories(blockDir);
    }

    @Override
    public void put(String hash, byte[] data) throws IOException {
        Path path = pathFor(hash);
        Files.createDirectories(path.getParent());
        Files.write(path, data);
    }

    @Override
    public byte[] get(String hash) throws IOException {
        return Files.readAllBytes(pathFor(hash));
    }

    @Override
    public boolean delete(String relativePath) throws IOException {
        return Files.deleteIfExists(repo.resolve(relativePath));
    }

    @Override
    public String relativePath(String hash) {
        return repo.relativize(pathFor(hash)).toString();
    }

    private Path pathFor(String hash) {
        return blockDir.resolve(hash.substring(0, 2)).resolve(hash.substring(2, 4)).resolve(hash);
    }

    @Override
    public void close() {
    }
}
