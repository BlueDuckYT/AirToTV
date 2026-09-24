package com.fishsim.sim.fish;

import com.fishsim.sim.brain.NeuralBrain;
import com.fishsim.sim.config.AlgaeConfig;
import com.fishsim.sim.config.BrainConfig;
import com.fishsim.sim.config.FishConfig;
import com.fishsim.sim.config.GeneticsConfig;
import com.fishsim.sim.ecology.AlgaeGrid;
import com.fishsim.sim.environment.Environment;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.genetics.GeneticDistance;
import com.fishsim.sim.genetics.Genome;
import com.fishsim.sim.profiling.Phase;
import com.fishsim.sim.profiling.TickProfiler;
import com.fishsim.sim.rng.Rng;
import com.fishsim.sim.spatial.IntList;
import com.fishsim.sim.spatial.SpatialHash;

/**
 * Per-tick fish behavior: steering, movement physics, energy accounting, eating, aging, death,
 * reproduction, and predation (SPEC.md §4.1, §4.3, §4.4, §4.6, §4.7, §4.8). bodyLength and
 * metabolismRate are gene-driven and, as of Milestone 4, each carries both a cost and a modeled
 * benefit (see docs/DECISIONS.md) so selection has a real tradeoff to act on rather than a
 * one-directional pressure. As of Milestone 5, the {@link Environment} (biome, depth gradient,
 * barriers, SPEC.md §4.9) also shapes movement (current, barrier collision) and energy
 * (temperature penalty). As of Milestone 6, "predators are not a separate class" (SPEC.md §4.8):
 * any fish with enough dietPosition can attack any other fish small enough for its mouth.
 *
 * As of Milestone 9, {@code brainConfig.mode} (SPEC.md §4.6) picks between three behavior sources:
 * {@code STEERING} (the original gene-weighted wander/seek-food/separation forces, completely
 * unchanged — the default, so every pre-Milestone-9 config and test keeps its exact prior
 * behavior), {@code NEURAL} (a small evolvable feedforward network, {@link NeuralBrain}, fully
 * replaces wander/seek-food with its own turn/thrust output), and {@code HYBRID} (steering forces
 * plus NN modulation: a rotation nudge, a magnitude scale, and a new schooling-cohesion force
 * driven by the network's "schooling urge" output). Fish-fish separation (SPEC.md §4.3's
 * "collisions can be soft separation only") runs in every mode — it's a physical personal-space
 * constraint, not an optional steering choice (see docs/DECISIONS.md).
 */
public final class FishSystem {

    private final double worldWidth;
    private final double worldHeight;
    private final SpatialHash spatialHash;
    private final IntList neighborBuffer = new IntList();
    private final TickProfiler profiler;

    // Reused instead of allocating a tuple/array to return (targetCellX, targetCellY) from
    // findBestFoodCell each fish, every tick.
    private int bestFoodCellX;
    private int bestFoodCellY;

    public FishSystem(double worldWidth, double worldHeight, FishConfig config) {
        this(worldWidth, worldHeight, config, new TickProfiler());
    }

    /** @param profiler shared with {@code World} (SPEC.md §10) so one profiler overlay can show every phase together — see {@link TickProfiler}'s class doc. */
    public FishSystem(double worldWidth, double worldHeight, FishConfig config, TickProfiler profiler) {
        this.worldWidth = worldWidth;
        this.worldHeight = worldHeight;
        this.spatialHash = new SpatialHash(worldWidth, worldHeight, config.spatialCellSize);
        this.profiler = profiler;
    }

    public void step(FishPopulation fish, AlgaeGrid algae, AlgaeConfig algaeConfig, Environment environment,
                      FishConfig config, GeneticsConfig geneticsConfig, BrainConfig brainConfig, Rng rng,
                      double tickSeconds, long tick) {
        rebuildSpatialHash(fish);
        int senseCellRadius = Math.max(1, (int) Math.ceil(config.senseRadius / algae.cellSize()));

        // Backward iteration lets a death swap-remove the current slot safely: the fish swapped
        // into slot i (from the current last-alive slot) is always one we've already visited
        // this tick, so nothing is skipped or double-processed.
        long t0 = System.nanoTime();
        for (int i = fish.count() - 1; i >= 0; i--) {
            stepOneFish(i, fish, algae, algaeConfig, environment, config, brainConfig, rng, tickSeconds, senseCellRadius, tick);
        }
        profiler.record(Phase.FISH_MOVEMENT, System.nanoTime() - t0);

        // Separate pass, over the post-death population only: a fish that died this tick can't
        // reproduce, and newborns (appended past the pre-reproduction count) don't reproduce
        // again in the same tick they're born.
        t0 = System.nanoTime();
        reproduce(fish, algae, environment, config, geneticsConfig, brainConfig, senseCellRadius, tick, rng);
        profiler.record(Phase.REPRODUCTION, System.nanoTime() - t0);

        // Predation (SPEC.md §4.8): a third pass, over the post-reproduction population, so
        // newborns are immediately eligible as both predator and prey (no special-casing).
        // Marks kills by setting the prey's energy negative rather than removing it mid-scan
        // (removal would need the same delicate index bookkeeping as a cross-fish swap-remove,
        // which the simple backward-iteration trick doesn't cover once removal depends on
        // *another* fish's index rather than your own) — a dedicated cleanup pass afterward
        // removes every negative-energy fish exactly like any other death.
        t0 = System.nanoTime();
        predate(fish, algae, algaeConfig, environment, config, brainConfig, senseCellRadius, tick, rng);
        for (int i = fish.count() - 1; i >= 0; i--) {
            if (fish.energy(i) <= 0) {
                fish.remove(i);
            }
        }
        profiler.record(Phase.PREDATION, System.nanoTime() - t0);
    }

