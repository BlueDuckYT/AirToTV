package com.fishsim.sim.fish;

import com.fishsim.sim.config.AlgaeConfig;
import com.fishsim.sim.config.FishConfig;
import com.fishsim.sim.config.GeneticsConfig;
import com.fishsim.sim.ecology.AlgaeGrid;
import com.fishsim.sim.environment.Environment;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.genetics.GeneticDistance;
import com.fishsim.sim.genetics.Genome;
import com.fishsim.sim.rng.Rng;
import com.fishsim.sim.spatial.IntList;
import com.fishsim.sim.spatial.SpatialHash;

/**
 * Per-tick fish behavior: steering (still fixed weights — no gene weights them yet), movement
 * physics, energy accounting, eating, aging, death, asexual reproduction, and predation
 * (SPEC.md §4.1, §4.3, §4.4, §4.6 stage 1, §4.7, §4.8). bodyLength and metabolismRate are
 * gene-driven and, as of Milestone 4, each carries both a cost and a modeled benefit (see
 * docs/DECISIONS.md) so selection has a real tradeoff to act on rather than a one-directional
 * pressure. As of Milestone 5, the {@link Environment} (biome, depth gradient, barriers,
 * SPEC.md §4.9) also shapes movement (current, barrier collision) and energy (temperature
 * penalty). As of Milestone 6, "predators are not a separate class" (SPEC.md §4.8): any fish
 * with enough dietPosition can attack any other fish small enough for its mouth.
 */
public final class FishSystem {

    private final double worldWidth;
    private final double worldHeight;
    private final SpatialHash spatialHash;
    private final IntList neighborBuffer = new IntList();

    // Reused instead of allocating a tuple/array to return (targetCellX, targetCellY) from
    // findBestFoodCell each fish, every tick.
    private int bestFoodCellX;
    private int bestFoodCellY;

    public FishSystem(double worldWidth, double worldHeight, FishConfig config) {
        this.worldWidth = worldWidth;
        this.worldHeight = worldHeight;
        this.spatialHash = new SpatialHash(worldWidth, worldHeight, config.spatialCellSize);
    }

    public void step(FishPopulation fish, AlgaeGrid algae, AlgaeConfig algaeConfig, Environment environment,
                      FishConfig config, GeneticsConfig geneticsConfig, Rng rng, double tickSeconds) {
        rebuildSpatialHash(fish);
        int senseCellRadius = Math.max(1, (int) Math.ceil(config.senseRadius / algae.cellSize()));

        // Backward iteration lets a death swap-remove the current slot safely: the fish swapped
        // into slot i (from the current last-alive slot) is always one we've already visited
        // this tick, so nothing is skipped or double-processed.
        for (int i = fish.count() - 1; i >= 0; i--) {
            stepOneFish(i, fish, algae, algaeConfig, environment, config, rng, tickSeconds, senseCellRadius);
        }

        // Separate pass, over the post-death population only: a fish that died this tick can't
        // reproduce, and newborns (appended past the pre-reproduction count) don't reproduce
        // again in the same tick they're born.
        reproduce(fish, config, geneticsConfig, rng);

        // Predation (SPEC.md §4.8): a third pass, over the post-reproduction population, so
        // newborns are immediately eligible as both predator and prey (no special-casing).
        // Marks kills by setting the prey's energy negative rather than removing it mid-scan
        // (removal would need the same delicate index bookkeeping as a cross-fish swap-remove,
        // which the simple backward-iteration trick doesn't cover once removal depends on
        // *another* fish's index rather than your own) — a dedicated cleanup pass afterward
        // removes every negative-energy fish exactly like any other death.
        predate(fish, algae, algaeConfig, environment, config, rng);
        for (int i = fish.count() - 1; i >= 0; i--) {
            if (fish.energy(i) <= 0) {
                fish.remove(i);
            }
        }
    }

