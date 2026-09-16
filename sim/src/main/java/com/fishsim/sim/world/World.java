package com.fishsim.sim.world;

import com.fishsim.sim.config.BiomeSpec;
import com.fishsim.sim.config.SimConfig;
import com.fishsim.sim.ecology.AlgaeGrid;
import com.fishsim.sim.environment.BarrierSet;
import com.fishsim.sim.environment.Biome;
import com.fishsim.sim.environment.BiomeMap;
import com.fishsim.sim.environment.Environment;
import com.fishsim.sim.fish.FishPopulation;
import com.fishsim.sim.fish.FishSystem;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.genetics.Genome;
import com.fishsim.sim.rng.Rng;
import com.fishsim.sim.species.SpeciesTracker;
import com.fishsim.sim.stats.PopulationHistory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The simulation root. Pure Java, zero LibGDX dependency (SPEC.md §3.1) — this must be
 * constructible and steppable from a unit test, the headless CLI, or behind the renderer.
 *
 * The renderer (core) is only ever allowed to read this via its public getters and to submit
 * commands applied at tick boundaries; it must never mutate world state directly (SPEC.md §3.1).
 * There is no command queue yet since nothing produces commands until later milestones.
 */
public final class World {

    private final SimConfig config;
    private final Rng rng;
    private final AlgaeGrid algae;
    private final Environment environment;
    private final FishPopulation fish;
    private final FishSystem fishSystem;
    private final SpeciesTracker speciesTracker;
    private final PopulationHistory history;
    private long tick = 0;

    // A running mix of tick count, RNG draws, and now population/energy state, folded together
    // every tick. Its only purpose is to give the determinism test (SPEC.md §3.3, §11) something
    // concrete to compare: two worlds built from the same seed+config must produce the same hash
    // after the same number of ticks.
    private long stateHash;

    public World(SimConfig config, long seed) {
        this.config = config;
        this.rng = new Rng(seed);
        this.algae = new AlgaeGrid(config.worldWidth, config.worldHeight, config.algae);
        this.environment = buildEnvironment(config);
        this.fish = new FishPopulation(Math.max(64, config.fish.initialCount));
        this.fishSystem = new FishSystem(config.worldWidth, config.worldHeight, config.fish);
        this.speciesTracker = new SpeciesTracker();
        this.history = new PopulationHistory(config.historySampleIntervalTicks, config.historyMaxSamples);
        this.stateHash = seed;

        int spawned = 0;
        int attempts = 0;
        // Skip spots inside a barrier; a handful of retries is plenty unless barriers cover
        // most of the world, which would be a pathological config anyway.
        while (spawned < config.fish.initialCount && attempts < config.fish.initialCount * 20) {
            attempts++;
            double x = rng.nextDouble(0, config.worldWidth);
            double y = rng.nextDouble(0, config.worldHeight);
            if (environment.blocksMovement(x, y)) {
                continue;
            }
            fish.spawn(x, y, config.fish.startingEnergy, founderGenome(config));
            spawned++;
        }
    }

    /**
     * Founders start at the registry defaults, except for any {@code fish.founderGeneOverrides}
     * (SPEC.md §4.8's "seed predators" preset, e.g. {@code configs/seed-predators.json}) — not
     * mutated either way. Variation enters the population from generation 1 onward via
     * reproduction (SPEC.md §4.7).
     */
    private static Genome founderGenome(SimConfig config) {
        float[] values = GeneRegistry.STANDARD.defaults();
        for (Map.Entry<String, Float> override : config.fish.founderGeneOverrides.entrySet()) {
            values[GeneRegistry.STANDARD.indexOf(override.getKey())] = override.getValue();
        }
        return new Genome(values);
    }

    private static Environment buildEnvironment(SimConfig config) {
        List<Biome> biomes = new ArrayList<>();
        for (BiomeSpec spec : config.environment.biomes) {
            biomes.add(new Biome(spec));
        }
        BiomeMap biomeMap = (config.environment.mapImage == null || config.environment.mapImage.isEmpty())
            ? BiomeMap.uniform(biomes.get(0), config.worldWidth, config.worldHeight)
            : BiomeMap.loadFromImage(Path.of(config.environment.mapImage), biomes, config.worldWidth, config.worldHeight);
        BarrierSet barriers = new BarrierSet(config.environment.barriers);
        return new Environment(biomeMap, barriers, config.environment);
    }

