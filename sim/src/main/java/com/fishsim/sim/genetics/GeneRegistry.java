package com.fishsim.sim.genetics;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Ordered collection of {@link GeneDef}s; a gene's position here is its index into every
 * {@code Genome}'s value array (SPEC.md §5.1). Registration order is fixed at construction
 * (a plain list, not iteration over a hash-based collection), so genome layout is deterministic.
 *
 * Generic code (the inspector, stats, mutation) should iterate {@link #genes()} rather than
 * knowing gene ids; code that expresses a specific gene's effect on the fish looks it up by
 * index once via {@link #indexOf} — see {@link #STANDARD} and the {@code *_INDEX} constants for
 * the set sim code currently expresses.
 */
public final class GeneRegistry {

    private final List<GeneDef> genes = new ArrayList<>();
    private final Map<String, Integer> indexById = new HashMap<>();

    public int register(GeneDef def) {
        if (indexById.containsKey(def.id)) {
            throw new IllegalArgumentException("duplicate gene id: " + def.id);
        }
        int index = genes.size();
        genes.add(def);
        indexById.put(def.id, index);
        return index;
    }

    public int indexOf(String id) {
        Integer index = indexById.get(id);
        if (index == null) {
            throw new IllegalArgumentException("unknown gene id: " + id);
        }
        return index;
    }

    public GeneDef get(int index) {
        return genes.get(index);
    }

    public int size() {
        return genes.size();
    }

    public List<GeneDef> genes() {
        return Collections.unmodifiableList(genes);
    }

    public float[] defaults() {
        float[] values = new float[genes.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = genes.get(i).defaultValue;
        }
        return values;
    }

    // --- Milestone 3 starting gene set (SPEC.md §5.3). Registered in a fixed order so their
    // indices below are stable. More genes will be added (and this list extended) in later
    // milestones without disturbing these indices, since new genes are always appended. ---

    public static final GeneRegistry STANDARD = new GeneRegistry();

    public static final int BODY_LENGTH_INDEX = STANDARD.register(new GeneDef(
        "bodyLength", "Body Length", "morphology",
        0.4f, 2.5f, 1.0f, 0.08f,
        "Adult body mass (SPEC.md §4.3 uses mass in the metabolism/movement-cost formulas). "
            + "Bigger fish cost more energy at rest and per unit of speed."));

    public static final int BODY_HUE_INDEX = STANDARD.register(new GeneDef(
        "bodyHue", "Body Hue", "morphology",
        0f, 1f, 0.55f, 0.05f,
        "Hue fraction [0,1] used for procedural rendering color. Purely cosmetic for now; "
            + "camouflage/signaling costs arrive with biomes (Milestone 5) and predation (Milestone 6)."));

    public static final int METABOLISM_RATE_INDEX = STANDARD.register(new GeneDef(
        "metabolismRate", "Metabolism Rate", "physiology",
        0.003f, 0.03f, 0.01f, 0.002f,
        "Basal metabolism per tick = metabolismRate * mass^0.75. Costs energy every tick, but "
            + "also scales max speed/acceleration (SPEC.md §5.3: \"faster energy use, faster ... "
            + "movement\") relative to this gene's default, so a high-metabolism fish swims "
            + "faster at a real energy cost, not just a cost (Milestone 4)."));

    /** metabolismRate's default, used to express its speed-multiplier upside (see {@link com.fishsim.sim.fish.FishPopulation}). */
    public static final float METABOLISM_RATE_DEFAULT = 0.01f;

    public static final int CLUTCH_SIZE_INDEX = STANDARD.register(new GeneDef(
        "clutchSize", "Clutch Size", "reproduction",
        1f, 6f, 2f, 0.5f,
        "Offspring produced per reproduction event (rounded to the nearest integer). More "
            + "offspring means less energy invested in each one (egg energy is spent per child)."));

    public static final int EGG_ENERGY_INDEX = STANDARD.register(new GeneDef(
        "eggEnergy", "Egg Energy", "reproduction",
        1f, 10f, 4f, 0.5f,
        "Energy given to each offspring at birth, paid by the parent. Higher means stronger "
            + "offspring but fewer of them fit in one reproduction event's energy budget."));

    public static final int REPRODUCTION_ENERGY_THRESHOLD_INDEX = STANDARD.register(new GeneDef(
        "reproductionEnergyThreshold", "Reproduction Energy Threshold", "reproduction",
        5f, 50f, 15f, 2f,
        "Minimum energy a fish must have stored before it reproduces. Low means breeding often "
            + "but risking its own survival; high means waiting for a energy surplus that may "
            + "never come."));

    public GeneRegistry() {
    }
}