    /**
     * SPEC.md §4.7: asexual (clone + mutate) or sexual (find a compatible, willing, preferred
     * mate; crossover + mutate) reproduction, chosen per event by the parent's own
     * sexualReproductionTendency gene. Sexual reproduction that fails to find a mate simply
     * skips this tick rather than falling back to asexual — that's the gene's real cost (SPEC.md
     * §5.3: "asexual = fast, less variation"), not a flat energy tax. As of Milestone 9, a brain
     * in NEURAL/HYBRID mode gets one more say: its "mate readiness" output must clear {@code
     * brainConfig.mateGateThreshold} before a sexual attempt is even tried.
     */
    private void reproduce(FishPopulation fish, AlgaeGrid algae, Environment environment, FishConfig config,
                            GeneticsConfig geneticsConfig, BrainConfig brainConfig, int senseCellRadius, long tick, Rng rng) {
        // Positions moved since the top-of-tick rebuild; mate search needs current positions.
        rebuildSpatialHash(fish);

        int countBeforeBirths = fish.count();
        for (int i = 0; i < countBeforeBirths; i++) {
            if (fish.count() >= config.maxPopulation) {
                break; // hard cap (SPEC.md §11); see docs/DECISIONS.md
            }
            Genome parent = fish.genome(i);
            if (fish.age(i) < parent.get(GeneRegistry.MATURITY_AGE_INDEX)) {
                continue; // SPEC.md §5.3 "when reproduction starts" — not yet mature, regardless of energy
            }
            double threshold = parent.get(GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX);
            if (fish.energy(i) < threshold) {
                continue;
            }
            int clutchSize = Math.max(1, Math.round(parent.get(GeneRegistry.CLUTCH_SIZE_INDEX)));
            double eggEnergy = parent.get(GeneRegistry.EGG_ENERGY_INDEX);
            // Parental care (SPEC.md §5.3 Behavior, Milestone 22): extra energy invested in each
            // offspring, plus a one-time guarding cost for the whole brood — see GeneRegistry for
            // why this is modeled at the reproduction event itself rather than as an ongoing
            // per-tick guarding state.
            double parentalCare = parent.get(GeneRegistry.PARENTAL_CARE_INDEX);
            double parentalCareBonus = config.parentalCareEnergyBonusPerOffspring * parentalCare;
            double guardingCost = config.parentalCareGuardingCost * parentalCare;
            double totalCost = clutchSize * (eggEnergy + parentalCareBonus) + guardingCost;
            if (fish.energy(i) - totalCost <= 0) {
                continue; // reproducing now would kill the parent outright; wait for more energy
            }

            int mate = -1;
            double sexualTendency = parent.get(GeneRegistry.SEXUAL_REPRODUCTION_TENDENCY_INDEX);
            if (rng.nextDouble() < sexualTendency) {
                boolean brainReady = brainConfig.mode == BrainConfig.Mode.STEERING
                    || evaluateBrain(i, fish, algae, environment, config, brainConfig, tick, senseCellRadius, rng)[3] > brainConfig.mateGateThreshold;
                if (brainReady) {
                    mate = findMate(i, fish, config);
                }
                if (mate < 0) {
                    continue; // no willing, compatible, preferred mate in range this tick (or the brain wasn't ready)
                }
            }

            double px = fish.x(i);
            double py = fish.y(i);
            long parentAId = fish.fishId(i);
            long parentBId = mate >= 0 ? fish.fishId(mate) : FishPopulation.NO_PARENT;
            int childGeneration = fish.generation(i) + 1;
            int birthSpecies = fish.speciesId(i);
            boolean brainsEnabled = brainConfig.mode != BrainConfig.Mode.STEERING;
            NeuralBrain parentBrain = brainsEnabled ? ensureBrain(i, fish, brainConfig, rng) : null;
            NeuralBrain mateBrain = brainsEnabled && mate >= 0 ? ensureBrain(mate, fish, brainConfig, rng) : null;
            for (int c = 0; c < clutchSize; c++) {
                // Each clutch member is an independent crossover, not clutch-mates sharing one -
                // real siblings from one mating are genetically distinct from each other too.
                Genome childGenome = mate >= 0
                    ? parent.crossoverWith(fish.genome(mate), rng).mutate(GeneRegistry.STANDARD, geneticsConfig, rng)
                    : parent.mutate(GeneRegistry.STANDARD, geneticsConfig, rng);
                double angle = rng.nextDouble(0, Math.PI * 2);
                double radius = rng.nextDouble(0, config.reproductionScatterRadius);
                double childX = clamp(px + Math.cos(angle) * radius, 0, worldWidth);
                double childY = clamp(py + Math.sin(angle) * radius, 0, worldHeight);
                int childIndex = fish.spawn(childX, childY, eggEnergy + parentalCareBonus, childGenome,
                    parentAId, parentBId, childGeneration, birthSpecies);
                if (brainsEnabled) {
                    NeuralBrain childBrain = mateBrain != null
                        ? parentBrain.crossoverWith(mateBrain, rng).mutate(brainConfig, rng)
                        : parentBrain.mutate(brainConfig, rng);
                    fish.setBrain(childIndex, childBrain);
                }
            }
            fish.setEnergy(i, fish.energy(i) - totalCost);
            fish.addChildren(i, clutchSize);
            if (mate >= 0) {
                fish.addChildren(mate, clutchSize);
            }
        }
    }

    /**
     * SPEC.md §4.7: a mate must be "willing" (itself reproductively ready), "compatible"
     * (genetic distance within threshold — "what makes species real rather than just visual
     * clusters"), and preferred (within this fish's matePreferenceHue/Strength window —
     * assortative mating, "critical for sympatric speciation"). Returns the most-preferred
     * eligible candidate in range, or -1 if none qualify.
     */
    private int findMate(int self, FishPopulation fish, FishConfig config) {
        double px = fish.x(self);
        double py = fish.y(self);
        Genome selfGenome = fish.genome(self);
        float preference = selfGenome.get(GeneRegistry.MATE_PREFERENCE_HUE_INDEX);
        float strength = selfGenome.get(GeneRegistry.MATE_PREFERENCE_STRENGTH_INDEX);
        double hueTolerance = config.matingHueToleranceMax
            - strength * (config.matingHueToleranceMax - config.matingHueToleranceMin);

        neighborBuffer.clear();
        spatialHash.queryRadius(px, py, config.mateSearchRadius, fish.xs(), fish.ys(), neighborBuffer);

        int best = -1;
        double bestHueDistance = Double.MAX_VALUE;
        for (int n = 0; n < neighborBuffer.size(); n++) {
            int candidate = neighborBuffer.get(n);
            if (candidate == self) {
                continue;
            }
            Genome candidateGenome = fish.genome(candidate);
            if (!isWillingMate(fish, candidate, candidateGenome)) {
                continue;
            }
            if (!isCompatibleMate(selfGenome, candidateGenome, config)) {
                continue;
            }
            float candidateHue = candidateGenome.get(GeneRegistry.BODY_HUE_INDEX);
            double hueDistance = hueDistance(preference, candidateHue);
            if (hueDistance > hueTolerance) {
                continue; // not preferred enough for this fish's pickiness
            }
            if (hueDistance < bestHueDistance) {
                bestHueDistance = hueDistance;
                best = candidate;
            }
        }
        return best;
    }

    private static boolean isWillingMate(FishPopulation fish, int candidate, Genome candidateGenome) {
        double candidateThreshold = candidateGenome.get(GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX);
        return fish.energy(candidate) >= candidateThreshold;
    }

    private static boolean isCompatibleMate(Genome selfGenome, Genome candidateGenome, FishConfig config) {
        double distance = GeneticDistance.distance(selfGenome, candidateGenome, GeneRegistry.STANDARD);
        return distance <= config.matingCompatibilityDistanceThreshold;
    }

    private static double clamp(double v, double min, double max) {
        return Math.min(Math.max(v, min), max);
    }

    private static double clamp01(double v) {
        return clamp(v, 0, 1);
    }

    private static double clampSigned(double v) {
        return clamp(v, -1, 1);
    }

    /**
     * SPEC.md §4.8: any fish with enough dietPosition can attack any other fish small enough for
     * its mouth. As of Milestone 9, a brain in NEURAL/HYBRID mode gets one more say: its
     * "attack/eat" output must clear {@code brainConfig.attackGateThreshold} before an eligible
     * fish even attempts a hunt this tick.
     */
    private void predate(FishPopulation fish, AlgaeGrid algae, AlgaeConfig algaeConfig, Environment environment,
                          FishConfig config, BrainConfig brainConfig, int senseCellRadius, long tick, Rng rng) {
        // Positions moved (and newborns appeared) since the top-of-tick rebuild; correctness
        // over the cost of a second O(n) rebuild this tick.
        rebuildSpatialHash(fish);

        int n = fish.count();
        for (int i = 0; i < n; i++) {
            if (fish.energy(i) <= 0) {
                continue; // already killed by an earlier iteration this same pass
            }
            float diet = fish.genome(i).get(GeneRegistry.DIET_POSITION_INDEX);
            if (diet < config.minCarnivoryToHunt) {
                continue;
            }
            if (brainConfig.mode != BrainConfig.Mode.STEERING) {
                float attackOutput = evaluateBrain(i, fish, algae, environment, config, brainConfig, tick, senseCellRadius, rng)[2];
                if (attackOutput <= brainConfig.attackGateThreshold) {
                    continue; // capable of hunting, but the brain chose not to this tick
                }
            }
            // Aggression (SPEC.md §5.3 Behavior, Milestone 15): an innate, genetic willingness to
            // commit to an attack this tick, on top of (not instead of) the brain's own decision
            // above in NEURAL/HYBRID mode — see GeneRegistry for why a mid-range default was safe
            // here, unlike this session's more recent zero-default Behavior genes.
            float aggression = fish.genome(i).get(GeneRegistry.AGGRESSION_INDEX);
            if (rng.nextDouble() >= aggression) {
                continue; // capable and willing to hunt in principle, but not aggressive enough this tick
            }
            attemptAttack(i, diet, fish, algae, algaeConfig, environment, config, rng);
        }
    }

