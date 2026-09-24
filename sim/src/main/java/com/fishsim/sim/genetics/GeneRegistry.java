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
        "Hue fraction [0,1] used for procedural rendering color. Since Milestone 6, also "
            + "camouflage: contrast against the local biome's backgroundHue affects how easily a "
            + "predator notices this fish (SPEC.md §4.8) — blending in helps, but there's no "
            + "single safest hue since biomes differ, and predators' preyColorPreference genes "
            + "can drift to expect whatever hue is locally common anyway."));

    public static final int METABOLISM_RATE_INDEX = STANDARD.register(new GeneDef(
        "metabolismRate", "Metabolism Rate", "physiology",
        0.003f, 0.03f, 0.01f, 0.002f,
        "Basal metabolism per tick = metabolismRate * mass^0.75. Costs energy every tick, but "
            + "also scales max speed/acceleration (SPEC.md §5.3: \"faster energy use, faster ... "
            + "movement\") relative to this gene's default, so a high-metabolism fish swims "
            + "faster at a real energy cost, not just a cost (Milestone 4)."));

    /** metabolismRate's default, used to express its speed-multiplier upside (see {@link com.fishsim.sim.fish.FishPopulation}). */
    public static final float METABOLISM_RATE_DEFAULT = 0.01f;

    public static final int OPTIMAL_TEMPERATURE_INDEX = STANDARD.register(new GeneDef(
        "optimalTemperature", "Optimal Temperature", "physiology",
        0f, 30f, 15f, 1.5f,
        "Preferred temperature (SPEC.md §4.9/§5.3); the environment's temperature comes from a "
            + "fish's biome and depth. A penalty grows with distance from this value beyond "
            + "temperatureTolerance. No single value is optimal everywhere the world's gradient "
            + "and biomes cover, so this gene creates real spatial selection pressure "
            + "(Milestone 5) rather than converging on one value."));

    public static final int TEMPERATURE_TOLERANCE_INDEX = STANDARD.register(new GeneDef(
        "temperatureTolerance", "Temperature Tolerance", "physiology",
        1f, 15f, 5f, 1f,
        "Half-width of the penalty-free zone around optimalTemperature. Wider tolerance survives "
            + "a bigger temperature range, but costs a small constant metabolic tax scaled by "
            + "this gene (maintaining broader physiological machinery isn't free) even when "
            + "already at the optimum — otherwise it would have no downside and just max out."));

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

    public static final int SEXUAL_REPRODUCTION_TENDENCY_INDEX = STANDARD.register(new GeneDef(
        "sexualReproductionTendency", "Sexual Reproduction Tendency", "reproduction",
        0f, 1f, 0.5f, 0.1f,
        "Probability (per reproduction event, SPEC.md §4.7) of attempting sexual reproduction "
            + "(find a compatible, willing mate, crossover their genomes, then mutate) instead of "
            + "asexual (clone self, then mutate). Asexual always succeeds; sexual can fail to "
            + "find a mate and skip the reproduction attempt entirely (SPEC.md §5.3: \"asexual = "
            + "fast, less variation\") — the cost of leaning sexual is real but only shows up "
            + "when mates are scarce, not as a flat energy tax."));

    public static final int MATE_PREFERENCE_HUE_INDEX = STANDARD.register(new GeneDef(
        "matePreferenceHue", "Mate Preference Hue", "reproduction",
        0f, 1f, 0.55f, 0.1f,
        "Hue [0,1] this fish prefers in a mate (SPEC.md §4.7: assortative mating, \"critical for "
            + "sympatric speciation\"). A candidate mate whose bodyHue is too far from this is "
            + "rejected even if otherwise compatible — see matePreferenceStrength for how far is "
            + "too far."));

    public static final int MATE_PREFERENCE_STRENGTH_INDEX = STANDARD.register(new GeneDef(
        "matePreferenceStrength", "Mate Preference Strength", "reproduction",
        0f, 1f, 0.3f, 0.1f,
        "Pickiness: how narrow the acceptable range around matePreferenceHue is. SPEC.md §5.3's "
            + "listed cost is exactly what this models — \"mating delays\" — a pickier fish "
            + "rejects more candidates and so more often fails to find a mate this tick, not a "
            + "direct energy cost."));

    // --- Milestone 6 predation gene set (SPEC.md §4.8). "Predators are not a separate class" -
    // every fish carries these; dietPosition near 0 makes the rest mostly moot in practice. ---

    public static final int DIET_POSITION_INDEX = STANDARD.register(new GeneDef(
        "dietPosition", "Diet Position", "diet",
        0f, 1f, 0.15f, 0.05f,
        "0 = herbivore, 1 = carnivore. Splits digestion efficiency between plant and meat "
            + "(plantEff = digestionEfficiency*(1-diet), meatEff = digestionEfficiency*diet) and "
            + "gates hunting (SPEC.md §4.8: \"generalists are mediocre at both\"). Starts "
            + "herbivore-leaning since only plant food exists at world start; carnivory has to "
            + "be worth evolving into once there's prey."));

    public static final int MOUTH_SIZE_INDEX = STANDARD.register(new GeneDef(
        "mouthSize", "Mouth Size", "diet",
        0.2f, 1.5f, 0.5f, 0.1f,
        "Max prey mass this fish can attack, as a ratio of its own mass (SPEC.md §4.8: attack "
            + "possible only if preyMass <= mouthSize * attackerMass). No direct energy cost — "
            + "the cost is opportunity: a mouth sized for big prey is wasted on a diet of small "
            + "or no prey, and mouthSize doesn't help plant-eating at all."));

    public static final int JAW_STRENGTH_INDEX = STANDARD.register(new GeneDef(
        "jawStrength", "Jaw Strength", "diet",
        0f, 1f, 0.2f, 0.05f,
        "Raises catch probability against armored prey (SPEC.md §4.8: jaw strength vs. prey "
            + "armor). Costs a small constant energy tax every tick, win or lose, whether or not "
            + "this fish hunts (maintaining a crushing bite is metabolically expensive tissue, "
            + "SPEC.md §5.3's morphology-cost pattern) — see jawStrengthUpkeepCoefficient."));

    public static final int ARMOR_INDEX = STANDARD.register(new GeneDef(
        "armor", "Armor", "morphology",
        0f, 1f, 0.05f, 0.05f,
        "Reduces a predator's catch probability against this fish (SPEC.md §4.8). Costs: "
            + "counted as extra effective mass in the movement-cost formula only (heavier, "
            + "slower to accelerate) without adding to actual body mass/eating-rate, so it's a "
            + "pure mobility tax, not a way to also eat more."));

    public static final int SPINES_INDEX = STANDARD.register(new GeneDef(
        "spines", "Spines", "morphology",
        0f, 1f, 0.05f, 0.05f,
        "Also reduces a predator's catch probability (SPEC.md §4.8: \"can injure or deter\"), "
            + "on top of armor. Costs a small constant energy tax every tick, same reasoning as "
            + "jawStrength — maintaining defensive structures isn't free even when not attacked."));

    public static final int TOXICITY_INDEX = STANDARD.register(new GeneDef(
        "toxicity", "Toxicity", "physiology",
        0f, 1f, 0.05f, 0.05f,
        "Damages an attacker that successfully catches and eats this fish (SPEC.md §4.8), "
            + "proportional to this value. Costs a significant constant energy tax every tick "
            + "(SPEC.md §5.3: \"significant energy cost\") — producing/storing toxin isn't free "
            + "just because it hasn't been used."));

    public static final int PREY_COLOR_PREFERENCE_INDEX = STANDARD.register(new GeneDef(
        "preyColorPreference", "Prey Color Preference", "diet",
        0f, 1f, 0.55f, 0.1f,
        "Hue [0,1] this fish's hunting 'search image' is tuned to; prey whose bodyHue is close "
            + "to this are more likely to be noticed (on top of camouflage contrast against the "
            + "background). Mirrors matePreferenceHue's cost pattern (a preference, not an "
            + "ability): tuning to one hue means missing prey of other hues, not a free upgrade. "
            + "Drifts by ordinary mutation like any other gene, so a population's preference can "
            + "track whatever prey hue is locally abundant as a selection outcome, and prey can "
            + "in turn evolve away from whatever hue predators currently expect (user-requested, "
            + "see SPEC.md's Milestone 6 ideas note)."));

    // --- Milestone 11 (SPEC.md §5.3 "Behavior" — the first genes in that category; wander/seek-
    // food/separation are still uniform FishConfig weights, not per-fish genes, unchanged). ---

    public static final int SCHOOLING_COHESION_INDEX = STANDARD.register(new GeneDef(
        "schoolingCohesion", "Schooling Cohesion", "behavior",
        0f, 1f, 0f, 0.1f,
        "Pull toward the centroid of nearby same-species neighbors (SPEC.md §4.6 Stage 1: "
            + "\"school (cohesion/alignment/separation)\" — separation has existed since Milestone "
            + "2; this and schoolingAlignment are the first genes for the other two). Defaults to "
            + "0 (no pull) like several other not-yet-evolved-into genes (dietPosition, toxicity, "
            + "armor, spines) — schooling has to be worth evolving, not assumed. Cost: SPEC.md "
            + "§5.3's \"competition for food within the school\" isn't a bolted-on tax — clustering "
            + "tighter around neighbors means more fish drawing on the same local algae cells, an "
            + "emergent cost from the existing food economy, the same way WorldSelectionTest "
            + "measures tradeoffs rather than asserting them (see docs/DECISIONS.md)."));

    public static final int SCHOOLING_ALIGNMENT_INDEX = STANDARD.register(new GeneDef(
        "schoolingAlignment", "Schooling Alignment", "behavior",
        0f, 1f, 0f, 0.1f,
        "Steer toward the average heading of nearby same-species neighbors (SPEC.md §4.6 Stage "
            + "1). Also defaults to 0. Cost: SPEC.md §5.3's \"less individual flexibility\" — "
            + "matching the group's heading pulls a fish away from where its own wander/seek-food "
            + "forces would otherwise take it, an emergent opportunity cost rather than a direct "
            + "energy tax."));

    // --- Milestone 12 (SPEC.md §5.3 Reproduction: "Maturity age / size"). ---

    public static final int MATURITY_AGE_INDEX = STANDARD.register(new GeneDef(
        "maturityAge", "Maturity Age", "reproduction",
        0f, 3000f, 0f, 150f,
        "Minimum age (ticks) before this fish can reproduce at all (SPEC.md §5.3: \"when "
            + "reproduction starts\") — an additional gate in FishSystem.reproduce(), checked "
            + "before the existing reproductionEnergyThreshold gate. Defaults to 0 (no minimum, "
            + "matching the population's behavior before this gene existed) rather than a "
            + "'typical' nonzero value, specifically so it doesn't retroactively change how fast "
            + "an otherwise-unrelated test's fish reproduce. Cost (SPEC.md §5.3: \"early = more "
            + "generations, weaker parents\"): since bodyLength/mass are fixed at birth (no growth "
            + "model — see docs/GENES.md's known simplifications), 'weaker parents' can't literally "
            + "mean smaller offspring here, so the tradeoff is modeled directly instead of left "
            + "emergent — a fish genetically \"rushed\" toward early maturity (low maturityAge) "
            + "pays a permanent, small metabolic tax for its whole life (maturityAgeCostCoefficient "
            + "/ (maturityAge + maturityAgeCostFloor), so it never divides by zero at the default), "
            + "while a fish that waits longer to mature (high maturityAge) pays almost nothing "
            + "ongoing but risks dying of anything else — predation, starvation, old age — before "
            + "ever getting a single chance to reproduce, the same \"waiting for a surplus that may "
            + "never come\" cost reproductionEnergyThreshold's high end already has."));

    // --- Milestone 13 (SPEC.md §5.3 Senses: "Vision range" — the first gene in that category). ---

    public static final int VISION_RANGE_INDEX = STANDARD.register(new GeneDef(
        "visionRange", "Vision Range", "senses",
        0.4f, 2.5f, 1f, 0.15f,
        "Multiplier on how far this fish can see food while foraging in STEERING/HYBRID mode "
            + "(FishSystem.stepOneFish scales config.senseRadius by this gene before searching for "
            + "the best nearby algae cell). Defaults to 1.0 (neutral) rather than 0, because unlike "
            + "the Behavior-category genes (schoolingCohesion, etc.) there's no sensible 'off' value "
            + "for vision — a multiplier of 0 would make every fish blind, not just unevolved; 1.0 "
            + "instead reproduces the exact fixed sense radius every fish already used before this "
            + "gene existed, so it costs nothing and changes nothing for a default-gened population "
            + "(verified against the full test suite). Cost (SPEC.md §5.3 Senses: \"Energy cost\"): "
            + "only the portion of the range ABOVE the neutral default is taxed "
            + "(visionRangeCostCoefficient * max(0, visionRange - 1.0)), so keeping the default "
            + "remains completely free and only reaching FARTHER than baseline costs anything — "
            + "mirroring how eye size/vision range is described in SPEC.md as a pure upgrade with a "
            + "pure energy tax, not a two-sided tradeoff like most other genes here."));

    // --- Milestone 14 (SPEC.md §5.3 Behavior: "Flee distance" — the first real predator-avoidance
    // steering STEERING mode has; previously only the NEURAL brain's threat input could learn to
    // flee at all). ---

    public static final int FLEE_DISTANCE_INDEX = STANDARD.register(new GeneDef(
        "fleeDistance", "Flee Distance", "behavior",
        0f, 150f, 0f, 15f,
        "How far away (world units) this fish notices a threat — another fish whose mouthSize x "
            + "mass could eat it, the same predicate FishSystem.evaluateBrain already uses for the "
            + "NEURAL brain's threat input — and steers directly away from it (FishSystem.stepOneFish, "
            + "STEERING/HYBRID mode). Defaults to 0 (never notices/flees), the same 'hasn't evolved "
            + "this yet' default as schoolingCohesion/schoolingAlignment/dietPosition/toxicity/armor/"
            + "spines, so a default-gened population's steering is completely unchanged (verified "
            + "against the full test suite). Cost (SPEC.md §5.3: \"too early wastes feeding time\"): "
            + "fleeing and food-seeking are mutually exclusive within a tick — while fleeing, this "
            + "fish does not also run its seek-food logic that tick, so a larger fleeDistance means "
            + "noticing threats (and giving up a feeding opportunity) from farther away, even when "
            + "the threat was never actually going to catch it. An emergent cost from the existing "
            + "food economy, not a bolted-on tax, the same pattern schoolingCohesion/Alignment use."));

    // --- Milestone 15 (SPEC.md §5.3 Behavior: "Aggression"). ---

    public static final int AGGRESSION_INDEX = STANDARD.register(new GeneDef(
        "aggression", "Aggression", "behavior",
        0f, 1f, 0.7f, 0.1f,
        "Per-tick probability (SPEC.md §5.3: \"likelihood to attack/chase\") that a hunting-capable "
            + "fish (diet >= minCarnivoryToHunt) actually commits to an attack attempt this tick, "
            + "checked in FishSystem.predate() before attemptAttack() — in NEURAL/HYBRID mode, this "
            + "is an additional filter on top of the brain's own attackGateThreshold decision, not a "
            + "replacement for it. Defaults to 0.7 rather than 0 or 1: unlike this session's more "
            + "recent Behavior genes (schoolingCohesion/Alignment, fleeDistance), there's no existing "
            + "test whose timing/threshold depends on predation being either always-on or always-off, "
            + "so a genuine mid-range 'typical' default was safe here — the same kind of default "
            + "dietPosition/matePreferenceHue/jawStrength have used since Milestone 4-7. Cost (SPEC.md "
            + "§5.3: \"energy spent, injury risk\"): attemptAttack() now charges "
            + "attackAttemptEnergyCost the moment a predator actually lunges at a detected target "
            + "(win or lose — SPEC's \"energy spent\"), plus failedAttackInjuryCost specifically when "
            + "the prey escapes the catchChance roll (SPEC's \"injury risk\" — a fought-back-against "
            + "or wasted-effort penalty, mirroring how toxicityDamage already hits a successful "
            + "attacker in resolveKill). A more aggressive fish pays both costs more often in "
            + "exchange for more feeding opportunities taken, rather than paying nothing extra for "
            + "attacking every single opportunity for free."));

    // --- Milestone 16 (SPEC.md §5.3 Physiology: "Fat storage capacity"). ---

    public static final int FAT_STORAGE_CAPACITY_INDEX = STANDARD.register(new GeneDef(
        "fatStorageCapacity", "Fat Storage Capacity", "physiology",
        0.5f, 2f, 1f, 0.15f,
        "Multiplier on FishConfig.baseFatStorageCapacity (SPEC.md §5.3: \"survives famine\"): a "
            + "fish's energy is clamped to this cap (config.baseFatStorageCapacity * this gene) "
            + "every tick in FishSystem.stepOneFish and on a successful kill in resolveKill, so a "
            + "well-fed fish can only bank so much of a windfall before it's wasted rather than "
            + "stored. Defaults to 1.0 (the same one-sided-tax pattern visionRange uses, see its "
            + "own doc): baseFatStorageCapacity is set far above anything a fish plausibly "
            + "accumulates under the existing food economy, so the cap itself is a no-op for a "
            + "default-gened population, verified against the full test suite. Cost (SPEC.md §5.3: "
            + "\"heavier, slower\"): only the portion ABOVE the neutral default of 1.0 is taxed "
            + "(fatStorageCostCoefficient * max(0, fatStorageCapacity - 1.0)) — carrying a bigger "
            + "reserve than baseline costs a small ongoing metabolic upkeep even when that reserve "
            + "isn't full, the same 'staying at the default is free, only exceeding it costs "
            + "something' shape visionRange already established for this session's Senses gene."));

    // --- Milestone 17 (SPEC.md §5.3 Diet: "Prey size preference"). ---

    public static final int PREY_SIZE_PREFERENCE_INDEX = STANDARD.register(new GeneDef(
        "preySizePreference", "Prey Size Preference", "diet",
        0f, 1f, 0.5f, 0.15f,
        "Preferred prey mass, as a fraction [0,1] of this predator's own maxPreyMass ceiling "
            + "(mouthSize * mass) — 0 favors the smallest catchable prey, 1 favors prey right at the "
            + "mouth's own limit (SPEC.md §5.3: \"target small vs large prey\"). Feeds into "
            + "FishSystem.detectionChance the same way preyColorPreference already does: a candidate "
            + "whose relative size (its mass / this predator's maxPreyMass) is close to this gene's "
            + "value is more likely to be noticed, on top of camouflage contrast and color "
            + "preference. Defaults to 0.5 (no particular size bias) — the same kind of genuine "
            + "mid-range default preyColorPreference (0.55) and matePreferenceHue (0.55) already use, "
            + "not a zero-regression one; verified against the full test suite like aggression's "
            + "equally real default. Cost (SPEC.md §5.3: \"specialization\"): mirrors "
            + "preyColorPreference's own cost exactly — tuning detection toward one size means "
            + "missing prey of other sizes, not a free upgrade to notice everything equally well."));

    // --- Milestone 18 (SPEC.md §5.3 Behavior: "Preferred depth"). ---

    public static final int PREFERRED_DEPTH_INDEX = STANDARD.register(new GeneDef(
        "preferredDepth", "Preferred Depth", "behavior",
        0f, 1f, 0.5f, 0.1f,
        "Where in the world this fish tends to stay, as a fraction [0,1] of worldHeight (SPEC.md "
            + "§4.9: y=0 is the shallow/surface edge, y=worldHeight is the deep edge). "
            + "FishSystem.stepOneFish steers toward this depth with a constant-magnitude pull "
            + "(config.preferredDepthWeight, STEERING/HYBRID mode) alongside wander/seek-food, the "
            + "same grouping schoolingCohesion/Alignment and fleeDistance/food-seeking use. Defaults "
            + "to 0.5 (mid-water) — a genuine value, not a zero-regression one, the same kind of "
            + "default preySizePreference/preyColorPreference/matePreferenceHue already use; verified "
            + "against the full test suite. Cost (SPEC.md §5.3: \"environment-dependent\"): "
            + "deliberately not a direct tax — a fixed preferred depth is only ever as good as "
            + "whatever that depth's local temperature/food happen to be relative to this fish's own "
            + "optimalTemperature/dietPosition, so the cost is an emergent opportunity cost from the "
            + "existing environment gradient (Environment.temperatureAt, AlgaeGrid growth) rather "
            + "than a bolted-on number, the same pattern schoolingCohesion/Alignment's cost uses."));

    // --- Milestone 19 (SPEC.md §5.3 Behavior: "Territoriality"). ---

    public static final int TERRITORIALITY_INDEX = STANDARD.register(new GeneDef(
        "territoriality", "Territoriality", "behavior",
        0f, 1f, 0f, 0.1f,
        "How aggressively this fish defends its immediate personal space against its own species "
            + "(SPEC.md §5.3: \"defends a home area\") — implemented as an extra repulsion force on "
            + "top of the ordinary separationWeight push, applied only to same-species neighbors "
            + "within the same already-queried separationRadius FishSystem.stepOneFish's separation "
            + "loop uses (Milestone 2), not a second spatial query or a remembered birth-location "
            + "'home' — a home *area* worth defending isn't really distinct from 'the space this "
            + "fish currently occupies' in a world with no burrows/nests (SPEC.md §5.3's own "
            + "'ideas to consider' list separately suggests burrowing as a future, distinct gene). "
            + "Defaults to 0 (no extra push beyond ordinary separation) — the same 'hasn't evolved "
            + "this yet' pattern schoolingCohesion/Alignment/fleeDistance use, verified against the "
            + "full test suite. Cost (SPEC.md §5.3: \"fights cost energy\"): territorialFightEnergyCost "
            + "is charged once per tick, scaled by this gene, but only when a same-species neighbor "
            + "was actually close enough to trigger the extra push that tick — no intruder, no fight, "
            + "no cost, an emergent-ish charge rather than a flat permanent tax."));

    // --- Milestone 20 (SPEC.md §5.3 Behavior: "Hunting style"). ---

    public static final int HUNTING_STYLE_INDEX = STANDARD.register(new GeneDef(
        "huntingStyle", "Hunting Style", "behavior",
        0f, 1f, 0f, 0.15f,
        "Ambush (0) vs. pursuit (1) hunting (SPEC.md §5.3). A hunting-capable fish (diet >= "
            + "minCarnivoryToHunt) with huntingStyle > 0 actively steers toward the nearest "
            + "catchable candidate within huntRadius (FishSystem.stepOneFish, STEERING/HYBRID mode) "
            + "instead of only attacking whatever wanders into range on its own — the first active "
            + "hunting movement this simulation has ever had; predation itself (attemptAttack's "
            + "detection/catch rolls) is unchanged regardless of this gene. Defaults to 0 (pure "
            + "ambush: stay put and wait, exactly the predation behavior every fish already had "
            + "before this gene existed), the same zero-regression pattern fleeDistance/"
            + "schoolingCohesion use — verified against the full test suite. Cost (SPEC.md §5.3: "
            + "\"ambush needs camouflage; pursuit needs speed\"): not a direct tax — closing distance "
            + "on prey means covering ground, so a pursuing fish pays the same movementCost formula "
            + "every fish already pays for moving at all (speed² × mass), an emergent cost from the "
            + "existing physics rather than a bolted-on number. The other half of SPEC's framing "
            + "(pursuit needs speed) is likewise emergent, not enforced: a pursuing fish with low "
            + "metabolismRate (and so a low speedMultiplier, see FishSystem's speed-cap logic) closes "
            + "distance slower without actually catching more prey for its trouble, while a high-"
            + "metabolism pursuer closes distance faster — the gene doesn't require speed to pursue, "
            + "it's just that pursuing without it accomplishes comparatively little."));

    // --- Milestone 21 (SPEC.md §5.3 Behavior: "Activity cycle"). ---

    public static final int ACTIVITY_CYCLE_INDEX = STANDARD.register(new GeneDef(
        "activityCycle", "Activity Cycle", "behavior",
        0f, 1f, 1f, 0.15f,
        "Preferred light level [0,1] — 0 favors darkness (nocturnal), 1 favors full brightness "
            + "(diurnal), SPEC.md §5.3: \"diurnal vs nocturnal (needs day/night cycle)\". Compared "
            + "every tick against Environment.lightAt(px,py) (clamped to [0,1]), which now actually "
            + "varies over time when EventsConfig.dayNightEnabled is set (Milestone 21's own "
            + "addition — a sin-based light multiplier in EventScheduler, the same shape seasons "
            + "already use, just on a much shorter period) on top of its existing static depth "
            + "attenuation. Defaults to 1.0, which exactly matches this simulation's light level at "
            + "the surface (y=0) with day/night disabled — every fish's starting condition — so the "
            + "default costs nothing there, the same 'default matches the unmodified baseline "
            + "exactly' property optimalTemperature (default 15, matching the default biome's own "
            + "temperature at y=0) already established back in Milestone 4. Cost (SPEC.md §5.3: "
            + "\"matches or mismatches sense genes\" — read here as a general cost of activity at "
            + "the wrong time, not a literal rewire of vision/detection formulas): "
            + "activityCycleCostCoefficient * |lightAt01 - activityCycle| * dt, a small tax that "
            + "grows with depth even at the gene's own default (light dims with depth the same way "
            + "temperature drops with it) and grows further whenever a day/night cycle is active and "
            + "this fish's schedule doesn't match the current light level."));

    // --- Milestone 22 (SPEC.md §5.3 Behavior: "Parental care"). ---

    public static final int PARENTAL_CARE_INDEX = STANDARD.register(new GeneDef(
        "parentalCare", "Parental Care", "behavior",
        0f, 1f, 0f, 0.15f,
        "How much this parent invests in guarding its brood right after birth (SPEC.md §5.3: "
            + "\"guards eggs, raising survival\"). Modeled at the reproduction event itself in "
            + "FishSystem.reproduce() rather than as an ongoing per-tick guarding behavior state: "
            + "each offspring is born with parentalCareEnergyBonusPerOffspring * this gene of extra "
            + "starting energy on top of eggEnergy (a real, measurable survival boost — more energy "
            + "at birth means more ticks of basal metabolism survived before the first meal), and the "
            + "parent additionally pays a one-time parentalCareGuardingCost for the whole brood, on "
            + "top of the ordinary clutchSize * eggEnergy cost. An ongoing 'is this fish currently "
            + "guarding' state (mirroring wanderAngle's per-fish persistence) was considered and "
            + "rejected: it would have needed threading through FishPopulation's arrays and both "
            + "save/load DTOs, the exact multi-site surface that already produced a real bug once "
            + "this session (wanderAngle missing from WorldSave, Milestone 10) — see territoriality's "
            + "own doc for the identical reasoning. Defaults to 0 (no bonus, no extra cost — exactly "
            + "today's reproduction behavior), the same zero-regression pattern schoolingCohesion/"
            + "fleeDistance use. Cost (SPEC.md §5.3: \"parent can't feed while guarding\"): the "
            + "guarding cost is the direct stand-in for that lost feeding time, paid once per "
            + "reproduction event rather than modeled as literally skipping food-seeking ticks."));

    // --- Milestone 23 (SPEC.md §5.3 Senses: "Color discrimination"). ---

    public static final int COLOR_DISCRIMINATION_INDEX = STANDARD.register(new GeneDef(
        "colorDiscrimination", "Color Discrimination", "senses",
        0.5f, 2f, 1f, 0.15f,
        "Multiplier on how much a predator's camouflage-contrast detection term counts (SPEC.md "
            + "§5.3: \"see through camouflage\") — FishSystem.detectionChance's contrastDetectionWeight "
            + "* contrast term is scaled by this gene before being added in, alongside the existing "
            + "preyColorPreference/preySizePreference terms that same formula already uses. A low "
            + "value means a poorly-discriminating predator gets less benefit from a camouflage-"
            + "breaking prey (barely notices the contrast that a sharper-eyed predator would catch "
            + "immediately); a high value sharpens that same signal. Deliberately scoped to ONLY the "
            + "contrast term, not the whole detectionChance formula (see docs/DECISIONS.md) — the "
            + "preference/size-preference terms this session already tuned twice stay untouched. "
            + "Defaults to 1.0 (neutral, reproduces today's contrast weighting exactly), the same "
            + "one-sided-tax shape visionRange (Milestone 13) established for this category — "
            + "verified against the full test suite. Only the predator-detection half of SPEC's "
            + "'see through camouflage, judge mate colors' is implemented; the mate-judgment half is "
            + "left for docs/GENES.md's known simplifications, the same partial-implementation choice "
            + "maturityAge made for 'maturity age / size'. Cost (SPEC.md §5.3: \"energy cost\"): only "
            + "the portion ABOVE the neutral default is taxed (colorDiscriminationCostCoefficient * "
            + "max(0, colorDiscrimination - 1.0)) — staying at or below the default costs nothing."));

    // --- Milestone 24 (SPEC.md §5.3 Senses: "Lateral line sensitivity"). ---

    public static final int LATERAL_LINE_SENSITIVITY_INDEX = STANDARD.register(new GeneDef(
        "lateralLineSensitivity", "Lateral Line Sensitivity", "senses",
        0f, 1f, 0f, 0.15f,
        "Extends how far this fish's own fleeDistance gene can detect a threat (SPEC.md §5.3: "
            + "\"detect nearby movement in any light\") — FishSystem.stepOneFish adds "
            + "lateralLineRadiusBonus * this gene onto fleeDistance before calling nearestThreat, "
            + "rather than opening an independent detection channel that could trigger fleeing on "
            + "its own. 'In any light' is satisfied trivially: unlike visionRange/colorDiscrimination, "
            + "nothing about this bonus depends on Environment.lightAt at all. Only extends an "
            + "already-evolved flee radius — a fish with fleeDistance still at its own default of 0 "
            + "gets no benefit from any amount of lateralLineSensitivity, since nearestThreat is only "
            + "called at all when fleeDistance > 0 (see fleeDistance's own doc). Defaults to 0, so it "
            + "adds nothing when paired with fleeDistance's own zero default — verified against the "
            + "full test suite. Cost (SPEC.md §5.3: \"energy cost\"): lateralLineUpkeepCoefficient * "
            + "this gene, a constant per-tick tax paid whether or not a threat happens to be in range "
            + "to actually benefit from it this tick — the same upkeep-regardless-of-use pattern "
            + "jawStrength/spines/toxicity already use for their own sensory/defensive structures."));

    // --- Milestone 25 (SPEC.md §5.3 Senses: "Field of view"). ---

    public static final int FIELD_OF_VIEW_INDEX = STANDARD.register(new GeneDef(
        "fieldOfView", "Field Of View", "senses",
        0f, 1f, 1f, 0.15f,
        "Fraction [0,1] of a full circle this fish's threat-detection cone covers (SPEC.md §5.3: "
            + "\"wider awareness\"), centered on its current heading (velocity direction, falling "
            + "back to wanderAngle when nearly stationary — the same heading-derivation "
            + "evaluateBrain's NEURAL mode already uses). Only narrows FishSystem.nearestThreat's "
            + "candidates (fleeDistance's own detection, Milestone 14), not nearestPrey/huntingStyle's "
            + "— kept to the one pathway this gene most naturally pairs with (a prey animal's "
            + "situational awareness of danger), the same narrow-scope choice colorDiscrimination "
            + "made for detectionChance's contrast term alone. Defaults to 1.0 — a half-angle of "
            + "exactly pi, which can never exceed any possible angle difference, so the angular "
            + "filter is a structural no-op at the default (verified against the full test suite, "
            + "not merely assumed from the geometry). Cost (SPEC.md §5.3: \"lower acuity/range at "
            + "the edges\") is not an energy tax: fieldOfViewAcuityBonus scales a detection-RANGE "
            + "bonus that only a narrower cone receives (effectiveRadius = baseRadius * (1 + "
            + "fieldOfViewAcuityBonus * (1 - fieldOfView))), so wide awareness and long acuity are a "
            + "genuine two-sided tradeoff — a fish can have one or the other, not both — with the "
            + "default (full awareness, no range bonus) costing nothing extra, only trading away "
            + "what a narrower fish could have had instead."));

    // --- Milestone 26 (SPEC.md §5.3 Physiology: "Growth rate"). ---

    public static final int GROWTH_RATE_INDEX = STANDARD.register(new GeneDef(
        "growthRate", "Growth Rate", "physiology",
        0.5f, 2f, 1f, 0.15f,
        "Speed multiplier on how quickly a fish finishes its youth (SPEC.md §5.3: \"reach adult "
            + "size faster\") — FishSystem.stepOneFish charges a fading youth tax "
            + "(config.growthCostCoefficient at age 0, linearly down to 0 once age reaches "
            + "config.growthDurationTicks / this gene) rather than literally changing this fish's "
            + "mass over time. bodyLength/mass are fixed at birth in this codebase (see "
            + "docs/GENES.md's known simplifications) — a real growth curve would mean touching "
            + "FishPopulation's cached mass field and every call site that reads it (movement cost, "
            + "basal metabolism, eating rate, maxPreyMass, predation eligibility), a far larger and "
            + "riskier change than this gene's own scope justifies. The benefit ('reach adult size "
            + "faster') is represented as an opportunity cost instead: a fast-growing fish (high "
            + "growthRate) finishes paying the youth tax sooner, the same way finishing sooner would "
            + "free up energy if size genuinely increased over that period. Entirely opt-in: "
            + "config.growthDurationTicks defaults to 0, making the whole mechanic a structural "
            + "no-op (division by a zero-length growth period is guarded, not merely avoided by "
            + "luck) — the same 'off by default' pattern EventsConfig.seasonsEnabled/dayNightEnabled "
            + "already use for optional environmental mechanics, chosen here because charging every "
            + "newly-spawned fish in every existing test a real tax at any default growthRate value "
            + "would have meant re-verifying timing-sensitive assertions throughout the suite for a "
            + "gene whose other half (actual size change) isn't even implemented."));

    public GeneRegistry() {
    }
}
