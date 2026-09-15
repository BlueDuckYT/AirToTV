package com.fishsim.headless;

import com.fishsim.sim.config.ConfigLoader;
import com.fishsim.sim.config.SimConfig;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.world.World;

import java.io.IOException;
import java.nio.file.Files;

/**
 * CLI entry point for fast, graphics-free experiments (SPEC.md §8):
 *
 * <pre>./gradlew :headless:run --args="--config configs/default.json --seed 42 --ticks 500000 --out runs/run42"</pre>
 *
 * {@code summary.txt} covers timing, a determinism-check state hash, and the final
 * population/energy snapshot. {@code stats.csv} samples population/food/energy and per-gene
 * means roughly every {@code ticks/500} ticks (override with {@code --stats-interval}).
 * {@code species.json}/{@code events.log} (SPEC.md §8) still need species to exist, Milestone 7+.
 */
public final class HeadlessRunner {

    public static void main(String[] args) throws IOException {
        CliArgs cli = CliArgs.parse(args);

        SimConfig config = ConfigLoader.load(cli.configPath);
        long seed = cli.seedOverride != null ? cli.seedOverride : config.seed;
        World world = new World(config, seed);

        Files.createDirectories(cli.outDir);

        long startNanos = System.nanoTime();
        try (StatsWriter stats = new StatsWriter(cli.outDir.resolve("stats.csv"), GeneRegistry.STANDARD)) {
            stats.sample(world); // tick 0, before anything happens
            for (long t = 0; t < cli.ticks; t++) {
                world.step();
                if (world.getTick() % cli.statsIntervalTicks == 0) {
                    stats.sample(world);
                }
            }
            if (cli.ticks % cli.statsIntervalTicks != 0) {
                stats.sample(world); // always include the final tick, even mid-interval
            }
        }
        double elapsedSeconds = (System.nanoTime() - startNanos) / 1_000_000_000.0;
        double ticksPerSecond = elapsedSeconds > 0 ? cli.ticks / elapsedSeconds : Double.POSITIVE_INFINITY;

        String summary = summarize(cli, config, seed, world, elapsedSeconds, ticksPerSecond);
        Files.writeString(cli.outDir.resolve("summary.txt"), summary);
        System.out.print(summary);
    }

    private static String summarize(CliArgs cli, SimConfig config, long seed, World world,
                                     double elapsedSeconds, double ticksPerSecond) {
        StringBuilder sb = new StringBuilder();
        sb.append("Fish Evolution Simulator -- headless run\n");
        sb.append(String.format("config:      %s%n", cli.configPath));
        sb.append(String.format("seed:        %d%n", seed));
        sb.append(String.format("ticks run:   %d%n", cli.ticks));
        sb.append(String.format("final tick:  %d%n", world.getTick()));
        sb.append(String.format("world size:  %.1f x %.1f%n", config.worldWidth, config.worldHeight));
        sb.append(String.format("tick rate:   %.1f ticks/sim-second%n", config.tickRate));
        sb.append(String.format("wall time:   %.3fs%n", elapsedSeconds));
        sb.append(String.format("speed:       %.0f ticks/sec%n", ticksPerSecond));
        sb.append(String.format("state hash:  %d%n", world.stateHash()));
        sb.append('\n');
        sb.append(String.format("fish alive:      %d (spawned %d)%n", world.getFish().count(), config.fish.initialCount));
        sb.append(String.format("fish avg speed:  %.1f world units/sim-second (cap %.1f)%n",
            world.getFish().averageSpeed(), config.fish.maxSpeed));
        sb.append(String.format("fish energy:     %.1f%n", world.getFish().totalEnergy()));
        sb.append(String.format("algae energy:    %.1f%n", world.getAlgae().totalEnergy()));
        sb.append(String.format("system energy:   %.1f%n", world.totalSystemEnergy()));
        sb.append('\n');
        sb.append("Note: stats.csv (population/food/energy over time) and species.json/events.log\n");
        sb.append("(SPEC.md section 8) arrive once there's genome/species data to report, Milestone 3+.\n");
        return sb.toString();
    }
}
