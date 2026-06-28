package edu.demo.cdcstore.model;

public record StoredChunk(String hash, long size, String relativePath) {
}
