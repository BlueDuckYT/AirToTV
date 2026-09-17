package com.fishsim.sim.fish;

import com.fishsim.sim.config.AlgaeConfig;
import com.fishsim.sim.config.BrainConfig;
import com.fishsim.sim.config.EnvironmentConfig;
import com.fishsim.sim.config.FishConfig;
import com.fishsim.sim.config.GeneticsConfig;
import com.fishsim.sim.ecology.AlgaeGrid;
import com.fishsim.sim.environment.BarrierSet;
import com.fishsim.sim.environment.Biome;
import com.fishsim.sim.environment.BiomeMap;
import com.fishsim.sim.environment.Environment;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.genetics.Genome;
import com.fishsim.sim.rng.Rng;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** SPEC.md §4.8: attacks, camouflage, toxicity, cannibalism penalty, corpses/detritus. */
class FishSystemPredationTest {

    private static final double WORLD_SIZE = 200.0;

    private static Environment neutralEnvironment() {
        EnvironmentConfig envConfig = new EnvironmentConfig();
        Biome biome = new Biome(envConfig.biomes.get(0));
        BiomeMap map = BiomeMap.uniform(biome, WORLD_SIZE, WORLD_SIZE);
        return new Environment(map, new BarrierSet(envConfig.barriers), envConfig);
    }

    private static Genome genomeWith(int geneIndex, float value) {
        float[] values = GeneRegistry.STANDARD.defaults();
        values[geneIndex] = value;
        return new Genome(values);
    }

    /** A carnivore genome with an overwhelming size/jaw advantage and guaranteed detection, so a catch is all but certain. */
    private static Genome apexPredatorGenome() {
        float[] values = GeneRegistry.STANDARD.defaults();
        values[GeneRegistry.DIET_POSITION_INDEX] = 1f;
        values[GeneRegistry.MOUTH_SIZE_INDEX] = 1.5f;
        values[GeneRegistry.JAW_STRENGTH_INDEX] = 1f;
        values[GeneRegistry.BODY_LENGTH_INDEX] = 2f;
        // aggression defaults to 0.7 (Milestone 15), not 1 — these tests want a guaranteed attack
        // attempt every tick, not an occasional skipped one.
        values[GeneRegistry.AGGRESSION_INDEX] = 1f;
        return new Genome(values);
    }

    private static Genome helplessPreyGenome() {
        float[] values = GeneRegistry.STANDARD.defaults();
        values[GeneRegistry.BODY_LENGTH_INDEX] = 0.4f;
        values[GeneRegistry.ARMOR_INDEX] = 0f;
        values[GeneRegistry.SPINES_INDEX] = 0f;
        values[GeneRegistry.TOXICITY_INDEX] = 0f;
        return new Genome(values);
    }

    @Test
    void hungryPredatorEatsSmallUnarmoredPreyAndGainsEnergy() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 0;
        algaeConfig.growthRate = 0;
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();

