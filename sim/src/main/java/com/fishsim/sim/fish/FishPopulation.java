package com.fishsim.sim.fish;

import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.genetics.Genome;

import java.util.Arrays;

/**
 * Struct-of-arrays fish storage (SPEC.md §2: "a data-oriented design with pooled entities is
 * preferred", §10: avoid per-tick allocation, consider SoA if object overhead matters).
 *
 * Fish are identified purely by their current array index. {@link #remove} is swap-remove
 * (the last alive fish's data replaces the removed slot), so an index is only stable within a
 * tick, not across one — nothing outside a single {@code World.step()} should hold onto one.
 *
 * Body mass and metabolism rate are gene-driven (SPEC.md §5) but fixed at birth (no growth model
 * yet), so they're read out of the genome once in {@link #spawn} and cached in plain arrays —
 * the per-tick hot loop in {@code FishSystem} never has to touch a {@code Genome} object.
 * {@code speedMultiplier} is likewise cached: it's metabolismRate relative to the registry
 * default, the modeled upside of a high metabolism (SPEC.md §5.3: "faster energy use, faster ...
 * movement") that offsets its energy cost (Milestone 4 — see docs/DECISIONS.md).
 */
public final class FishPopulation {

    private double[] x;
    private double[] y;
    private double[] vx;
    private double[] vy;
    private double[] wanderAngle;
    private double[] energy;
    private double[] mass;
    private double[] metabolismRate;
    private double[] speedMultiplier;
    private long[] age;
    private Genome[] genome;
    private int count;

    public FishPopulation(int initialCapacity) {
        int capacity = Math.max(1, initialCapacity);
        x = new double[capacity];
        y = new double[capacity];
        vx = new double[capacity];
        vy = new double[capacity];
        wanderAngle = new double[capacity];
        energy = new double[capacity];
        mass = new double[capacity];
        metabolismRate = new double[capacity];
        speedMultiplier = new double[capacity];
        age = new long[capacity];
        genome = new Genome[capacity];
    }

    /** Adds a new fish at rest, deriving its body mass and metabolism rate from its genome, and returns its index. */
    public int spawn(double x, double y, double energy, Genome genome) {
        ensureCapacity(count + 1);
        int i = count++;
        this.x[i] = x;
        this.y[i] = y;
        this.vx[i] = 0;
        this.vy[i] = 0;
        this.wanderAngle[i] = 0;
        this.energy[i] = energy;
        this.mass[i] = genome.get(GeneRegistry.BODY_LENGTH_INDEX);
        double metabolism = genome.get(GeneRegistry.METABOLISM_RATE_INDEX);
        this.metabolismRate[i] = metabolism;
        this.speedMultiplier[i] = metabolism / GeneRegistry.METABOLISM_RATE_DEFAULT;
        this.age[i] = 0;
        this.genome[i] = genome;
        return i;
    }

    /** Swap-remove: index {@code i} is overwritten by the current last fish, which then no longer exists. */
    public void remove(int i) {
        int last = --count;
        if (i != last) {
            x[i] = x[last];
            y[i] = y[last];
            vx[i] = vx[last];
            vy[i] = vy[last];
            wanderAngle[i] = wanderAngle[last];
            energy[i] = energy[last];
            mass[i] = mass[last];
            metabolismRate[i] = metabolismRate[last];
            speedMultiplier[i] = speedMultiplier[last];
            age[i] = age[last];
            genome[i] = genome[last];
        }
        genome[last] = null; // let the dead slot's genome be garbage collected
    }

    private void ensureCapacity(int min) {
        if (min <= x.length) {
            return;
        }
        int newCapacity = Math.max(min, x.length * 2);
        x = Arrays.copyOf(x, newCapacity);
        y = Arrays.copyOf(y, newCapacity);
        vx = Arrays.copyOf(vx, newCapacity);
        vy = Arrays.copyOf(vy, newCapacity);
        wanderAngle = Arrays.copyOf(wanderAngle, newCapacity);
        energy = Arrays.copyOf(energy, newCapacity);
        mass = Arrays.copyOf(mass, newCapacity);
        metabolismRate = Arrays.copyOf(metabolismRate, newCapacity);
        speedMultiplier = Arrays.copyOf(speedMultiplier, newCapacity);
        age = Arrays.copyOf(age, newCapacity);
        genome = Arrays.copyOf(genome, newCapacity);
    }

    public int count() {
        return count;
    }

    public double x(int i) {
        return x[i];
    }

    public double y(int i) {
        return y[i];
    }

    public void setPosition(int i, double x, double y) {
        this.x[i] = x;
        this.y[i] = y;
    }

    public double vx(int i) {
        return vx[i];
    }

    public double vy(int i) {
        return vy[i];
    }

    public void setVelocity(int i, double vx, double vy) {
        this.vx[i] = vx;
        this.vy[i] = vy;
    }

    public double wanderAngle(int i) {
        return wanderAngle[i];
    }

    public void setWanderAngle(int i, double angle) {
        wanderAngle[i] = angle;
    }

    public double energy(int i) {
        return energy[i];
    }

    public void setEnergy(int i, double value) {
        energy[i] = value;
    }

    public double mass(int i) {
        return mass[i];
    }

    public double metabolismRate(int i) {
        return metabolismRate[i];
    }

    /** metabolismRate relative to the registry default; the speed/acceleration upside of a high metabolism. */
    public double speedMultiplier(int i) {
        return speedMultiplier[i];
    }

    public long age(int i) {
        return age[i];
    }

    public void setAge(int i, long value) {
        age[i] = value;
    }

    public Genome genome(int i) {
        return genome[i];
    }

    public double totalEnergy() {
        double sum = 0;
        for (int i = 0; i < count; i++) {
            sum += energy[i];
        }
        return sum;
    }

    /** Mean fish speed (world units/sim-second); 0 for an empty population. A tuning diagnostic. */
    public double averageSpeed() {
        if (count == 0) {
            return 0;
        }
        double sum = 0;
        for (int i = 0; i < count; i++) {
            sum += Math.hypot(vx[i], vy[i]);
        }
        return sum / count;
    }

    /**
     * Raw backing arrays for spatial-hash queries (indices [0, count) are valid; entries beyond
     * that belong to dead slots or unused capacity). Callers must not mutate these directly.
     */
    public double[] xs() {
        return x;
    }

    public double[] ys() {
        return y;
    }
}