    private void attemptAttack(int predator, float diet, FishPopulation fish, AlgaeGrid algae,
                                AlgaeConfig algaeConfig, Environment environment, FishConfig config, Rng rng) {
        double px = fish.x(predator);
        double py = fish.y(predator);
        double maxPreyMass = fish.genome(predator).get(GeneRegistry.MOUTH_SIZE_INDEX) * fish.mass(predator);

        neighborBuffer.clear();
        spatialHash.queryRadius(px, py, config.huntRadius, fish.xs(), fish.ys(), neighborBuffer);

        int bestPrey = -1;
        double bestDetection = 0;
        // Performance cap (SPEC.md §10) — see FishConfig.maxHuntCandidatesPerAttempt's doc.
        int examineCount = Math.min(neighborBuffer.size(), config.maxHuntCandidatesPerAttempt);
        for (int n = 0; n < examineCount; n++) {
            int candidate = neighborBuffer.get(n);
            if (candidate == predator || fish.energy(candidate) <= 0) {
                continue;
            }
            if (fish.mass(candidate) > maxPreyMass) {
                continue; // too big for this mouth (SPEC.md §4.8)
            }
            double dist = Math.hypot(fish.x(candidate) - px, fish.y(candidate) - py);
            double detection = detectionChance(predator, candidate, fish, environment, config, dist, maxPreyMass);
            if (detection > bestDetection) {
                bestDetection = detection;
                bestPrey = candidate;
            }
        }

        if (bestPrey < 0 || rng.nextDouble() >= bestDetection) {
            return; // nothing in range, or noticed nothing this tick — no lunge committed, no cost
        }
        // Aggression's "energy spent" (SPEC.md §5.3, Milestone 15): charged the moment the
        // predator actually commits to a lunge at bestPrey, win or lose — not for merely scanning
        // and finding nothing worth attacking above.
        fish.setEnergy(predator, fish.energy(predator) - config.attackAttemptEnergyCost);
        if (rng.nextDouble() >= catchChance(predator, bestPrey, fish, config)) {
            // Aggression's "injury risk" (SPEC.md §5.3, Milestone 15): an extra cost specifically
            // for a failed strike, mirroring how toxicityDamage already hits a successful attacker
            // in resolveKill below.
            fish.setEnergy(predator, fish.energy(predator) - config.failedAttackInjuryCost);
            return; // prey escaped
        }
        resolveKill(predator, bestPrey, diet, fish, algae, algaeConfig, config);
    }

    /** SPEC.md §4.8 camouflage: contrast against the local background, tempered by the predator's own search image. */
    private double detectionChance(int predator, int prey, FishPopulation fish, Environment environment,
                                     FishConfig config, double distance, double maxPreyMass) {
        float preyHue = fish.genome(prey).get(GeneRegistry.BODY_HUE_INDEX);
        float backgroundHue = environment.biomeAt(fish.x(prey), fish.y(prey)).backgroundHue;
        double contrast = hueDistance(preyHue, backgroundHue); // 0 (blends in) .. 0.5 (max contrast)

        // Color discrimination (SPEC.md §5.3 Senses, Milestone 23): scales ONLY this predator's
        // own sensitivity to the contrast signal above — see GeneRegistry for why the other
        // detectionChance terms (preference/size-preference) are deliberately left untouched.
        float colorDiscrimination = fish.genome(predator).get(GeneRegistry.COLOR_DISCRIMINATION_INDEX);
        contrast *= colorDiscrimination;

        float preference = fish.genome(predator).get(GeneRegistry.PREY_COLOR_PREFERENCE_INDEX);
        double preferenceMatch = 1.0 - hueDistance(preyHue, preference) / 0.5; // 1 (exact match) .. 0 (opposite)

        // Prey size preference (SPEC.md §5.3 Diet, Milestone 17): same "search image" pattern as
        // preyColorPreference above, but on relative size (this candidate's mass / this predator's
        // own maxPreyMass ceiling) instead of hue.
        float sizePreference = fish.genome(predator).get(GeneRegistry.PREY_SIZE_PREFERENCE_INDEX);
        double relativeSize = maxPreyMass > 0 ? clamp01(fish.mass(prey) / maxPreyMass) : 0;
        double sizeMatch = 1.0 - Math.abs(relativeSize - sizePreference); // 1 (exact match) .. 0 (opposite extreme)

        double base = config.baseDetectionChance
            + config.contrastDetectionWeight * contrast
            + config.preferenceDetectionWeight * preferenceMatch
            + config.preySizePreferenceDetectionWeight * sizeMatch;
        double distanceFactor = clamp01(1.0 - distance / config.huntRadius);
        return clamp01(base) * distanceFactor;
    }

    /** Circular distance between two hues in [0,1] (hue wraps), so 0.99 and 0.01 count as close, not far. */
    private static double hueDistance(double a, double b) {
        double d = Math.abs(a - b);
        return Math.min(d, 1.0 - d);
    }

    /** SPEC.md §4.8: relative speed, jaw strength vs. armor, and prey spines all factor into whether a catch lands. */
    private double catchChance(int predator, int prey, FishPopulation fish, FishConfig config) {
        float jawStrength = fish.genome(predator).get(GeneRegistry.JAW_STRENGTH_INDEX);
        float armor = fish.genome(prey).get(GeneRegistry.ARMOR_INDEX);
        float spines = fish.genome(prey).get(GeneRegistry.SPINES_INDEX);
        double speedAdvantage = Math.hypot(fish.vx(predator), fish.vy(predator))
            - Math.hypot(fish.vx(prey), fish.vy(prey));

        double chance = config.baseCatchChance
            + config.jawStrengthCatchWeight * jawStrength
            - config.armorCatchWeight * armor
            - config.spinesCatchWeight * spines
            + config.speedAdvantageCatchWeight * speedAdvantage;
        return clamp01(chance);
    }

    private void resolveKill(int predator, int prey, float diet, FishPopulation fish, AlgaeGrid algae,
                              AlgaeConfig algaeConfig, FishConfig config) {
        double preyEnergy = fish.energy(prey);
        double preyMass = fish.mass(prey);
        double totalValue = preyEnergy + preyMass * config.meatEnergyPerMass;

        // dietPosition's meat-digestion half (the plant half is plantDigestionEfficiency in
        // stepOneFish) — a specialist carnivore (diet near 1) keeps nearly all of totalValue's
        // digestible share; a generalist keeps less, same "mediocre at both" pattern as plants.
        double meatDigestionEfficiency = config.digestionEfficiency * diet;
        double gained = totalValue * meatDigestionEfficiency;
        double digestionLeftover = totalValue - gained; // becomes detritus regardless of cannibalism below

        // Cannibalism (SPEC.md §4.8): no species concept exists yet (Milestone 7), so genetic
        // distance (SPEC.md §5.2) stands in for "close enough to probably be the same species."
        // Unlike ordinary digestion loss, the penalized portion is destroyed outright, not routed
        // to detritus — it's a penalty, not just inefficiency.
        double distance = GeneticDistance.distance(fish.genome(predator), fish.genome(prey), GeneRegistry.STANDARD);
        if (distance < config.cannibalismGeneticDistanceThreshold) {
            gained *= config.cannibalismEnergyMultiplier;
        }

        // Toxicity (SPEC.md §4.8): a flat hit to the attacker, independent of how much energy it gained.
        float toxicity = fish.genome(prey).get(GeneRegistry.TOXICITY_INDEX);
        double toxicityDamage = toxicity * config.toxicityDamageCoefficient;

        // Fat storage capacity's cap (SPEC.md §5.3, Milestone 16) applies here too — a kill that
        // would overfill the predator's reserve wastes the excess rather than banking it.
        double fatStorageCapacity = fish.genome(predator).get(GeneRegistry.FAT_STORAGE_CAPACITY_INDEX);
        double cap = config.baseFatStorageCapacity * fatStorageCapacity;
        fish.setEnergy(predator, Math.min(fish.energy(predator) + gained - toxicityDamage, cap));

        // Corpse/detritus (SPEC.md §4.2): the digestion-inefficiency share returns to the
        // environment where the kill happened, same treatment as any other death.
        int cx = algae.cellX(fish.x(prey));
        int cy = algae.cellY(fish.y(prey));
        algae.add(cx, cy, digestionLeftover * config.corpseReturnFraction, algaeConfig.maxEnergyPerCell);

        fish.setEnergy(prey, -1); // mark dead; the caller's cleanup pass removes it
        fish.addKill(predator);
    }

