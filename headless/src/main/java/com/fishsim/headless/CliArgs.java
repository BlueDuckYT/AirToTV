package com.fishsim.headless;

import java.nio.file.Path;

/** Parses the headless runner's command line (SPEC.md §8). */
final class CliArgs {

    final Path configPath;
    final Long seedOverride;
    final long ticks;
    final Path outDir;
    final long statsIntervalTicks;
    /** SPEC.md §9: resume from a previous {@code World.save(...)} instead of building a fresh world from {@link #configPath}. */
    final Path loadPath;

    private CliArgs(Path configPath, Long seedOverride, long ticks, Path outDir, long statsIntervalTicks, Path loadPath) {
        this.configPath = configPath;
        this.seedOverride = seedOverride;
        this.ticks = ticks;
        this.outDir = outDir;
        this.statsIntervalTicks = statsIntervalTicks;
        this.loadPath = loadPath;
    }

    static CliArgs parse(String[] args) {
        Path configPath = Path.of("configs", "default.json");
        Long seedOverride = null;
        long ticks = 1000;
        Path outDir = null;
        Long statsIntervalTicks = null;
        Path loadPath = null;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--config":
                    configPath = Path.of(requireValue(args, ++i, arg));
                    break;
                case "--seed":
                    seedOverride = Long.parseLong(requireValue(args, ++i, arg));
                    break;
                case "--ticks":
                    ticks = Long.parseLong(requireValue(args, ++i, arg));
                    break;
                case "--out":
                    outDir = Path.of(requireValue(args, ++i, arg));
                    break;
                case "--stats-interval":
                    statsIntervalTicks = Long.parseLong(requireValue(args, ++i, arg));
                    break;
                case "--load":
                    loadPath = Path.of(requireValue(args, ++i, arg));
                    break;
                default:
                    throw new IllegalArgumentException("Unknown argument: " + arg
                        + " (expected --config, --seed, --ticks, --out, --stats-interval, --load)");
            }
        }

        if (ticks <= 0) {
            throw new IllegalArgumentException("--ticks must be positive, was " + ticks);
        }
        if (outDir == null) {
            outDir = Path.of("runs", "run-" + System.currentTimeMillis());
        }
        if (statsIntervalTicks == null) {
            // ~500 stats.csv rows regardless of run length, unless the caller wants finer detail.
            statsIntervalTicks = Math.max(1, ticks / 500);
        }
        if (statsIntervalTicks <= 0) {
            throw new IllegalArgumentException("--stats-interval must be positive, was " + statsIntervalTicks);
        }
        if (loadPath != null && seedOverride != null) {
            throw new IllegalArgumentException("--seed has no effect with --load (the save's own RNG state is authoritative)");
        }

        return new CliArgs(configPath, seedOverride, ticks, outDir, statsIntervalTicks, loadPath);
    }

    private static String requireValue(String[] args, int index, String flag) {
        if (index >= args.length) {
            throw new IllegalArgumentException("Missing value for " + flag);
        }
        return args[index];
    }
}