        FishConfig fishConfig = new FishConfig();
        fishConfig.maxAgeTicks = 1_000_000;
        fishConfig.baseDetectionChance = 1.0; // always notices
        fishConfig.contrastDetectionWeight = 0;
        fishConfig.preferenceDetectionWeight = 0;
        fishConfig.baseCatchChance = 1.0; // always catches once detected
        fishConfig.jawStrengthCatchWeight = 0;
        fishConfig.armorCatchWeight = 0;
        fishConfig.spinesCatchWeight = 0;
        fishConfig.speedAdvantageCatchWeight = 0;
        fishConfig.wanderWeight = 0; // no drifting apart before the first predation pass
        fishConfig.huntRadius = 50;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        FishPopulation fish = new FishPopulation(4);
        int predator = fish.spawn(100, 100, 10.0, apexPredatorGenome());
        int prey = fish.spawn(101, 100, 10.0, helplessPreyGenome());

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, 1);

        assertEquals(1, fish.count(), "prey should have been eaten");
        assertTrue(fish.energy(0) > 10.0, "predator should have gained energy from the kill: " + fish.energy(0));
        assertEquals(1, fish.killCount(0), "predator's cumulative killCount (SPEC.md §7.3 inspector) should record the kill");
    }

    @Test
    void toxicPreyDamagesTheAttackerOnASuccessfulCatch() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 0;
        algaeConfig.growthRate = 0;
        Environment environment = neutralEnvironment();

        FishConfig fishConfig = new FishConfig();
        fishConfig.maxAgeTicks = 1_000_000;
        fishConfig.baseDetectionChance = 1.0;
        fishConfig.contrastDetectionWeight = 0;
        fishConfig.preferenceDetectionWeight = 0;
        fishConfig.baseCatchChance = 1.0;
        fishConfig.jawStrengthCatchWeight = 0;
        fishConfig.armorCatchWeight = 0;
        fishConfig.spinesCatchWeight = 0;
        fishConfig.speedAdvantageCatchWeight = 0;
        fishConfig.wanderWeight = 0;
        fishConfig.huntRadius = 50;
        fishConfig.toxicityDamageCoefficient = 20.0;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        // Run twice: once against non-toxic prey, once against maximally toxic prey, same seed.
        double energyAfterNonToxic = runOneAttack(fishConfig, geneticsConfig, algaeConfig, environment,
            genomeWith(GeneRegistry.TOXICITY_INDEX, 0f));
        double energyAfterToxic = runOneAttack(fishConfig, geneticsConfig, algaeConfig, environment,
            genomeWith(GeneRegistry.TOXICITY_INDEX, 1f));

        assertTrue(energyAfterToxic < energyAfterNonToxic,
            "attacker should net less energy eating toxic prey: toxic=" + energyAfterToxic
                + " nonToxic=" + energyAfterNonToxic);
    }

    private static double runOneAttack(FishConfig fishConfig, GeneticsConfig geneticsConfig, AlgaeConfig algaeConfig,
                                        Environment environment, Genome preyGenome) {
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 10.0, apexPredatorGenome());
        fish.spawn(101, 100, 10.0, preyGenome);
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 1);
        return fish.energy(0);
    }

    @Test
    void wellArmoredPreyEscapesMoreOftenThanUnarmoredPrey() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 0;
        algaeConfig.growthRate = 0;
        Environment environment = neutralEnvironment();

        FishConfig fishConfig = new FishConfig();
        fishConfig.maxAgeTicks = 1_000_000;
        fishConfig.baseDetectionChance = 1.0;
        fishConfig.contrastDetectionWeight = 0;
        fishConfig.preferenceDetectionWeight = 0;
        fishConfig.baseCatchChance = 0.5;
        fishConfig.jawStrengthCatchWeight = 0;
        fishConfig.armorCatchWeight = 0.5; // max armor (1.0) cancels the base 0.5 catch chance entirely
        fishConfig.spinesCatchWeight = 0;
        fishConfig.speedAdvantageCatchWeight = 0;
        fishConfig.wanderWeight = 0;
        // Large relative to the 1-unit predator/prey gap, so the detection formula's distance
        // falloff is negligible here — this test isolates armor's effect on catch chance, not
        // detection distance.
        fishConfig.huntRadius = 5000;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        int survivedArmored = 0;
        int survivedUnarmored = 0;
        int trials = 200;
        for (int seed = 0; seed < trials; seed++) {
            survivedArmored += survivesOneAttack(fishConfig, geneticsConfig, algaeConfig, environment,
                genomeWith(GeneRegistry.ARMOR_INDEX, 1f), seed) ? 1 : 0;
            survivedUnarmored += survivesOneAttack(fishConfig, geneticsConfig, algaeConfig, environment,
                genomeWith(GeneRegistry.ARMOR_INDEX, 0f), seed) ? 1 : 0;
        }

        assertEquals(trials, survivedArmored, "max armor should cancel the catch chance entirely");
        // Expected ~50% survival from the 50% base catch chance alone; a generous margin below
        // that avoids flakiness from binomial variance while still clearly distinguishing this
        // from armored prey's 100% survival.
        assertTrue(survivedUnarmored < (int) (trials * 0.7),
            "unarmored prey should be caught noticeably more often than armored prey: survived "
                + survivedUnarmored + "/" + trials);
    }

    private static boolean survivesOneAttack(FishConfig fishConfig, GeneticsConfig geneticsConfig, AlgaeConfig algaeConfig,
                                              Environment environment, Genome preyGenome, int seed) {
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 10.0, apexPredatorGenome());
        fish.spawn(101, 100, 10.0, preyGenome);
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(seed), 1.0 / 30.0, 1);
        return fish.count() == 2;
    }

    @Test
    void tooLargePreyCannotBeAttacked() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 0;
        algaeConfig.growthRate = 0;
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();

        FishConfig fishConfig = new FishConfig();
        fishConfig.maxAgeTicks = 1_000_000;
        fishConfig.baseDetectionChance = 1.0;
        fishConfig.baseCatchChance = 1.0;
        fishConfig.wanderWeight = 0;
        fishConfig.huntRadius = 50;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] smallMouthPredator = GeneRegistry.STANDARD.defaults();
        smallMouthPredator[GeneRegistry.DIET_POSITION_INDEX] = 1f;
        smallMouthPredator[GeneRegistry.MOUTH_SIZE_INDEX] = 0.2f; // can only eat much smaller prey
        smallMouthPredator[GeneRegistry.BODY_LENGTH_INDEX] = 1f;

        float[] bigPrey = GeneRegistry.STANDARD.defaults();
        bigPrey[GeneRegistry.BODY_LENGTH_INDEX] = 2f; // 2.0 > 0.2*1.0 mouth limit
        // The registry default dietPosition (0.15) clears minCarnivoryToHunt (0.1) - without
        // this, "bigPrey" would itself hunt and eat the smaller "predator" (1.0 mass fits within
        // bigPrey's own default mouthSize*mass = 0.5*2.0 = 1.0), which is exactly backwards from
        // what this test is checking.
        bigPrey[GeneRegistry.DIET_POSITION_INDEX] = 0f;

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 10.0, new Genome(smallMouthPredator));
        fish.spawn(101, 100, 10.0, new Genome(bigPrey));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, 1);

        assertEquals(2, fish.count(), "prey too big for the predator's mouth should be untouched");
    }

    @Test
    void cannibalismReducesEnergyGainedComparedToDistantPrey() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 0;
        algaeConfig.growthRate = 0;
        Environment environment = neutralEnvironment();

        FishConfig fishConfig = new FishConfig();
        fishConfig.maxAgeTicks = 1_000_000;
        fishConfig.baseDetectionChance = 1.0;
        fishConfig.contrastDetectionWeight = 0;
        fishConfig.preferenceDetectionWeight = 0;
        fishConfig.baseCatchChance = 1.0;
        fishConfig.jawStrengthCatchWeight = 0;
        fishConfig.armorCatchWeight = 0;
        fishConfig.spinesCatchWeight = 0;
        fishConfig.speedAdvantageCatchWeight = 0;
        fishConfig.wanderWeight = 0;
        fishConfig.huntRadius = 50;
        fishConfig.cannibalismEnergyMultiplier = 0.3;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        float[] predatorGenes = GeneRegistry.STANDARD.defaults();
        predatorGenes[GeneRegistry.DIET_POSITION_INDEX] = 1f;
        predatorGenes[GeneRegistry.MOUTH_SIZE_INDEX] = 1.5f;

        // Cannibalism case: prey shares the predator's own distinctive genes (cloned from
        // predatorGenes, not the registry defaults) and differs only in bodyLength (small enough
        // to fit the mouth) — genuinely genetically close to the predator, not just "default".
        float[] closeRelativePrey = predatorGenes.clone();
        closeRelativePrey[GeneRegistry.BODY_LENGTH_INDEX] = 0.6f;

        double cannibalGain = runAndGetEnergyGain(fishConfig, geneticsConfig, algaeConfig, environment,
            new Genome(predatorGenes), new Genome(closeRelativePrey));

        // Distant case: same prey mass, but diverges from the predator on many other genes too.
        float[] distantPrey = predatorGenes.clone();
        distantPrey[GeneRegistry.BODY_LENGTH_INDEX] = 0.6f;
        distantPrey[GeneRegistry.DIET_POSITION_INDEX] = 0f;
        distantPrey[GeneRegistry.MOUTH_SIZE_INDEX] = 0.5f;
        distantPrey[GeneRegistry.METABOLISM_RATE_INDEX] = 0.03f;
        distantPrey[GeneRegistry.OPTIMAL_TEMPERATURE_INDEX] = 30f;
        distantPrey[GeneRegistry.TEMPERATURE_TOLERANCE_INDEX] = 15f;
        distantPrey[GeneRegistry.CLUTCH_SIZE_INDEX] = 6f;
        distantPrey[GeneRegistry.EGG_ENERGY_INDEX] = 10f;
        distantPrey[GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX] = 50f;
        distantPrey[GeneRegistry.BODY_HUE_INDEX] = 0f;

        double distantGain = runAndGetEnergyGain(fishConfig, geneticsConfig, algaeConfig, environment,
            new Genome(predatorGenes), new Genome(distantPrey));

        assertTrue(cannibalGain < distantGain,
            "cannibalism should yield less net energy than eating a distant relative: cannibal="
                + cannibalGain + " distant=" + distantGain);
    }

    private static double runAndGetEnergyGain(FishConfig fishConfig, GeneticsConfig geneticsConfig, AlgaeConfig algaeConfig,
                                               Environment environment, Genome predatorGenome, Genome preyGenome) {
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, 10.0, predatorGenome);
        fish.spawn(101, 100, 10.0, preyGenome);
        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 1);
        return fish.energy(0) - 10.0;
    }

    @Test
    void deathByStarvationReturnsEnergyToAlgaeAsDetritus() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 0;
        algaeConfig.growthRate = 0;
        algaeConfig.maxEnergyPerCell = 1000.0;
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();

        FishConfig fishConfig = new FishConfig();
        fishConfig.startingEnergy = 0.5; // will starve almost immediately
        fishConfig.wanderWeight = 0;
        fishConfig.corpseReturnFraction = 1.0;
        GeneticsConfig geneticsConfig = new GeneticsConfig();

        FishPopulation fish = new FishPopulation(4);
        fish.spawn(100, 100, fishConfig.startingEnergy, Genome.defaults(GeneRegistry.STANDARD));

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        Rng rng = new Rng(1);

        double algaeBefore = algae.totalEnergy();
        int tick = 0;
        // Basal metabolism alone is a tiny per-tick drain (~0.0003 at default metabolismRate),
        // so 0.5 starting energy takes on the order of 1500 ticks to reach zero; give it margin.
        while (fish.count() > 0 && tick < 3000) {
            system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), rng, 1.0 / 30.0, 1);
            tick++;
        }

        assertEquals(0, fish.count());
        assertTrue(algae.totalEnergy() > algaeBefore,
            "dead fish's body mass value should have been returned as detritus: before=" + algaeBefore
                + " after=" + algae.totalEnergy());
    }

    /**
     * SPEC.md §10 performance cap: a predator in a dense cluster only examines
     * {@code maxHuntCandidatesPerAttempt} candidates, not every fish in range. Still hunts
     * successfully — the cap trades "guaranteed globally-best prey" for a bounded worst case,
     * not for "stops hunting entirely" (see docs/DECISIONS.md).
     */
    @Test
    void huntingStillSucceedsWhenCandidatesFarExceedTheCap() {
        AlgaeConfig algaeConfig = new AlgaeConfig();
        algaeConfig.initialFillFraction = 0;
        algaeConfig.growthRate = 0;
        AlgaeGrid algae = new AlgaeGrid(WORLD_SIZE, WORLD_SIZE, algaeConfig);
        Environment environment = neutralEnvironment();

        FishConfig fishConfig = new FishConfig();
        fishConfig.maxAgeTicks = 1_000_000;
        fishConfig.baseDetectionChance = 1.0;
        fishConfig.contrastDetectionWeight = 0;
        fishConfig.preferenceDetectionWeight = 0;
        fishConfig.baseCatchChance = 1.0;
        fishConfig.jawStrengthCatchWeight = 0;
        fishConfig.armorCatchWeight = 0;
        fishConfig.spinesCatchWeight = 0;
        fishConfig.speedAdvantageCatchWeight = 0;
        fishConfig.wanderWeight = 0;
        fishConfig.huntRadius = 100;
        fishConfig.maxHuntCandidatesPerAttempt = 3; // far fewer than the cluster below

        GeneticsConfig geneticsConfig = new GeneticsConfig();

        FishPopulation fish = new FishPopulation(64);
        int predator = fish.spawn(100, 100, 10.0, apexPredatorGenome());
        long predatorId = fish.fishId(predator);
        for (int i = 0; i < 50; i++) {
            fish.spawn(100 + (i % 10), 100 + (i / 10), 10.0, helplessPreyGenome()); // a dense cluster, all well within huntRadius
        }
        int countBefore = fish.count();

        FishSystem system = new FishSystem(WORLD_SIZE, WORLD_SIZE, fishConfig);
        system.step(fish, algae, algaeConfig, environment, fishConfig, geneticsConfig, new BrainConfig(), new Rng(1), 1.0 / 30.0, 1);

        assertEquals(countBefore - 1, fish.count(), "the predator should still land exactly one kill despite the cap");
        double predatorEnergyAfter = -1;
        for (int i = 0; i < fish.count(); i++) {
            if (fish.fishId(i) == predatorId) {
                predatorEnergyAfter = fish.energy(i);
                break;
            }
        }
        assertTrue(predatorEnergyAfter > 10.0, "the predator should have gained energy from the kill: " + predatorEnergyAfter);
    }
}