    private void rebuildSpatialHash(FishPopulation fish) {
        spatialHash.clear();
        for (int i = 0; i < fish.count(); i++) {
            spatialHash.insert(i, fish.x(i), fish.y(i));
        }
    }

    private void stepOneFish(int i, FishPopulation fish, AlgaeGrid algae, AlgaeConfig algaeConfig,
                              Environment environment, FishConfig config, BrainConfig brainConfig, Rng rng,
                              double dt, int senseCellRadius, long tick) {
        double px = fish.x(i);
        double py = fish.y(i);

        double ax = 0;
        double ay = 0;

        // Water current (SPEC.md §4.9): a steady per-biome push, same as any other acceleration
        // contribution — a strong current can be swum against but costs real energy to resist.
        ax += environment.currentXAt(px, py);
        ay += environment.currentYAt(px, py);

        boolean neural = brainConfig.mode == BrainConfig.Mode.NEURAL;

        // Wander + seek food (SPEC.md §4.6 Stage 1): the fish's own exploration/goal-seeking
        // behavior. Skipped entirely in NEURAL mode, where the brain's turn/thrust output
        // replaces it outright; kept in HYBRID as the base the brain then modulates.
        double wanderAngle = fish.wanderAngle(i) + rng.nextGaussian() * config.wanderJitter;
        fish.setWanderAngle(i, wanderAngle);
        if (!neural) {
            ax += config.wanderWeight * Math.cos(wanderAngle);
            ay += config.wanderWeight * Math.sin(wanderAngle);

            // Flee (SPEC.md §5.3 Behavior "Flee distance", Milestone 14): steer directly away from
            // the nearest detected threat instead of seeking food this tick. Gated behind a
            // non-zero gene, same pattern as schooling below — defaults to 0 (never flees), so a
            // default-gened population's steering is unaffected.
            float fleeDistanceGene = fish.genome(i).get(GeneRegistry.FLEE_DISTANCE_INDEX);
            // Lateral line sensitivity (SPEC.md §5.3 Senses, Milestone 24): extends an
            // already-evolved flee radius rather than triggering fleeing on its own — "detect
            // nearby movement in any light" reads naturally as sharpening a sense a fish already
            // has, not creating a wholly separate detection channel. Defaults to 0, so it adds
            // nothing when fleeDistance is also at its own default of 0 (see GeneRegistry).
            float lateralLineSensitivity = fish.genome(i).get(GeneRegistry.LATERAL_LINE_SENSITIVITY_INDEX);
            double baseFleeRadius = fleeDistanceGene + lateralLineSensitivity * config.lateralLineRadiusBonus;

            // Field of view (SPEC.md §5.3 Senses, Milestone 25): trades angular coverage for
            // detection range, not an energy tax — see GeneRegistry for why. Defaults to 1.0 (a
            // full circle, half-angle = pi), which makes the angular filter below a no-op
            // (every possible angle-to-candidate is within +/-pi of any heading) and the range
            // bonus exactly 0, so nearestThreat's query is completely unchanged at the default.
            float fieldOfView = fish.genome(i).get(GeneRegistry.FIELD_OF_VIEW_INDEX);
            double effectiveFleeRadius = baseFleeRadius * (1 + config.fieldOfViewAcuityBonus * (1 - fieldOfView));
            double halfAngle = fieldOfView * Math.PI;
            double heading = Math.hypot(fish.vx(i), fish.vy(i)) > 1e-6
                ? Math.atan2(fish.vy(i), fish.vx(i))
                : wanderAngle;
            double[] threat = fleeDistanceGene > 0
                ? nearestThreat(i, fish, config, effectiveFleeRadius, heading, halfAngle) : null;
            if (threat != null) {
                double dist = Math.hypot(threat[0], threat[1]);
                if (dist > 1e-9) {
                    ax -= config.fleeWeight * (threat[0] / dist);
                    ay -= config.fleeWeight * (threat[1] / dist);
                }
            } else {
                // Vision range (SPEC.md §5.3 Senses, Milestone 13): scales how far this fish can
                // see food cells while foraging. Defaults to 1.0, which reproduces senseCellRadius
                // exactly (see GeneRegistry) — only a fish that has evolved beyond the default sees
                // farther (or less far) than every fish already did before this gene existed.
                float visionRangeGene = fish.genome(i).get(GeneRegistry.VISION_RANGE_INDEX);
                int visionCellRadius = Math.max(1, (int) Math.ceil(senseCellRadius * visionRangeGene));

                int currentCx = algae.cellX(px);
                int currentCy = algae.cellY(py);
                if (algae.energyAt(currentCx, currentCy) < config.eatThreshold
                    && findBestFoodCell(algae, currentCx, currentCy, visionCellRadius, config.eatThreshold)) {
                    double targetX = (bestFoodCellX + 0.5) * algae.cellSize();
                    double targetY = (bestFoodCellY + 0.5) * algae.cellSize();
                    double dx = targetX - px;
                    double dy = targetY - py;
                    double dist = Math.hypot(dx, dy);
                    if (dist > 1e-9) {
                        ax += config.seekFoodWeight * (dx / dist);
                        ay += config.seekFoodWeight * (dy / dist);
                    }
                }
            }

            // Schooling cohesion + alignment (SPEC.md §4.6 Stage 1, Milestone 11): the
            // schoolingCohesion/schoolingAlignment genes. Gated behind a non-zero gene value so a
            // population that hasn't evolved schooling pays no extra spatial query cost at all —
            // both default to 0 (see GeneRegistry).
            float cohesionGene = fish.genome(i).get(GeneRegistry.SCHOOLING_COHESION_INDEX);
            float alignmentGene = fish.genome(i).get(GeneRegistry.SCHOOLING_ALIGNMENT_INDEX);
            if (cohesionGene > 0 || alignmentGene > 0) {
                double[] schooling = schoolingVectors(i, fish, config.schoolingRadius);
                ax += schooling[0] * config.schoolingCohesionWeight * cohesionGene;
                ay += schooling[1] * config.schoolingCohesionWeight * cohesionGene;
                ax += schooling[2] * config.schoolingAlignmentWeight * alignmentGene;
                ay += schooling[3] * config.schoolingAlignmentWeight * alignmentGene;
            }

            // Preferred depth (SPEC.md §5.3 Behavior, Milestone 18): a constant-magnitude pull
            // toward this fish's own preferredDepth * worldHeight, alongside wander/seek-food/
            // schooling. Unlike those, there's no "off" state to gate behind — every fish has some
            // depth it's steering toward, the same way every fish already has some optimalTemperature
            // — so this always runs; its default (0.5, mid-water) is a genuine value, not a neutral
            // one (see GeneRegistry).
            double preferredY = fish.genome(i).get(GeneRegistry.PREFERRED_DEPTH_INDEX) * worldHeight;
            double depthDy = preferredY - py;
            if (Math.abs(depthDy) > 1e-9) {
                ay += config.preferredDepthWeight * Math.signum(depthDy);
            }

            // Hunting style (SPEC.md §5.3 Behavior, Milestone 20): a hunting-capable fish with
            // huntingStyle > 0 actively pursues the nearest catchable candidate instead of only
            // waiting for one to wander into attemptAttack's own range. Gated behind both a
            // non-zero gene value and diet eligibility so a herbivore or an unevolved carnivore
            // pays no extra query cost — defaults to 0 (pure ambush, see GeneRegistry).
            float huntingStyle = fish.genome(i).get(GeneRegistry.HUNTING_STYLE_INDEX);
            if (huntingStyle > 0 && fish.genome(i).get(GeneRegistry.DIET_POSITION_INDEX) >= config.minCarnivoryToHunt) {
                double[] prey = nearestPrey(i, fish, config, config.huntRadius);
                if (prey != null) {
                    double preyDist = Math.hypot(prey[0], prey[1]);
                    if (preyDist > 1e-9) {
                        ax += config.huntingPursuitWeight * huntingStyle * (prey[0] / preyDist);
                        ay += config.huntingPursuitWeight * huntingStyle * (prey[1] / preyDist);
                    }
                }
            }
        }

        // Separation: a soft push away from nearby fish (SPEC.md §4.3: fish-fish collisions are
        // soft separation only). Runs in every brain mode — a physical personal-space constraint,
        // not an optional steering choice (see docs/DECISIONS.md).
        //
        // Territoriality (SPEC.md §5.3 Behavior, Milestone 19) rides the same query/loop: an extra
        // push against same-species neighbors specifically, scaled by this fish's own territoriality
        // gene, on top of the ordinary separation every fish already gets from everyone.
        float territoriality = fish.genome(i).get(GeneRegistry.TERRITORIALITY_INDEX);
        int selfSpecies = fish.speciesId(i);
        boolean territorialConflictThisTick = false;
        neighborBuffer.clear();
        spatialHash.queryRadius(px, py, config.separationRadius, fish.xs(), fish.ys(), neighborBuffer);
        for (int n = 0; n < neighborBuffer.size(); n++) {
            int j = neighborBuffer.get(n);
            if (j == i) {
                continue;
            }
            double dx = px - fish.x(j);
            double dy = py - fish.y(j);
            double dist2 = dx * dx + dy * dy;
            if (dist2 < 1e-9) {
                continue;
            }
            double dist = Math.sqrt(dist2);
            double push = config.separationWeight / dist2;
            ax += push * (dx / dist);
            ay += push * (dy / dist);

            if (territoriality > 0 && selfSpecies != FishPopulation.NO_SPECIES && fish.speciesId(j) == selfSpecies) {
                territorialConflictThisTick = true;
                double territorialPush = config.territorialPushWeight * territoriality / dist2;
                ax += territorialPush * (dx / dist);
                ay += territorialPush * (dy / dist);
            }
        }

        // Neural brain (SPEC.md §4.6 Stage 2, Milestone 9).
        if (brainConfig.mode != BrainConfig.Mode.STEERING) {
            float[] outputs = evaluateBrain(i, fish, algae, environment, config, brainConfig, tick, senseCellRadius, rng);
            double turn = outputs[0] * brainConfig.maxTurnRadiansPerTick;
            double thrust01 = (outputs[1] + 1) * 0.5;

            if (neural) {
                double baseHeading = Math.hypot(fish.vx(i), fish.vy(i)) > 1e-6
                    ? Math.atan2(fish.vy(i), fish.vx(i))
                    : wanderAngle;
                double newHeading = baseHeading + turn;
                ax += Math.cos(newHeading) * thrust01 * config.maxAcceleration;
                ay += Math.sin(newHeading) * thrust01 * config.maxAcceleration;
            } else {
                // HYBRID: the brain modulates the steering-derived vector rather than replacing
                // it — an *additional* schooling-cohesion pull (on top of any the
                // schoolingCohesion gene already added above, if evolved) scaled by "schooling
                // urge", then a rotation nudge and a magnitude scale from turn/thrust. The brain
                // only has one schooling output (not separate cohesion/alignment ones like the
                // Stage-1 genes), so this stays cohesion-only.
                double schoolingUrge01 = (outputs[4] + 1) * 0.5;
                double[] schooling = schoolingVectors(i, fish, brainConfig.senseRadius);
                ax += schooling[0] * brainConfig.schoolingCohesionWeight * schoolingUrge01;
                ay += schooling[1] * brainConfig.schoolingCohesionWeight * schoolingUrge01;

                double cosT = Math.cos(turn);
                double sinT = Math.sin(turn);
                double rotatedAx = ax * cosT - ay * sinT;
                double rotatedAy = ax * sinT + ay * cosT;
                double thrustFactor = 0.5 + thrust01; // [0.5, 1.5]: modulates, doesn't zero out
                ax = rotatedAx * thrustFactor;
                ay = rotatedAy * thrustFactor;
            }
        }

        // metabolismRate's modeled upside (Milestone 4): a high-metabolism fish can accelerate
        // and swim faster, at the energy cost already charged below — not a cost-free gene.
        double speedMultiplier = fish.speedMultiplier(i);
        double maxAcceleration = config.maxAcceleration * speedMultiplier;
        double maxSpeed = config.maxSpeed * speedMultiplier;

        double accelMagnitude = Math.hypot(ax, ay);
        if (accelMagnitude > maxAcceleration) {
            double scale = maxAcceleration / accelMagnitude;
            ax *= scale;
            ay *= scale;
        }

        double vx = fish.vx(i) * config.dragRetentionPerTick + ax * dt;
        double vy = fish.vy(i) * config.dragRetentionPerTick + ay * dt;
        double speed = Math.hypot(vx, vy);
        if (speed > maxSpeed) {
            double scale = maxSpeed / speed;
            vx *= scale;
            vy *= scale;
            speed = maxSpeed;
        }

        double newX = px + vx * dt;
        double newY = py + vy * dt;
        if (newX < 0) {
            newX = 0;
            vx = Math.max(vx, 0);
        } else if (newX > worldWidth) {
            newX = worldWidth;
            vx = Math.min(vx, 0);
        }
        if (newY < 0) {
            newY = 0;
            vy = Math.max(vy, 0);
        } else if (newY > worldHeight) {
            newY = worldHeight;
            vy = Math.min(vy, 0);
        }

        // Barriers (SPEC.md §4.9): a full revert rather than sliding resolution — simple, and
        // correct as long as a barrier is at least as thick as one tick's worth of movement
        // (maxSpeed * dt), which any reasonably-sized rock wall is.
        if (environment.blocksMovement(newX, newY)) {
            newX = px;
            newY = py;
            vx = 0;
            vy = 0;
        }

        double mass = fish.mass(i);
        Genome genome = fish.genome(i);

        // Armor (SPEC.md §4.8) costs mobility, not eating capacity or basal upkeep: it counts as
        // extra mass for movement cost only, not for the mass used elsewhere (metabolism, mouth
        // size, eating rate).
        float armor = genome.get(GeneRegistry.ARMOR_INDEX);
        double effectiveMassForMovement = mass + armor * config.armorMassPenaltyCoefficient;
        double movementCost = config.movementCostCoefficient * speed * speed * effectiveMassForMovement * dt;
        double massScaling = Math.pow(mass, 0.75); // Kleiber's law
        double basalMetabolism = fish.metabolismRate(i) * massScaling * dt;

        // Predation defenses/tools cost energy every tick whether or not they're used this tick
        // (SPEC.md §4.8/§5.3) — see GeneRegistry's docs for why each is a constant tax rather
        // than only costing something when actually fighting.
        float jawStrength = genome.get(GeneRegistry.JAW_STRENGTH_INDEX);
        float spines = genome.get(GeneRegistry.SPINES_INDEX);
        float toxicity = genome.get(GeneRegistry.TOXICITY_INDEX);
        double predationUpkeep = (jawStrength * config.jawStrengthUpkeepCoefficient
            + spines * config.spinesUpkeepCoefficient
            + toxicity * config.toxicityUpkeepCoefficient) * dt;

        // Lateral line sensitivity (SPEC.md §5.3 Senses, Milestone 24): same constant-upkeep
        // pattern as jawStrength/spines/toxicity above — a sensory organ costs energy to maintain
        // whether or not a threat happens to be in range to actually benefit from it this tick.
        float lateralLine = genome.get(GeneRegistry.LATERAL_LINE_SENSITIVITY_INDEX);
        double lateralLineUpkeep = lateralLine * config.lateralLineUpkeepCoefficient * dt;

        // Temperature (SPEC.md §4.9, §5.3): a penalty beyond the fish's tolerance window around
        // its own optimum, plus a small constant tax for how wide that window is (so tolerance
        // isn't a free upgrade) — see optimalTemperature/temperatureTolerance in GeneRegistry.
        double envTemperature = environment.temperatureAt(newX, newY);
        double optimalTemperature = genome.get(GeneRegistry.OPTIMAL_TEMPERATURE_INDEX);
        double temperatureTolerance = genome.get(GeneRegistry.TEMPERATURE_TOLERANCE_INDEX);
        double temperatureDeviation = Math.max(0, Math.abs(envTemperature - optimalTemperature) - temperatureTolerance);
        double temperatureCost = config.temperaturePenaltyCoefficient * temperatureDeviation * temperatureDeviation * dt
            + config.temperatureToleranceCostCoefficient * temperatureTolerance * dt;

        // Maturity age (SPEC.md §5.3, Milestone 12): a permanent tax for a genetically "rushed"
        // early maturity (low maturityAge) — see GeneRegistry's doc for the full reasoning. Paid
        // for the fish's whole life, not just before maturity, so it's a real, ongoing cost rather
        // than something that stops mattering the moment maturity is reached.
        double maturityAge = genome.get(GeneRegistry.MATURITY_AGE_INDEX);
        double maturityAgeCost = (config.maturityAgeCostCoefficient / (maturityAge + config.maturityAgeCostFloor)) * dt;

        // Vision range (SPEC.md §5.3 Senses, Milestone 13): only the portion of the range ABOVE
        // the neutral default (1.0) is taxed, so keeping the default remains completely free (see
        // GeneRegistry) — paid every tick regardless of brain mode, the same way the eyes a fish
        // has don't stop costing energy just because a NEURAL-mode brain output replaced the
        // steering logic that reads senseRadius this tick.
        double visionRange = genome.get(GeneRegistry.VISION_RANGE_INDEX);
        double visionRangeCost = config.visionRangeCostCoefficient * Math.max(0, visionRange - 1.0) * dt;

        // Fat storage capacity (SPEC.md §5.3 Physiology, Milestone 16): same one-sided-tax shape
        // as visionRange — only carrying a bigger-than-baseline reserve costs anything, whether or
        // not that reserve is actually full this tick (an idle stomach still needs maintaining).
        double fatStorageCapacity = genome.get(GeneRegistry.FAT_STORAGE_CAPACITY_INDEX);
        double fatStorageCost = config.fatStorageCostCoefficient * Math.max(0, fatStorageCapacity - 1.0) * dt;

        // Territoriality (SPEC.md §5.3, Milestone 19): "fights cost energy" — charged only for a
        // tick where a same-species neighbor actually triggered the extra push above; no conflict,
        // no cost, unlike the flat per-tick taxes above.
        double territorialFightCost = territorialConflictThisTick
            ? config.territorialFightEnergyCost * territoriality * dt : 0;

        // Activity cycle (SPEC.md §5.3 Behavior, Milestone 21): a tax scaled by how far this
        // fish's preferred light level sits from the actual light here right now — see
        // GeneRegistry for why the default (1.0) costs nothing at the surface with no day/night
        // cycle, but grows with depth (light dims with depth, same as temperature) and with any
        // active day/night mismatch.
        double activityCycle = genome.get(GeneRegistry.ACTIVITY_CYCLE_INDEX);
        double light01 = clamp01(environment.lightAt(newX, newY));
        double activityCycleCost = config.activityCycleCostCoefficient * Math.abs(light01 - activityCycle) * dt;

        // Color discrimination (SPEC.md §5.3 Senses, Milestone 23): same one-sided-tax shape as
        // visionRange — only the portion above the neutral default costs anything, paid every tick
        // regardless of whether this fish actually hunts this tick (the eyes still exist).
        double colorDiscrimination = genome.get(GeneRegistry.COLOR_DISCRIMINATION_INDEX);
        double colorDiscriminationCost = config.colorDiscriminationCostCoefficient * Math.max(0, colorDiscrimination - 1.0) * dt;

        // Growth rate (SPEC.md §5.3 Physiology, Milestone 26): a fading "youth tax" derived from
        // this fish's own age, not a literal size-over-time change (see GeneRegistry). Off by
        // default (growthDurationTicks = 0), the same opt-in pattern the day/night cycle uses.
        double growthCost = 0;
        if (config.growthDurationTicks > 0) {
            double growthRate = genome.get(GeneRegistry.GROWTH_RATE_INDEX);
            double growthPeriodTicks = config.growthDurationTicks / growthRate;
            double growthProgress = clamp01(fish.age(i) / growthPeriodTicks);
            growthCost = config.growthCostCoefficient * (1 - growthProgress) * dt;
        }

        // bodyLength's modeled upside (Milestone 4): a bigger mouth eats more per tick, scaled
        // the same way as basal metabolism (mass^0.75) so bodyLength's basal-cost-to-intake
        // *ratio* doesn't itself depend on size — the real tradeoff is that movement cost is
        // still linear in mass while intake isn't, and reproduction thresholds are flat absolute
        // energy amounts, not mass-scaled (see docs/DECISIONS.md for the resulting dynamics).
        // dietPosition (SPEC.md §4.8) splits plant digestion efficiency; the rest of it goes to
        // meatDigestionEfficiency in the predation pass, so a specialist is good at one and a
        // generalist mediocre at both.
        int newCx = algae.cellX(newX);
        int newCy = algae.cellY(newY);
        double eaten = algae.consume(newCx, newCy, config.eatRate * massScaling * dt);
        double dietPosition = genome.get(GeneRegistry.DIET_POSITION_INDEX);
        double plantDigestionEfficiency = config.digestionEfficiency * (1 - dietPosition);

        double newEnergy = fish.energy(i) - movementCost - basalMetabolism - temperatureCost - predationUpkeep
            - maturityAgeCost - visionRangeCost - fatStorageCost - territorialFightCost - activityCycleCost
            - colorDiscriminationCost - lateralLineUpkeep - growthCost + eaten * plantDigestionEfficiency;
        // Fat storage capacity's cap (SPEC.md §5.3: "survives famine"): whatever this fish can't
        // store is simply wasted, not returned to the environment — an overfull fish doesn't get a
        // second corpse-value credit for food it never actually digested.
        newEnergy = Math.min(newEnergy, config.baseFatStorageCapacity * fatStorageCapacity);
        long newAge = fish.age(i) + 1;

        if (newEnergy <= 0 || newAge >= config.maxAgeTicks) {
            // Corpse/detritus (SPEC.md §4.2/§4.8): whatever energy and body-mass value remain
            // return to the environment instead of just vanishing — the same treatment a
            // predation kill's leftovers get (see resolveKill).
            double corpseValue = Math.max(0, newEnergy) + mass * config.meatEnergyPerMass;
            algae.add(newCx, newCy, corpseValue * config.corpseReturnFraction, algaeConfig.maxEnergyPerCell);
            fish.remove(i);
            return;
        }

        fish.setPosition(i, newX, newY);
        fish.setVelocity(i, vx, vy);
        fish.setEnergy(i, newEnergy);
        fish.setAge(i, newAge);
    }

