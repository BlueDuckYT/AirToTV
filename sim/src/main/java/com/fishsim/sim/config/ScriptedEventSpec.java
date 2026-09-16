package com.fishsim.sim.config;

/**
 * One scripted environmental event (SPEC.md §4.9: "environmental events ... should be togglable
 * and scriptable from config"), triggered at an exact tick. {@code FOOD_BOOM}/{@code FOOD_CRASH}
 * multiply algae growth for a duration; {@code DISASTER} is instantaneous — it directly kills
 * fish and/or clears algae within a rectangular region, "a disaster that wipes a region."
 */
public final class ScriptedEventSpec {

    public enum Type {
        FOOD_BOOM, FOOD_CRASH, DISASTER
    }

    /** Referenced by nothing else; useful for debugging/event-log messages. */
    public String id = "";

    public Type type = Type.FOOD_BOOM;

    public long triggerTick;

    /** FOOD_BOOM/FOOD_CRASH only; ignored (treated as instantaneous) for DISASTER. */
    public long durationTicks = 0;

    /** FOOD_BOOM/FOOD_CRASH only: algae growth multiplier while active (e.g. 2.0 = a boom, 0.2 = a crash). */
    public double growthMultiplier = 1.0;

    /** DISASTER only: the affected rectangle. */
    public double minX;
    public double minY;
    public double maxX;
    public double maxY;

    /** DISASTER only. */
    public boolean killFish = true;
    public boolean clearAlgae = true;

    public void validate() {
        if (id == null) {
            throw new IllegalArgumentException("scripted event id must not be null");
        }
        if (triggerTick < 0) {
            throw new IllegalArgumentException("scripted event '" + id + "': triggerTick must not be negative");
        }
        if (type != Type.DISASTER) {
            if (durationTicks <= 0) {
                throw new IllegalArgumentException("scripted event '" + id + "': durationTicks must be positive for " + type);
            }
            if (growthMultiplier < 0) {
                throw new IllegalArgumentException("scripted event '" + id + "': growthMultiplier must not be negative");
            }
        } else {
            if (maxX <= minX || maxY <= minY) {
                throw new IllegalArgumentException("scripted event '" + id + "': maxX/maxY must exceed minX/minY");
            }
        }
    }
}
