# Architecture

See `SPEC.md` for the full design. This document tracks how the codebase is actually organized
as it grows, milestone by milestone.

## Modules

```
sim/       Pure Java. World, fish, genome, ecology, speciation, stats. No LibGDX imports, ever.
core/      LibGDX rendering, camera, input, UI. Reads sim state; never mutates it except by
           calling World.step() at tick boundaries.
lwjgl3/    Desktop launcher (LWJGL3 backend).
headless/  Plain-Java CLI runner for fast, graphics-free experiments. Does not depend on
           LibGDX at all, only on sim.
configs/   JSON world/config presets, e.g. configs/default.json.
docs/      This directory.
```

`sim` is a `java-library` Gradle module with no LibGDX dependency of any kind — that's the hard
rule from SPEC.md §3.1. `core` depends on `sim` plus LibGDX. `lwjgl3` and `headless` are thin
launchers; `lwjgl3` depends on `core`, `headless` depends only on `sim`.

## Simulation loop (SPEC.md §3.2)

`com.fishsim.sim.world.World` is the simulation root: pure state plus a `step()` method that
advances exactly one fixed tick. It has no notion of wall-clock time — something else decides
*when* to call `step()`:

- **core** (`FishSimApp`) uses `com.fishsim.sim.time.FixedTimestepAccumulator` to convert each
  LibGDX frame's real delta time into a whole number of ticks, respecting the user's chosen
  speed (pause / 1x / 2x / 5x / 10x) via `TimeControl`. A `MAX` mode instead runs `step()` in a
  tight loop for a fixed real-time budget per frame ("run as many ticks as possible, render
  occasionally").
- **headless** (`HeadlessRunner`) just calls `step()` in a tight loop for the requested tick
  count — no accumulator needed since there's no frame to synchronize with.

`FixedTimestepAccumulator` lives in `sim`, not `core`, even though only `core` uses it today:
it's pure math with no rendering dependency, so it's cheap to unit test in isolation, and
`headless` could reuse it later (e.g. to simulate at a bounded real-time rate for a livestream).

## Determinism (SPEC.md §3.3)

`com.fishsim.sim.rng.Rng` wraps `SplittableRandom` and is the *only* permitted source of
randomness in `sim`. `World` owns one `Rng`; subsystems that need their own independent stream
(a fish, a region) should call `Rng.split()` rather than sharing the parent stream, so that
adding/removing draws in one subsystem doesn't perturb another's sequence.

`World.stateHash()` folds the tick count and an RNG draw together every tick (SplitMix64 mixer).
It's currently a placeholder with no gameplay meaning — its only job is to give the determinism
test (`WorldDeterminismTest`) something concrete to compare. Once real per-tick systems exist
(movement, energy, ...), they should fold their own state into it too.

## Config (SPEC.md §3.4)

`com.fishsim.sim.config.SimConfig` is a plain field-only POJO loaded from JSON via Gson
(`ConfigLoader`). See `docs/CONFIG.md` for the field list. Missing fields fall back to the
Java field initializers, so a config file only needs to specify what it overrides.

`core` locates `configs/default.json` by searching upward from the working directory
(`ConfigLocator`), since the working directory at dev-time varies by how the app is launched.
`headless` takes an explicit `--config` path instead (SPEC.md §8), matching the CLI examples.

## Rendering (SPEC.md §7)

Milestone 1 only draws the world bounds and a reference grid (`WorldRenderer`) — there's no
fish, food, or biome data yet. `FishSimApp` owns an `OrthographicCamera` for world-space
rendering (panned/zoomed by `CameraController`) and a separate screen-space `hudCamera` for the
tick/mode/fps readout, so the HUD doesn't pan or zoom with the world.