    /**
     * Gathers {@link NeuralBrain#INPUT_COUNT} inputs (SPEC.md §4.6 Stage 2's suggested set:
     * direction/distance to nearest food/threat/prey/mate/same-species-neighbor, own energy,
     * local temperature/light/depth, age, an internal oscillator) and evaluates this fish's
     * brain, lazily creating one first if it doesn't have one yet (e.g. {@code brainConfig.mode}
     * was switched from {@code STEERING} to a brain mode mid-run via live config editing,
     * SPEC.md §7.3 — see docs/DECISIONS.md). Called independently (with fresh, current-position
     * inputs) from each of the three per-tick passes that need a brain decision; food direction is
     * computed fresh each time via its own small grid scan rather than threaded between passes,
     * trading a little redundant work in HYBRID mode for a simpler, self-contained method.
     */
    private float[] evaluateBrain(int i, FishPopulation fish, AlgaeGrid algae, Environment environment,
                                   FishConfig config, BrainConfig brainConfig, long tick, int senseCellRadius, Rng rng) {
        NeuralBrain brain = ensureBrain(i, fish, brainConfig, rng);
        double px = fish.x(i);
        double py = fish.y(i);
        double senseRadius = brainConfig.senseRadius;
        float[] inputs = new float[NeuralBrain.INPUT_COUNT];

        int cx = algae.cellX(px);
        int cy = algae.cellY(py);
        if (algae.energyAt(cx, cy) < config.eatThreshold && findBestFoodCell(algae, cx, cy, senseCellRadius, config.eatThreshold)) {
            double targetX = (bestFoodCellX + 0.5) * algae.cellSize();
            double targetY = (bestFoodCellY + 0.5) * algae.cellSize();
            inputs[0] = (float) clampSigned((targetX - px) / senseRadius);
            inputs[1] = (float) clampSigned((targetY - py) / senseRadius);
        }

        Genome selfGenome = fish.genome(i);
        int selfSpecies = fish.speciesId(i);
        double selfMass = fish.mass(i);
        double myMouthMass = selfGenome.get(GeneRegistry.MOUTH_SIZE_INDEX) * selfMass;
        double myDiet = selfGenome.get(GeneRegistry.DIET_POSITION_INDEX);
        boolean iCanHunt = myDiet >= config.minCarnivoryToHunt;

        neighborBuffer.clear();
        spatialHash.queryRadius(px, py, senseRadius, fish.xs(), fish.ys(), neighborBuffer);

        double bestThreatDist2 = Double.MAX_VALUE;
        double bestPreyDist2 = Double.MAX_VALUE;
        double bestMateDist2 = Double.MAX_VALUE;
        double bestNeighborDist2 = Double.MAX_VALUE;
        double threatDx = 0;
        double threatDy = 0;
        double preyDx = 0;
        double preyDy = 0;
        double mateDx = 0;
        double mateDy = 0;
        double neighborDx = 0;
        double neighborDy = 0;

        for (int n = 0; n < neighborBuffer.size(); n++) {
            int c = neighborBuffer.get(n);
            // c == i: self. c >= fish.count(): a "ghost" slot — this pass's spatial hash was
            // built once at the top of the tick, but stepOneFish's backward iteration can have
            // already swap-removed fish since then, leaving stale indices that now point past the
            // shrunk population (their genome/brain are explicitly nulled by remove(), see
            // FishPopulation) or at whichever other fish got swapped into that slot. Unlike the
            // separation force above (which only reads x/y — stale but never null, so a silent
            // imprecision, not a crash), this loop reads genome(c), which would NPE on a ghost
            // slot — see docs/DECISIONS.md.
            if (c == i || c >= fish.count()) {
                continue;
            }
            double dx = fish.x(c) - px;
            double dy = fish.y(c) - py;
            double dist2 = dx * dx + dy * dy;
            double candidateMass = fish.mass(c);
            Genome candidateGenome = fish.genome(c);
            double candidateDiet = candidateGenome.get(GeneRegistry.DIET_POSITION_INDEX);

            if (candidateDiet >= config.minCarnivoryToHunt) {
                double theirMouthMass = candidateGenome.get(GeneRegistry.MOUTH_SIZE_INDEX) * candidateMass;
                if (selfMass <= theirMouthMass && dist2 < bestThreatDist2) {
                    bestThreatDist2 = dist2;
                    threatDx = dx;
                    threatDy = dy;
                }
            }
            if (iCanHunt && candidateMass <= myMouthMass && dist2 < bestPreyDist2) {
                bestPreyDist2 = dist2;
                preyDx = dx;
                preyDy = dy;
            }
            if (selfSpecies != FishPopulation.NO_SPECIES && fish.speciesId(c) == selfSpecies && dist2 < bestNeighborDist2) {
                bestNeighborDist2 = dist2;
                neighborDx = dx;
                neighborDy = dy;
            }
            if (dist2 < bestMateDist2 && isWillingMate(fish, c, candidateGenome) && isCompatibleMate(selfGenome, candidateGenome, config)) {
                bestMateDist2 = dist2;
                mateDx = dx;
                mateDy = dy;
            }
        }

        inputs[2] = (float) clampSigned(threatDx / senseRadius);
        inputs[3] = (float) clampSigned(threatDy / senseRadius);
        inputs[4] = (float) clampSigned(preyDx / senseRadius);
        inputs[5] = (float) clampSigned(preyDy / senseRadius);
        inputs[6] = (float) clampSigned(mateDx / senseRadius);
        inputs[7] = (float) clampSigned(mateDy / senseRadius);
        inputs[8] = (float) clampSigned(neighborDx / senseRadius);
        inputs[9] = (float) clampSigned(neighborDy / senseRadius);

        double reproThreshold = selfGenome.get(GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX);
        inputs[10] = (float) clampSigned((fish.energy(i) / reproThreshold) - 1);

        double optimalTemperature = selfGenome.get(GeneRegistry.OPTIMAL_TEMPERATURE_INDEX);
        double temperatureTolerance = selfGenome.get(GeneRegistry.TEMPERATURE_TOLERANCE_INDEX);
        double temperature = environment.temperatureAt(px, py);
        inputs[11] = (float) clampSigned((temperature - optimalTemperature) / (temperatureTolerance * 3));

        inputs[12] = (float) clamp01(environment.lightAt(px, py));
        inputs[13] = (float) clamp01(py / worldHeight);
        inputs[14] = (float) clamp01((double) fish.age(i) / config.maxAgeTicks);
        inputs[15] = (float) Math.sin(2 * Math.PI * tick / (double) brainConfig.oscillatorPeriodTicks);

        return brain.evaluate(inputs);
    }