    /**
     * SPEC.md §4.7: asexual (clone + mutate) or sexual (find a compatible, willing, preferred
     * mate; crossover + mutate) reproduction, chosen per event by the parent's own
     * sexualReproductionTendency gene. Sexual reproduction that fails to find a mate simply
     * skips this tick rather than falling back to asexual — that's the gene's real cost (SPEC.md
     * §5.3: "asexual = fast, less variation"), not a flat energy tax.
     */
    private void reproduce(FishPopulation fish, FishConfig config, GeneticsConfig geneticsConfig, Rng rng) {
        // Positions moved since the top-of-tick rebuild; mate search needs current positions.
        rebuildSpatialHash(fish);

        int countBeforeBirths = fish.count();
        for (int i = 0; i < countBeforeBirths; i++) {
            if (fish.count() >= config.maxPopulation) {
                break; // hard cap (SPEC.md §11); see docs/DECISIONS.md
            }
            Genome parent = fish.genome(i);
            double threshold = parent.get(GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX);
            if (fish.energy(i) < threshold) {
                continue;
            }
            int clutchSize = Math.max(1, Math.round(parent.get(GeneRegistry.CLUTCH_SIZE_INDEX)));
            double eggEnergy = parent.get(GeneRegistry.EGG_ENERGY_INDEX);
            double totalCost = clutchSize * eggEnergy;
            if (fish.energy(i) - totalCost <= 0) {
                continue; // reproducing now would kill the parent outright; wait for more energy
            }

            int mate = -1;
            double sexualTendency = parent.get(GeneRegistry.SEXUAL_REPRODUCTION_TENDENCY_INDEX);
            if (rng.nextDouble() < sexualTendency) {
                mate = findMate(i, fish, config);
                if (mate < 0) {
                    continue; // no willing, compatible, preferred mate in range this tick
                }
            }

            double px = fish.x(i);
            double py = fish.y(i);
            long parentAId = fish.fishId(i);
            long parentBId = mate >= 0 ? fish.fishId(mate) : FishPopulation.NO_PARENT;
            int childGeneration = fish.generation(i) + 1;
            int birthSpecies = fish.speciesId(i);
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
                fish.spawn(childX, childY, eggEnergy, childGenome, parentAId, parentBId, childGeneration, birthSpecies);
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
            double candidateThreshold = candidateGenome.get(GeneRegistry.REPRODUCTION_ENERGY_THRESHOLD_INDEX);
            if (fish.energy(candidate) < candidateThreshold) {
                continue; // not "willing" - not itself reproductively ready
            }
            double distance = GeneticDistance.distance(selfGenome, candidateGenome, GeneRegistry.STANDARD);
            if (distance > config.matingCompatibilityDistanceThreshold) {
                continue; // not "compatible"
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

    private static double clamp(double v, double min, double max) {
        return Math.min(Math.max(v, min), max);
    }

    private static double clamp01(double v) {
        return clamp(v, 0, 1);
    }

    /** SPEC.md §4.8: any fish with enough dietPosition can attack any other fish small enough for its mouth. */
    private void predate(FishPopulation fish, AlgaeGrid algae, AlgaeConfig algaeConfig, Environment environment,
                          FishConfig config, Rng rng) {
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
        for (int n = 0; n < neighborBuffer.size(); n++) {
            int candidate = neighborBuffer.get(n);
            if (candidate == predator || fish.energy(candidate) <= 0) {
                continue;
            }
            if (fish.mass(candidate) > maxPreyMass) {
                continue; // too big for this mouth (SPEC.md §4.8)
            }
            double dist = Math.hypot(fish.x(candidate) - px, fish.y(candidate) - py);
            double detection = detectionChance(predator, candidate, fish, environment, config, dist);
            if (detection > bestDetection) {
                bestDetection = detection;
                bestPrey = candidate;
            }
        }

        if (bestPrey < 0 || rng.nextDouble() >= bestDetection) {
            return; // nothing in range, or noticed nothing this tick
        }
        if (rng.nextDouble() >= catchChance(predator, bestPrey, fish, config)) {
            return; // prey escaped
        }
        resolveKill(predator, bestPrey, diet, fish, algae, algaeConfig, config);
    }

    /** SPEC.md §4.8 camouflage: contrast against the local background, tempered by the predator's own search image. */
    private double detectionChance(int predator, int prey, FishPopulation fish, Environment environment,
                                     FishConfig config, double distance) {
        float preyHue = fish.genome(prey).get(GeneRegistry.BODY_HUE_INDEX);
        float backgroundHue = environment.biomeAt(fish.x(prey), fish.y(prey)).backgroundHue;
        double contrast = hueDistance(preyHue, backgroundHue); // 0 (blends in) .. 0.5 (max contrast)

        float preference = fish.genome(predator).get(GeneRegistry.PREY_COLOR_PREFERENCE_INDEX);
        double preferenceMatch = 1.0 - hueDistance(preyHue, preference) / 0.5; // 1 (exact match) .. 0 (opposite)

        double base = config.baseDetectionChance
            + config.contrastDetectionWeight * contrast
            + config.preferenceDetectionWeight * preferenceMatch;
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

        fish.setEnergy(predator, fish.energy(predator) + gained - toxicityDamage);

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
                              Environment environment, FishConfig config, Rng rng, double dt, int senseCellRadius) {
        double px = fish.x(i);
        double py = fish.y(i);

        double ax = 0;
        double ay = 0;

        // Water current (SPEC.md §4.9): a steady per-biome push, same as any other acceleration
        // contribution — a strong current can be swum against but costs real energy to resist.
        ax += environment.currentXAt(px, py);
        ay += environment.currentYAt(px, py);

        // Wander: a persistent heading that random-walks, rather than pure noise, so motion
        // looks like swimming instead of jittering in place.
        double wanderAngle = fish.wanderAngle(i) + rng.nextGaussian() * config.wanderJitter;
        fish.setWanderAngle(i, wanderAngle);
        ax += config.wanderWeight * Math.cos(wanderAngle);
        ay += config.wanderWeight * Math.sin(wanderAngle);

        // Seek food: head for the richest nearby cell if the current one isn't good enough.
        int currentCx = algae.cellX(px);
        int currentCy = algae.cellY(py);
        if (algae.energyAt(currentCx, currentCy) < config.eatThreshold
            && findBestFoodCell(algae, currentCx, currentCy, senseCellRadius, config.eatThreshold)) {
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

        // Separation: a soft push away from nearby fish (SPEC.md §4.3: fish-fish collisions are
        // soft separation only).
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

        // Temperature (SPEC.md §4.9, §5.3): a penalty beyond the fish's tolerance window around
        // its own optimum, plus a small constant tax for how wide that window is (so tolerance
        // isn't a free upgrade) — see optimalTemperature/temperatureTolerance in GeneRegistry.
        double envTemperature = environment.temperatureAt(newX, newY);
        double optimalTemperature = genome.get(GeneRegistry.OPTIMAL_TEMPERATURE_INDEX);
        double temperatureTolerance = genome.get(GeneRegistry.TEMPERATURE_TOLERANCE_INDEX);
        double temperatureDeviation = Math.max(0, Math.abs(envTemperature - optimalTemperature) - temperatureTolerance);
        double temperatureCost = config.temperaturePenaltyCoefficient * temperatureDeviation * temperatureDeviation * dt
            + config.temperatureToleranceCostCoefficient * temperatureTolerance * dt;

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
            + eaten * plantDigestionEfficiency;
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
