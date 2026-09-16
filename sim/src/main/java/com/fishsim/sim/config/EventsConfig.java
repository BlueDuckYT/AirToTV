package com.fishsim.sim.config;

import java.util.ArrayList;
import java.util.List;

/**
 * Tunables for environmental events (SPEC.md §4.9, Milestone 10). Everything here defaults to
 * disabled/empty, so an existing config that never mentions {@code events} behaves exactly as it
 * did before this existed — {@code com.fishsim.sim.events.EventScheduler} applies a strictly
 * neutral offset/multiplier (0 and 1.0) when nothing is configured.
 */
public final class EventsConfig {

    /** Cyclic modulation of temperature and food growth — a "year." */
    public boolean seasonsEnabled = false;

    /** Ticks per full season cycle. */
    public long seasonPeriodTicks = 9000;

    /** +/- degrees around each biome's own base temperature, at the seasonal cycle's peak. */
    public double seasonTemperatureAmplitude = 5.0;

    /** +/- fraction around 1.0x food growth, at the seasonal cycle's peak. */
    public double seasonGrowthAmplitude = 0.3;

    /** Degrees/tick, applied cumulatively for the whole run — gradual climate shift. {@code 0} disables it. */
    public double climateShiftPerTick = 0.0;

    /** Food booms/crashes and disasters, each firing at its own {@code triggerTick}. */
    public List<ScriptedEventSpec> scriptedEvents = new ArrayList<>();

    public void validate() {
        if (seasonPeriodTicks <= 0) {
            throw new IllegalArgumentException("events.seasonPeriodTicks must be positive, was " + seasonPeriodTicks);
        }
        if (seasonTemperatureAmplitude < 0) {
            throw new IllegalArgumentException("events.seasonTemperatureAmplitude must not be negative");
        }
        if (seasonGrowthAmplitude < 0) {
            throw new IllegalArgumentException("events.seasonGrowthAmplitude must not be negative");
        }
        for (ScriptedEventSpec spec : scriptedEvents) {
            spec.validate();
        }
    }
}
