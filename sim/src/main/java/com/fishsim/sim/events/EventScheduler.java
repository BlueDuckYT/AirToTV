package com.fishsim.sim.events;

import com.fishsim.sim.config.EventsConfig;
import com.fishsim.sim.config.ScriptedEventSpec;
import com.fishsim.sim.ecology.AlgaeGrid;
import com.fishsim.sim.environment.Environment;
import com.fishsim.sim.fish.FishPopulation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Applies environmental events every tick (SPEC.md §4.9, Milestone 10): seasons and gradual
 * climate shift as a combined temperature offset + food-growth multiplier, a day/night cycle
 * (Milestone 21) as a light multiplier, all layered onto {@link Environment} (see its class doc),
 * and scripted food booms/crashes/disasters from {@code EventsConfig.scriptedEvents}.
 * Deterministic — every input is the tick counter and config, never {@code Rng} — so this never
 * perturbs the simulation's one random stream (same reasoning {@code SpeciesNamer}'s golden-ratio
 * hue stepping already uses, SPEC.md §3.3).
 *
 * A disaster directly destroys fish/algae energy in its region rather than routing it to detritus
 * like an ordinary death does — that's the point of "wipes a region" (SPEC.md §4.9); it's a
 * sudden loss, not a redistribution, and still consistent with SPEC.md §11's "no energy created
 * from nothing" (destroying energy is always allowed; only creating it isn't).
 */
public final class EventScheduler {

    private double climateShiftAccumulated = 0;
    private final List<EnvironmentalEvent> events = new ArrayList<>();

    public void apply(long tick, EventsConfig config, Environment environment, FishPopulation fish, AlgaeGrid algae) {
        double temperatureOffset = 0;
        double growthMultiplier = 1.0;
        double lightMultiplier = 1.0;

        if (config.seasonsEnabled) {
            double phase = 2 * Math.PI * tick / (double) config.seasonPeriodTicks;
            temperatureOffset += Math.sin(phase) * config.seasonTemperatureAmplitude;
            growthMultiplier *= 1.0 + Math.sin(phase) * config.seasonGrowthAmplitude;
        }

        // Day/night cycle (SPEC.md §5.3: "activity cycle ... needs day/night cycle"), Milestone
        // 21: same sin-based cyclic modulation as seasons above, just a much shorter period.
        if (config.dayNightEnabled) {
            double phase = 2 * Math.PI * tick / (double) config.dayNightPeriodTicks;
            lightMultiplier *= 1.0 + Math.sin(phase) * config.dayNightLightAmplitude;
        }

        climateShiftAccumulated += config.climateShiftPerTick;
        temperatureOffset += climateShiftAccumulated;

        for (ScriptedEventSpec spec : config.scriptedEvents) {
            if (spec.type == ScriptedEventSpec.Type.DISASTER) {
                if (tick == spec.triggerTick) {
                    triggerDisaster(tick, spec, fish, algae);
                }
                continue;
            }
            if (tick == spec.triggerTick) {
                events.add(new EnvironmentalEvent(tick,
                    (spec.type == ScriptedEventSpec.Type.FOOD_BOOM ? "Food boom" : "Food crash")
                        + " '" + spec.id + "' began (x" + spec.growthMultiplier + " growth)"));
            }
            if (tick >= spec.triggerTick && tick < spec.triggerTick + spec.durationTicks) {
                growthMultiplier *= spec.growthMultiplier;
            }
            if (tick == spec.triggerTick + spec.durationTicks) {
                events.add(new EnvironmentalEvent(tick,
                    (spec.type == ScriptedEventSpec.Type.FOOD_BOOM ? "Food boom" : "Food crash") + " '" + spec.id + "' ended"));
            }
        }

        environment.setGlobalTemperatureOffset(temperatureOffset);
        environment.setGlobalGrowthMultiplier(growthMultiplier);
        environment.setGlobalLightMultiplier(lightMultiplier);
    }

    private void triggerDisaster(long tick, ScriptedEventSpec spec, FishPopulation fish, AlgaeGrid algae) {
        int killed = 0;
        if (spec.killFish) {
            for (int i = fish.count() - 1; i >= 0; i--) {
                double x = fish.x(i);
                double y = fish.y(i);
                if (x >= spec.minX && x <= spec.maxX && y >= spec.minY && y <= spec.maxY) {
                    fish.remove(i);
                    killed++;
                }
            }
        }
        if (spec.clearAlgae) {
            int minCx = algae.cellX(spec.minX);
            int maxCx = algae.cellX(spec.maxX);
            int minCy = algae.cellY(spec.minY);
            int maxCy = algae.cellY(spec.maxY);
            for (int cy = minCy; cy <= maxCy; cy++) {
                for (int cx = minCx; cx <= maxCx; cx++) {
                    algae.setEnergyAt(cx, cy, 0);
                }
            }
        }
        events.add(new EnvironmentalEvent(tick, "Disaster '" + spec.id + "' struck (" + killed + " fish lost)"));
    }

    public List<EnvironmentalEvent> events() {
        return Collections.unmodifiableList(events);
    }

    /** Save/load only (SPEC.md §9) — the accumulated climate-shift offset directly affects future temperature, so it must round-trip exactly. */
    public double climateShiftAccumulated() {
        return climateShiftAccumulated;
    }

    /** Save/load only (SPEC.md §9). */
    public void restoreFrom(double climateShiftAccumulated, List<EnvironmentalEvent> restoredEvents) {
        this.climateShiftAccumulated = climateShiftAccumulated;
        events.clear();
        events.addAll(restoredEvents);
    }
}
