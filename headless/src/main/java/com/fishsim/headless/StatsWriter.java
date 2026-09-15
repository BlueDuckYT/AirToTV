package com.fishsim.headless;

import com.fishsim.sim.fish.FishPopulation;
import com.fishsim.sim.genetics.GeneDef;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.world.World;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;

/**
 * Writes {@code stats.csv} (SPEC.md §8): population/food/energy and per-gene means over time,
 * not just the final snapshot ({@code summary.txt} covers that). Streamed row-by-row rather than
 * buffered in memory, so a very long run doesn't need to hold its whole history at once.
 */
final class StatsWriter implements AutoCloseable {

    private final BufferedWriter writer;
    private final GeneRegistry registry;

    StatsWriter(Path path, GeneRegistry registry) throws IOException {
        this.registry = registry;
        this.writer = java.nio.file.Files.newBufferedWriter(path);
        writer.write("tick,fishCount,fishEnergy,algaeEnergy,systemEnergy,avgSpeed");
        for (GeneDef gene : registry.genes()) {
            writer.write(",mean_" + gene.id);
        }
        writer.newLine();
    }

    void sample(World world) {
        FishPopulation fish = world.getFish();
        try {
            writer.write(String.valueOf(world.getTick()));
            writer.write(",");
            writer.write(String.valueOf(fish.count()));
            writer.write(",");
            writer.write(String.valueOf(fish.totalEnergy()));
            writer.write(",");
            writer.write(String.valueOf(world.getAlgae().totalEnergy()));
            writer.write(",");
            writer.write(String.valueOf(world.totalSystemEnergy()));
            writer.write(",");
            writer.write(String.valueOf(fish.averageSpeed()));
            for (int g = 0; g < registry.size(); g++) {
                writer.write(",");
                writer.write(String.valueOf(meanGene(fish, g)));
            }
            writer.newLine();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static double meanGene(FishPopulation fish, int geneIndex) {
        int count = fish.count();
        if (count == 0) {
            return Double.NaN;
        }
        double sum = 0;
        for (int i = 0; i < count; i++) {
            sum += fish.genome(i).get(geneIndex);
        }
        return sum / count;
    }

    @Override
    public void close() throws IOException {
        writer.close();
    }
}