    private static NeuralBrain ensureBrain(int i, FishPopulation fish, BrainConfig brainConfig, Rng rng) {
        NeuralBrain brain = fish.brain(i);
        if (brain == null) {
            brain = NeuralBrain.random(brainConfig.hiddenLayerSize, brainConfig.weightInitRange, rng);
            fish.setBrain(i, brain);
        }
        return brain;
    }

    /**
     * Two unit vectors from nearby same-species neighbors within {@code radius} (SPEC.md §4.6's
     * "school (cohesion/alignment...)"): {@code [0,1]} toward the neighbor centroid, {@code [2,3]}
     * toward the neighbors' average heading. Shared by Stage-1 steering's schoolingCohesion/
     * schoolingAlignment genes (Milestone 11) and HYBRID mode's brain-driven "schooling urge"
     * output (cohesion component only — the brain has one schooling output, not two, so it stays
     * cohesion-only; see docs/DECISIONS.md).
     */
    private double[] schoolingVectors(int i, FishPopulation fish, double radius) {
        int selfSpecies = fish.speciesId(i);
        if (selfSpecies == FishPopulation.NO_SPECIES) {
            return NO_SCHOOLING;
        }
        double px = fish.x(i);
        double py = fish.y(i);
        neighborBuffer.clear();
        spatialHash.queryRadius(px, py, radius, fish.xs(), fish.ys(), neighborBuffer);

        double sumX = 0;
        double sumY = 0;
        double sumVx = 0;
        double sumVy = 0;
        int count = 0;
        for (int n = 0; n < neighborBuffer.size(); n++) {
            int c = neighborBuffer.get(n);
            // See evaluateBrain's identical guard for why: a ghost slot from this same pass's
            // mid-loop swap-removes. speciesId/x/y/vx/vy are never nulled, so this wouldn't crash
            // like evaluateBrain's genome(c) would — but it could still silently pull a stale/wrong
            // fish's position/velocity into the average, so the same guard applies here too.
            if (c == i || c >= fish.count() || fish.speciesId(c) != selfSpecies) {
                continue;
            }
            sumX += fish.x(c);
            sumY += fish.y(c);
            sumVx += fish.vx(c);
            sumVy += fish.vy(c);
            count++;
        }
        if (count == 0) {
            return NO_SCHOOLING;
        }

        double cdx = (sumX / count) - px;
        double cdy = (sumY / count) - py;
        double cdist = Math.hypot(cdx, cdy);
        double cohesionX = cdist < 1e-9 ? 0 : cdx / cdist;
        double cohesionY = cdist < 1e-9 ? 0 : cdy / cdist;

        double avgVx = sumVx / count;
        double avgVy = sumVy / count;
        double aSpeed = Math.hypot(avgVx, avgVy);
        double alignX = aSpeed < 1e-9 ? 0 : avgVx / aSpeed;
        double alignY = aSpeed < 1e-9 ? 0 : avgVy / aSpeed;

        return new double[]{cohesionX, cohesionY, alignX, alignY};
    }

