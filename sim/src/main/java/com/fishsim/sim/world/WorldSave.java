package com.fishsim.sim.world;

import com.fishsim.sim.brain.NeuralBrain;
import com.fishsim.sim.config.SimConfig;
import com.fishsim.sim.events.EnvironmentalEvent;
import com.fishsim.sim.genetics.Genome;
import com.fishsim.sim.rng.Rng;
import com.fishsim.sim.species.Species;
import com.fishsim.sim.species.SpeciesEvent;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The full persisted state of a {@link World} (SPEC.md §9: "save full world state — all
 * entities, genomes, RNG state, tick, species history, config — to a file"), built by {@link
 * World#save()} and reconstructed by {@link World#load}. Unlike {@link WorldSnapshot} (Milestone
 * 8's in-memory, UI-facing "rewind for a video take" feature, which explicitly does *not*
 * preserve RNG state or fish identity — see its class doc), this is the real thing: SPEC.md §11
 * requires "loading a save and continuing" to produce byte-identical results to never having
 * saved, which is exactly what {@link Rng.RngState} plus every other field here exists to make
 * possible.
 *
 * A plain public-field DTO, Gson-(de)serialized the same way every other saved/config value in
 * this project is — including {@link Genome}, {@link NeuralBrain}, {@link Species}, and {@link
 * SpeciesEvent} directly, none of which expose a public no-arg constructor. Gson's default
 * behavior for such a type (no registered {@code InstanceCreator}, no accessible no-arg
 * constructor) is to allocate the instance without invoking any constructor at all and populate
 * its fields via reflection — well-established, documented Gson behavior (not a hack), and
 * correct here specifically because none of those classes have constructor-enforced invariants
 * beyond "these are the field values" (see each class's own validation, which lives elsewhere —
 * e.g. {@code GeneDef}'s range checks — for types that actually need it).
 */
public final class WorldSave {

    public SimConfig config;
    public long tick;
    public long stateHash;
    public Rng.RngState rngState;
    public long nextFishId;

    public List<FishRecord> fish;
    public double[] algaeEnergy;
    public int algaeGridWidth;
    public int algaeGridHeight;

    /** Barrier id -> active, capturing any runtime toggles (SPEC.md §4.9 vicariance events) beyond the config's own starting values. */
    public Map<String, Boolean> barrierActiveStates = new LinkedHashMap<>();

    public List<Species> species;
    public List<SpeciesEvent> speciesEvents;
    public boolean speciesHasReclustered;

    /** The accumulated climate-shift offset directly affects future temperature (SPEC.md §4.9), so it must be captured/restored exactly, same reasoning as {@link Rng.RngState}. */
    public double climateShiftAccumulated;
    public List<EnvironmentalEvent> environmentalEvents;

    public static final class FishRecord {
        public long fishId;
        public double x;
        public double y;
        public double vx;
        public double vy;
        public double wanderAngle;
        public double energy;
        public long age;
        public Genome genome;
        public long parentAId;
        public long parentBId;
        public int generation;
        public int speciesId;
        public int birthSpeciesId;
        public int killCount;
        public int childrenCount;
        public NeuralBrain brain;
    }
}
