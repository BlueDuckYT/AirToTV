package com.fishsim.headless;

import java.nio.file.Path;

/** Parses the headless runner's command line (SPEC.md §8). */
final class CliArgs {

    final Path configPath;
    final Long seedOverride;
    final long ticks;
    final Path outDir;

    private CliArgs(Path configPath, Long seedOverride, long ticks, Path outDir) {
        this.configPath = configPath;
        this.seedOverride = seedOverride;
        this.ticks = ticks;
        this.outDir = outDir;
    }

    static CliArgs parse(String[] args) {
        Path configPath = Path.of("configs", "default.json");
        Long seedOverride = null;
        long ticks = 1000;
        Path outDir = null;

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
                default:
                    throw new IllegalArgumentException("Unknown argument: " + arg
                        + " (expected --config, --seed, --ticks, --out)");
            }
        }

        if (ticks <= 0) {
            throw new IllegalArgumentException("--ticks must be positive, was " + ticks);
        }
        if (outDir == null) {
            outDir = Path.of("runs", "run-" + System.currentTimeMillis());
        }

        return new CliArgs(configPath, seedOverride, ticks, outDir);
    }

    private static String requireValue(String[] args, int index, String flag) {
        if (index >= args.length) {
            throw new IllegalArgumentException("Missing value for " + flag);
        }
        return args[index];
    }
}
