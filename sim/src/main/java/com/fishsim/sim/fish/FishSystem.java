package com.fishsim.sim.fish;

import com.fishsim.sim.config.FishConfig;
import com.fishsim.sim.config.GeneticsConfig;
import com.fishsim.sim.ecology.AlgaeGrid;
import com.fishsim.sim.environment.Environment;
import com.fishsim.sim.genetics.GeneRegistry;
import com.fishsim.sim.genetics.Genome;
import com.fishsim.sim.rng.Rng;
import com.fishsim.sim.spatial.IntList;
import com.fishsim.sim.spatial.SpatialHash;

/**
 * Per-tick fish behavior: steering (still fixed weights — no gene weights them yet), movement
 * physics, energy accounting, eating, aging, death, and asexual reproduction (SPEC.md §4.1,
 * §4.3, §4.4, §4.6 stage 1, §4.7). bodyLength and metabolismRate are gene-driven and, as of
 * Milestone 4, each carries both a cost and a modeled benefit (see docs/DECISIONS.md) so
 * selection has a real tradeoff to act on rather than a one-directional pressure. As of
 * Milestone 5, the {@link Environment} (biome, depth gradient, barriers, SPEC.md §4.9) also
 * shapes movement (current, barrier collision) and energy (temperature penalty).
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

    public void step(FishPopulation fish, AlgaeGrid algae, Environment environment, FishConfig config,
                      GeneticsConfig geneticsConfig, Rng rng, double tickSeconds) {
        rebuildSpatialHash(fish);
        int senseCellRadius = Math.max(1, (int) Math.ceil(config.senseRadius / algae.cellSize()));

        // Backward iteration lets a death swap-remove the current slot safely: the fish swapped
        // into slot i (from the current last-alive slot) is always one we've already visited
        // this tick, so nothing is skipped or double-processed.
        for (int i = fish.count() - 1; i >= 0; i--) {
            stepOneFish(i, fish, algae, environment, config, rng, tickSeconds, senseCellRadius);
        }

        // Separate pass, over the post-death population only: a fish that died this tick can't
        // reproduce, and newborns (appended past the pre-reproduction count) don't reproduce
        // again in the same tick they're born.
        reproduce(fish, config, geneticsConfig, rng);
    }

    private void reproduce(FishPopulation fish, FishConfig config, GeneticsConfig geneticsConfig, Rng rng) {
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

            double px = fish.x(i);
            double py = fish.y(i);
            for (int c = 0; c < clutchSize; c++) {
                Genome childGenome = parent.mutate(GeneRegistry.STANDARD, geneticsConfig, rng);
                double angle = rng.nextDouble(0, Math.PI * 2);
                double radius = rng.nextDouble(0, config.reproductionScatterRadius);
                double childX = clamp(px + Math.cos(angle) * radius, 0, worldWidth);
                double childY = clamp(py + Math.sin(angle) * radius, 0, worldHeight);
                fish.spawn(childX, childY, eggEnergy, childGenome);
            }
            fish.setEnergy(i, fish.energy(i) - totalCost);
        }
    }

    private static double clamp(double v, double min, double max) {
        return Math.min(Math.max(v, min), max);
    }

    private void rebuildSpatialHash(FishPopulation fish) {
        spatialHash.clear();
        for (int i = 0; i < fish.count(); i++) {
            spatialHash.insert(i, fish.x(i), fish.y(i));
        }
    }

    private void stepOneFish(int i, FishPopulation fish, AlgaeGrid algae, Environment environment, FishConfig config,
                              Rng rng, double dt, int senseCellRadius) {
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
        double movementCost = config.movementCostCoefficient * speed * speed * mass * dt;
        double massScaling = Math.pow(mass, 0.75); // Kleiber's law
        double basalMetabolism = fish.metabolismRate(i) * massScaling * dt;

        // Temperature (SPEC.md §4.9, §5.3): a penalty beyond the fish's tolerance window around
        // its own optimum, plus a small constant tax for how wide that window is (so tolerance
        // isn't a free upgrade) — see optimalTemperature/temperatureTolerance in GeneRegistry.
        double envTemperature = environment.temperatureAt(newX, newY);
        double optimalTemperature = fish.genome(i).get(GeneRegistry.OPTIMAL_TEMPERATURE_INDEX);
        double temperatureTolerance = fish.genome(i).get(GeneRegistry.TEMPERATURE_TOLERANCE_INDEX);
        double temperatureDeviation = Math.max(0, Math.abs(envTemperature - optimalTemperature) - temperatureTolerance);
        double temperatureCost = config.temperaturePenaltyCoefficient * temperatureDeviation * temperatureDeviation * dt
            + config.temperatureToleranceCostCoefficient * temperatureTolerance * dt;

        // bodyLength's modeled upside (Milestone 4): a bigger mouth eats more per tick, scaled
        // the same way as basal metabolism (mass^0.75) so bodyLength's basal-cost-to-intake
        // *ratio* doesn't itself depend on size — the real tradeoff is that movement cost is
        // still linear in mass while intake isn't, and reproduction thresholds are flat absolute
        // energy amounts, not mass-scaled (see docs/DECISIONS.md for the resulting dynamics).
        int newCx = algae.cellX(newX);
        int newCy = algae.cellY(newY);
        double eaten = algae.consume(newCx, newCy, config.eatRate * massScaling * dt);

        double newEnergy = fish.energy(i) - movementCost - basalMetabolism - temperatureCost
            + eaten * config.digestionEfficiency;
        long newAge = fish.age(i) + 1;

        if (newEnergy <= 0 || newAge >= config.maxAgeTicks) {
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