    private static final double[] NO_SCHOOLING = {0, 0, 0, 0};

    /**
     * The nearest fish within {@code radius} and within {@code halfAngle} of {@code heading}
     * whose mouth could eat this one (same predicate evaluateBrain's threat input already uses),
     * as a {@code [dx, dy]} vector from this fish toward it — or {@code null} if none is in
     * range. Backs the {@code fleeDistance} gene's STEERING/HYBRID mode flee steering (Milestone
     * 14); {@code heading}/{@code halfAngle} back the {@code fieldOfView} gene (Milestone 25) —
     * {@code halfAngle >= Math.PI} makes the angular check below a no-op, since no possible angle
     * difference can exceed it.
     */
    private double[] nearestThreat(int i, FishPopulation fish, FishConfig config, double radius,
                                    double heading, double halfAngle) {
        double px = fish.x(i);
        double py = fish.y(i);
        double selfMass = fish.mass(i);
        neighborBuffer.clear();
        spatialHash.queryRadius(px, py, radius, fish.xs(), fish.ys(), neighborBuffer);

        double bestDist2 = Double.MAX_VALUE;
        double bestDx = 0;
        double bestDy = 0;
        boolean found = false;
        for (int n = 0; n < neighborBuffer.size(); n++) {
            int c = neighborBuffer.get(n);
            if (c == i || c >= fish.count()) { // see evaluateBrain's identical guard for why
                continue;
            }
            Genome candidateGenome = fish.genome(c);
            if (candidateGenome.get(GeneRegistry.DIET_POSITION_INDEX) < config.minCarnivoryToHunt) {
                continue;
            }
            double theirMouthMass = candidateGenome.get(GeneRegistry.MOUTH_SIZE_INDEX) * fish.mass(c);
            if (selfMass > theirMouthMass) {
                continue;
            }
            double dx = fish.x(c) - px;
            double dy = fish.y(c) - py;
            if (halfAngle < Math.PI) {
                double angleToCandidate = Math.atan2(dy, dx);
                double angleDiff = Math.abs(angleToCandidate - heading);
                angleDiff = Math.min(angleDiff, 2 * Math.PI - angleDiff); // wrap to [0, pi]
                if (angleDiff > halfAngle) {
                    continue; // outside this fish's field of view
                }
            }
            double dist2 = dx * dx + dy * dy;
            if (dist2 < bestDist2) {
                bestDist2 = dist2;
                bestDx = dx;
                bestDy = dy;
                found = true;
            }
        }
        return found ? new double[]{bestDx, bestDy} : null;
    }

