package com.fishsim.sim.world;

import com.fishsim.sim.brain.NeuralBrain;
import com.fishsim.sim.genetics.Genome;

import java.util.ArrayList;
import java.util.List;

/**
 * A captured moment (SPEC.md §7.4: "snapshot/restore so an interesting moment can be replayed and
 * recorded again"), built by {@link World#snapshot()} and applied by {@link
 * World#restoreSnapshot(WorldSnapshot)}.
 *
 * Deliberately <b>not</b> a full deterministic checkpoint: it captures fish (position, velocity,
 * wander heading, energy, age, genome, lineage, species, and — Milestone 9 — neural brain
 * weights, if any) and the algae grid, but not the RNG's internal state
 * ({@code java.util.SplittableRandom} exposes no way to read or restore it) or each fish's
 * cumulative {@code fishId} identity (restored fish get fresh ids from {@code FishPopulation}'s
 * own counter). Restoring rewinds what a viewer sees and lets the simulation continue from there,
 * but the ticks that follow will not replay identically to the ones that followed the first time —
 * good enough for "recapture an interesting moment for video," not for bit-exact replay.
 */
public final class WorldSnapshot {

    static final class FishRecord {
        final double x;
        final double y;
        final double vx;
        final double vy;
        final double wanderAngle;
        final double energy;
        final long age;
        final Genome genome;
        final long parentAId;
        final long parentBId;
        final int generation;
        final int speciesId;
        final int birthSpeciesId;
        final int killCount;
        final int childrenCount;
        final NeuralBrain brain;

        FishRecord(double x, double y, double vx, double vy, double wanderAngle, double energy, long age, Genome genome,
                   long parentAId, long parentBId, int generation, int speciesId, int birthSpeciesId,
                   int killCount, int childrenCount, NeuralBrain brain) {
            this.x = x;
            this.y = y;
            this.vx = vx;
            this.vy = vy;
            this.wanderAngle = wanderAngle;
            this.energy = energy;
            this.age = age;
            this.genome = genome;
            this.parentAId = parentAId;
            this.parentBId = parentBId;
            this.generation = generation;
            this.speciesId = speciesId;
            this.birthSpeciesId = birthSpeciesId;
            this.killCount = killCount;
            this.childrenCount = childrenCount;
            this.brain = brain;
        }
    }

    final long tick;
    final List<FishRecord> fish;
    final double[] algaeEnergy;
    final int algaeGridWidth;
    final int algaeGridHeight;

    WorldSnapshot(long tick, List<FishRecord> fish, double[] algaeEnergy, int algaeGridWidth, int algaeGridHeight) {
        this.tick = tick;
        this.fish = fish;
        this.algaeEnergy = algaeEnergy;
        this.algaeGridWidth = algaeGridWidth;
        this.algaeGridHeight = algaeGridHeight;
    }

    static List<FishRecord> newFishList(int capacity) {
        return new ArrayList<>(capacity);
    }
}
