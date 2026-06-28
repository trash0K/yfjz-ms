package edu.demo.cdcstore.model;

public record StoreResult(String rootHash, long fileBytes, int chunkCount, int newChunkCount, long uploadedBytes) {
}
