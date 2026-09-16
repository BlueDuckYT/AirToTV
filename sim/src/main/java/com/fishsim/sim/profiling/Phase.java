package com.fishsim.sim.profiling;

/** Named per-tick phases (SPEC.md §10: "a lightweight profiler overlay showing time spent in sensing, behavior, physics, ecology, speciation, and rendering"). {@code RENDERING} is recorded by {@code core}, not {@code sim} — see {@code TickProfiler}'s class doc. */
public enum Phase {
    /** Scripted/seasonal environmental events (SPEC.md §4.9). */
    EVENTS,
    /** Algae growth and diffusion. */
    ECOLOGY,
    /** The main per-fish pass: sensing, steering/brain decisions, and movement physics are fused in one loop (see {@code FishSystem.stepOneFish}), so they're timed together rather than split into SPEC.md's finer "sensing"/"behavior"/"physics" categories. */
    FISH_MOVEMENT,
    REPRODUCTION,
    PREDATION,
    SPECIATION,
    /** {@code core}-only: everything from {@code ScreenUtils.clear} through the VisUI stage draw. */
    RENDERING
}