    /** Advances the simulation by exactly one fixed tick. */
    public void step() {
        tick++;

        algae.step(config.algae, environment);
        fishSystem.step(fish, algae, config.algae, environment, config.fish, config.genetics, config.brain, rng,
            1.0 / config.tickRate, tick);
        speciesTracker.maybeRecluster(tick, fish, config.species);
        history.maybeSample(tick, fish, algae, speciesTracker);

        long draw = rng.nextLong();
        stateHash = mix(stateHash ^ draw, tick);
        stateHash = mix(stateHash ^ fish.count(), Double.doubleToLongBits(fish.totalEnergy()));
        stateHash = mix(stateHash, Double.doubleToLongBits(algae.totalEnergy()));
        stateHash = mix(stateHash ^ speciesTracker.livingSpeciesCount(), speciesTracker.allSpecies().size());
    }

    private static long mix(long a, long b) {
        // SplitMix64 finalizer, a cheap well-distributed bit mixer.
        long z = a + b + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    public long getTick() {
        return tick;
    }

    public long stateHash() {
        return stateHash;
    }

    public SimConfig getConfig() {
        return config;
    }

    public AlgaeGrid getAlgae() {
        return algae;
    }

    public FishPopulation getFish() {
        return fish;
    }

    public Environment getEnvironment() {
        return environment;
    }

    public SpeciesTracker getSpeciesTracker() {
        return speciesTracker;
    }

    public PopulationHistory getHistory() {
        return history;
    }

    /**
     * Explicit, narrow mutation entry points for UI-driven commands (SPEC.md §7.3 "World
     * controls": spawn fish, toggle barriers), applied immediately rather than queued to a tick
     * boundary. This is a deliberate, small exception to "the renderer never mutates world state"
     * (SPEC.md §3.1) — that rule is about incidental per-frame mutation from rendering code, not
     * about a user pressing a button; these three methods are the only door `core` gets, and each
     * one does exactly one well-defined thing.
     */
    public int spawnFish(double x, double y, double energy, Genome genome) {
        return fish.spawn(x, y, energy, genome);
    }

    public void killFish(long fishId) {
        for (int i = 0; i < fish.count(); i++) {
            if (fish.fishId(i) == fishId) {
                fish.remove(i);
                return;
            }
        }
    }

    public void setBarrierActive(String barrierId, boolean active) {
        environment.barriers().setActive(barrierId, active);
    }

    /** Captures the current fish population, algae grid, and tick — see {@link WorldSnapshot}'s class doc for what isn't captured. */
    public WorldSnapshot snapshot() {
        List<WorldSnapshot.FishRecord> records = WorldSnapshot.newFishList(fish.count());
        for (int i = 0; i < fish.count(); i++) {
            records.add(new WorldSnapshot.FishRecord(fish.x(i), fish.y(i), fish.vx(i), fish.vy(i), fish.energy(i),
                fish.age(i), fish.genome(i), fish.parentAId(i), fish.parentBId(i), fish.generation(i),
                fish.speciesId(i), fish.birthSpeciesId(i), fish.killCount(i), fish.childrenCount(i), fish.brain(i)));
        }
        double[] algaeEnergy = new double[algae.gridWidth() * algae.gridHeight()];
        for (int cy = 0; cy < algae.gridHeight(); cy++) {
            for (int cx = 0; cx < algae.gridWidth(); cx++) {
                algaeEnergy[cy * algae.gridWidth() + cx] = algae.energyAt(cx, cy);
            }
        }
        return new WorldSnapshot(tick, records, algaeEnergy, algae.gridWidth(), algae.gridHeight());
    }

    /** Replaces the current fish population and algae grid with a previously captured {@link #snapshot()}. */
    public void restoreSnapshot(WorldSnapshot snapshot) {
        for (int i = fish.count() - 1; i >= 0; i--) {
            fish.remove(i);
        }
        for (WorldSnapshot.FishRecord record : snapshot.fish) {
            int i = fish.spawn(record.x, record.y, record.energy, record.genome, record.parentAId, record.parentBId,
                record.generation, record.birthSpeciesId);
            fish.setVelocity(i, record.vx, record.vy);
            fish.setAge(i, record.age);
            fish.setSpeciesId(i, record.speciesId);
            fish.addKills(i, record.killCount);
            fish.addChildren(i, record.childrenCount);
            fish.setBrain(i, record.brain);
        }
        for (int cy = 0; cy < snapshot.algaeGridHeight; cy++) {
            for (int cx = 0; cx < snapshot.algaeGridWidth; cx++) {
                algae.setEnergyAt(cx, cy, snapshot.algaeEnergy[cy * snapshot.algaeGridWidth + cx]);
            }
        }
        tick = snapshot.tick;
    }

    /** Total energy currently held by fish plus algae — a debug conservation check (SPEC.md §4.1). */
    public double totalSystemEnergy() {
        return fish.totalEnergy() + algae.totalEnergy();
    }

    /** The world's own RNG. Subsystems that need their own stream should call {@link Rng#split()}. */
    public Rng getRng() {
        return rng;
    }
}
