package edu.demo.cdcstore.model;

public record StatsResult(int fileChunks, long fileBytes, int reusedChunks, long reusedBytes,
                          long globalLogicalBytes, long globalPhysicalBytes, long globalChunks) {
    public String toReport() {
        double fileReuse = fileBytes == 0 ? 0 : reusedBytes * 100.0 / fileBytes;
        double dedup = globalLogicalBytes == 0 ? 0 : (1.0 - (globalPhysicalBytes * 1.0 / globalLogicalBytes)) * 100.0;
        return """
                fileBytes=%d
                fileChunks=%d
                reusableChunks=%d
                reusableBytes=%d
                fileReuseRate=%.2f%%
                globalLogicalBytes=%d
                globalPhysicalBytes=%d
                globalChunks=%d
                globalDedupRate=%.2f%%
                """.formatted(fileBytes, fileChunks, reusedChunks, reusedBytes, fileReuse,
                globalLogicalBytes, globalPhysicalBytes, globalChunks, dedup);
    }
}
