package com.fishsim.sim.fish;

import com.fishsim.sim.brain.NeuralBrain;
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
 * {@link #fishId} is different: a permanent, never-reused identity assigned at spawn, for
 * lineage tracking (SPEC.md §4.7: "every fish records parent IDs, generation number, and species
 * ID at birth") that has to survive index churn.
 *
 * Body mass and metabolism rate are gene-driven (SPEC.md §5) but fixed at birth (no growth model
 * yet), so they're read out of the genome once in {@link #spawn} and cached in plain arrays —
 * the per-tick hot loop in {@code FishSystem} never has to touch a {@code Genome} object.
 * {@code speedMultiplier} is likewise cached: it's metabolismRate relative to the registry
 * default, the modeled upside of a high metabolism (SPEC.md §5.3: "faster energy use, faster ...
 * movement") that offsets its energy cost (Milestone 4 — see docs/DECISIONS.md).
 *
 * {@link #killCount}/{@link #childrenCount} (Milestone 8) are cumulative lifetime counters for
 * the inspector panel (SPEC.md §7.3: "children count, kills") — they survive a swap-remove like
 * every other field, but are lost like everything else here once the fish itself dies; the point
 * is showing a living fish's own history, not building a permanent record (that's `species.json`'s
 * job at the species level).
 *
 * {@link #brain} (Milestone 9) is {@code null} for every fish unless {@code brain.mode} is
 * {@code NEURAL} or {@code HYBRID} (SPEC.md §4.6 Stage 2) — {@code World}/{@code FishSystem} only
 * ever construct one when a brain mode is active, so a steering-only run allocates nothing extra
 * here and behaves exactly as it did before this array existed.
 */
public final class FishPopulation {

    /** Not a real species id; means "unassigned" until the first species reclustering pass runs. */
    public static final int NO_SPECIES = -1;

    /** Not a real fish id; means "no parent" (a founder, or the asexual/sexual off-partner that doesn't apply). */
    public static final long NO_PARENT = -1L;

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

    private long[] fishId;
    private long[] parentAId;
    private long[] parentBId;
    private int[] generation;
    private int[] speciesId;
    private int[] birthSpeciesId;
    private int[] killCount;
    private int[] childrenCount;
    private NeuralBrain[] brain;

    private int count;
    private long nextFishId = 0;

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
        fishId = new long[capacity];
        parentAId = new long[capacity];
        parentBId = new long[capacity];
        generation = new int[capacity];
        speciesId = new int[capacity];
        birthSpeciesId = new int[capacity];
        killCount = new int[capacity];
        childrenCount = new int[capacity];
        brain = new NeuralBrain[capacity];
    }

    /**
     * Convenience spawn with no recorded lineage (no parents, generation 0, no species yet) —
     * for world-init founders and for tests that don't care about lineage bookkeeping.
     */
    public int spawn(double x, double y, double energy, Genome genome) {
        return spawn(x, y, energy, genome, NO_PARENT, NO_PARENT, 0, NO_SPECIES);
    }

    /**
     * Adds a new fish at rest, deriving its body mass and metabolism rate from its genome, and
     * returns its index. {@code parentBId} is {@link #NO_PARENT} for asexual reproduction.
     */
    public int spawn(double x, double y, double energy, Genome genome,
                      long parentAId, long parentBId, int generation, int birthSpeciesId) {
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
        this.fishId[i] = nextFishId++;
        this.parentAId[i] = parentAId;
        this.parentBId[i] = parentBId;
        this.generation[i] = generation;
        this.speciesId[i] = NO_SPECIES;
        this.birthSpeciesId[i] = birthSpeciesId;
        this.killCount[i] = 0;
        this.childrenCount[i] = 0;
        this.brain[i] = null;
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
            fishId[i] = fishId[last];
            parentAId[i] = parentAId[last];
            parentBId[i] = parentBId[last];
            generation[i] = generation[last];
            speciesId[i] = speciesId[last];
            birthSpeciesId[i] = birthSpeciesId[last];
            killCount[i] = killCount[last];
            childrenCount[i] = childrenCount[last];
            brain[i] = brain[last];
        }
        genome[last] = null; // let the dead slot's genome/brain be garbage collected
        brain[last] = null;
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
        fishId = Arrays.copyOf(fishId, newCapacity);
        parentAId = Arrays.copyOf(parentAId, newCapacity);
        parentBId = Arrays.copyOf(parentBId, newCapacity);
        generation = Arrays.copyOf(generation, newCapacity);
        speciesId = Arrays.copyOf(speciesId, newCapacity);
        birthSpeciesId = Arrays.copyOf(birthSpeciesId, newCapacity);
        killCount = Arrays.copyOf(killCount, newCapacity);
        childrenCount = Arrays.copyOf(childrenCount, newCapacity);
        brain = Arrays.copyOf(brain, newCapacity);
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

    public long fishId(int i) {
        return fishId[i];
    }

    /** Save/load only (SPEC.md §9): overrides the id a normal {@link #spawn} would have assigned, so a restored fish keeps its original identity. */
    public void setFishId(int i, long value) {
        fishId[i] = value;
    }

    /** The id the next {@link #spawn} call will assign. */
    public long nextFishId() {
        return nextFishId;
    }

    /** Save/load only (SPEC.md §9): must be set to at least one past the highest restored {@link #fishId}, so newly-born fish after a load never collide with a restored one. */
    public void setNextFishId(long value) {
        nextFishId = value;
    }

    public long parentAId(int i) {
        return parentAId[i];
    }

    public long parentBId(int i) {
        return parentBId[i];
    }

    public int generation(int i) {
        return generation[i];
    }

    /** Current species assignment, updated by species reclustering; {@link #NO_SPECIES} until the first pass. */
    public int speciesId(int i) {
        return speciesId[i];
    }

    public void setSpeciesId(int i, int value) {
        speciesId[i] = value;
    }

    /** The species this fish's parent(s) belonged to at the time it was born — fixed forever, unlike {@link #speciesId}. */
    public int birthSpeciesId(int i) {
        return birthSpeciesId[i];
    }

    /** Successful predation attacks this fish has landed, since birth (SPEC.md §7.3 inspector). */
    public int killCount(int i) {
        return killCount[i];
    }

    public void addKill(int i) {
        addKills(i, 1);
    }

    /** Bulk variant for restoring a saved count (SPEC.md §7.4 snapshot/restore), not used by ordinary per-tick predation. */
    public void addKills(int i, int count) {
        killCount[i] += count;
    }

    /** Offspring this fish has produced, since birth (SPEC.md §7.3 inspector). */
    public int childrenCount(int i) {
        return childrenCount[i];
    }

    public void addChildren(int i, int count) {
        childrenCount[i] += count;
    }

    /** {@code null} unless {@code brain.mode} is {@code NEURAL} or {@code HYBRID} (SPEC.md §4.6 Stage 2, Milestone 9). */
    public NeuralBrain brain(int i) {
        return brain[i];
    }

    public void setBrain(int i, NeuralBrain value) {
        brain[i] = value;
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
