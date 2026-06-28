package edu.demo.cdcstore.cli;

import edu.demo.cdcstore.engine.DedupStore;
import edu.demo.cdcstore.model.GcResult;
import edu.demo.cdcstore.model.StatsResult;
import edu.demo.cdcstore.model.StoreResult;

import java.nio.file.Path;

public final class Main {
    private Main() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0 || "help".equals(args[0]) || "--help".equals(args[0])) {
            usage();
            return;
        }

        Path repo = Path.of(System.getProperty("cdc.repo", ".cdc-store"));
        int cacheSize = Integer.getInteger("cdc.cache.blocks", 64);
        try (DedupStore store = DedupStore.open(repo, cacheSize)) {
            switch (args[0]) {
                case "store" -> {
                    require(args, 2);
                    StoreResult result = store.store(Path.of(args[1]));
                    System.out.println("root=" + result.rootHash());
                    System.out.println("fileBytes=" + result.fileBytes());
                    System.out.println("chunks=" + result.chunkCount());
                    System.out.println("newChunks=" + result.newChunkCount());
                    System.out.println("uploadedBytes=" + result.uploadedBytes());
                }
                case "fetch" -> {
                    require(args, 3);
                    store.fetch(args[1], Path.of(args[2]));
                    System.out.println("restored=" + args[2]);
                }
                case "stats" -> {
                    require(args, 2);
                    StatsResult stats = store.stats(Path.of(args[1]));
                    System.out.println(stats.toReport());
                }
                case "gc" -> {
                    GcResult gc = store.gc();
                    System.out.println("removedChunks=" + gc.removedChunks());
                    System.out.println("removedBytes=" + gc.removedBytes());
                }
                case "metrics" -> System.out.print(store.metrics());
                default -> usage();
            }
        }
    }

    private static void require(String[] args, int expected) {
        if (args.length != expected) {
            usage();
            System.exit(2);
        }
    }

    private static void usage() {
        System.out.println("""
                CDC Dedup Store
                Usage:
                  java -Dcdc.repo=.cdc-store -jar target/cdc-dedup-store-1.0.0.jar store <file-path>
                  java -Dcdc.repo=.cdc-store -jar target/cdc-dedup-store-1.0.0.jar fetch <root-hash> <output-path>
                  java -Dcdc.repo=.cdc-store -jar target/cdc-dedup-store-1.0.0.jar stats <file-path>
                  java -Dcdc.repo=.cdc-store -jar target/cdc-dedup-store-1.0.0.jar gc
                  java -Dcdc.repo=.cdc-store -jar target/cdc-dedup-store-1.0.0.jar metrics
                Tuning:
                  -Dcdc.cache.blocks=64
                """);
    }
}
