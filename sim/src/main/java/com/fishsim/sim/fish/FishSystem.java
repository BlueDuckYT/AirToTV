package com.fishsim.sim.fish;

import com.fishsim.sim.config.FishConfig;
import com.fishsim.sim.ecology.AlgaeGrid;
import com.fishsim.sim.rng.Rng;
import com.fishsim.sim.spatial.IntList;
import com.fishsim.sim.spatial.SpatialHash;

/**
 * Per-tick fish behavior: gene-weighted steering (Milestone 2 uses fixed weights; genes arrive
 * in Milestone 3), movement physics, energy accounting, eating, aging, and death (SPEC.md §4.1,
 * §4.3, §4.4, §4.6 stage 1).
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

    public void step(FishPopulation fish, AlgaeGrid algae, FishConfig config, Rng rng, double tickSeconds) {
        rebuildSpatialHash(fish);
        int senseCellRadius = Math.max(1, (int) Math.ceil(config.senseRadius / algae.cellSize()));

        // Backward iteration lets a death swap-remove the current slot safely: the fish swapped
        // into slot i (from the current last-alive slot) is always one we've already visited
        // this tick, so nothing is skipped or double-processed.
        for (int i = fish.count() - 1; i >= 0; i--) {
            stepOneFish(i, fish, algae, config, rng, tickSeconds, senseCellRadius);
        }
    }

    private void rebuildSpatialHash(FishPopulation fish) {
        spatialHash.clear();
        for (int i = 0; i < fish.count(); i++) {
            spatialHash.insert(i, fish.x(i), fish.y(i));
        }
    }

    private void stepOneFish(int i, FishPopulation fish, AlgaeGrid algae, FishConfig config,
                              Rng rng, double dt, int senseCellRadius) {
        double px = fish.x(i);
        double py = fish.y(i);

        double ax = 0;
        double ay = 0;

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

        double accelMagnitude = Math.hypot(ax, ay);
        if (accelMagnitude > config.maxAcceleration) {
            double scale = config.maxAcceleration / accelMagnitude;
            ax *= scale;
            ay *= scale;
        }

        double vx = fish.vx(i) * config.dragRetentionPerTick + ax * dt;
        double vy = fish.vy(i) * config.dragRetentionPerTick + ay * dt;
        double speed = Math.hypot(vx, vy);
        if (speed > config.maxSpeed) {
            double scale = config.maxSpeed / speed;
            vx *= scale;
            vy *= scale;
            speed = config.maxSpeed;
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

        double mass = fish.mass(i);
        double movementCost = config.movementCostCoefficient * speed * speed * mass * dt;
        double basalMetabolism = config.metabolismRate * Math.pow(mass, 0.75) * dt;

        int newCx = algae.cellX(newX);
        int newCy = algae.cellY(newY);
        double eaten = algae.consume(newCx, newCy, config.eatRate * dt);

        double newEnergy = fish.energy(i) - movementCost - basalMetabolism + eaten * config.digestionEfficiency;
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