    /**
     * The nearest fish within {@code radius} that this predator's mouth could catch (mass <=
     * mouthSize * this predator's own mass — the same size ceiling {@code attemptAttack} enforces,
     * though not its detection/catch rolls), as a {@code [dx, dy]} vector toward it — or
     * {@code null} if none is in range. Backs the {@code huntingStyle} gene's pursuit steering
     * (Milestone 20); {@code attemptAttack} itself is unaffected by this gene.
     */
    private double[] nearestPrey(int i, FishPopulation fish, FishConfig config, double radius) {
        double px = fish.x(i);
        double py = fish.y(i);
        double maxPreyMass = fish.genome(i).get(GeneRegistry.MOUTH_SIZE_INDEX) * fish.mass(i);
        neighborBuffer.clear();
        spatialHash.queryRadius(px, py, radius, fish.xs(), fish.ys(), neighborBuffer);

        double bestDist2 = Double.MAX_VALUE;
        double bestDx = 0;
        double bestDy = 0;
        boolean found = false;
        for (int n = 0; n < neighborBuffer.size(); n++) {
            int c = neighborBuffer.get(n);
            if (c == i || c >= fish.count() || fish.energy(c) <= 0) { // see evaluateBrain's identical guard for why
                continue;
            }
            if (fish.mass(c) > maxPreyMass) {
                continue;
            }
            double dx = fish.x(c) - px;
            double dy = fish.y(c) - py;
            double dist2 = dx * dx + dy * dy;
            if (dist2 < bestDist2) {
                bestDist2 = dist2;
                bestDx = dx;
                bestDy = dy;
                found = true;
            }
        }
        return found ? new double[]{bestDx, bestDy} : null;
    }

    /**
     * Scans the cells within {@code cellRadius} of ({@code centerCx}, {@code centerCy}) for the
     * highest-energy cell that at least meets {@code threshold}. On success, leaves the result
     * in {@link #bestFoodCellX}/{@link #bestFoodCellY} (see the field comment for why) and
     * returns true.
     */
    private boolean findBestFoodCell(AlgaeGrid algae, int centerCx, int centerCy, int cellRadius, double threshold) {
        double best = threshold;
        boolean found = false;
        int minCx = Math.max(0, centerCx - cellRadius);
        int maxCx = Math.min(algae.gridWidth() - 1, centerCx + cellRadius);
        int minCy = Math.max(0, centerCy - cellRadius);
        int maxCy = Math.min(algae.gridHeight() - 1, centerCy + cellRadius);

        for (int cy = minCy; cy <= maxCy; cy++) {
            for (int cx = minCx; cx <= maxCx; cx++) {
                double e = algae.energyAt(cx, cy);
                if (e >= best) {
                    best = e;
                    bestFoodCellX = cx;
                    bestFoodCellY = cy;
                    found = true;
                }
            }
        }
        return found;
    }
}
