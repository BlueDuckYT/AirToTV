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

`World.stateHash()` folds the tick count, an RNG draw, fish count/energy, and algae energy
together every tick (SplitMix64 mixer). Its job is to give the determinism test
(`WorldDeterminismTest`) something concrete to compare; as more per-tick systems exist, they
should fold their own state into it too.

## Config (SPEC.md §3.4)

`com.fishsim.sim.config.SimConfig` is a plain field-only POJO loaded from JSON via Gson
(`ConfigLoader`). See `docs/CONFIG.md` for the field list. Missing fields fall back to the
Java field initializers, so a config file only needs to specify what it overrides.

`core` locates `configs/default.json` by searching upward from the working directory
(`ConfigLocator`), since the working directory at dev-time varies by how the app is launched.
`headless` takes an explicit `--config` path instead (SPEC.md §8), matching the CLI examples.
`ConfigLocator.findProjectRoot()` also resolves other repo-root-relative paths a loaded config
references (currently just `environment.mapImage`, Milestone 5) — `sim` opens whatever path it's
given with no cwd-search of its own, so translating a relative path into one that actually opens
is each launcher's job; `core`'s is non-trivial since its working directory is `assets/` (for
LibGDX's own internal-asset loading), not the repo root.

## Ecology and fish (SPEC.md §4.1–§4.4, §4.6 stage 1)

- `com.fishsim.sim.ecology.AlgaeGrid`: a uniform grid storing energy directly per cell (not a
  separate "density" converted at eating time). Grows logistically toward a per-cell cap each
  tick, then optionally diffuses to neighbors via an exact energy-conserving edge-flux exchange
  (visits every grid edge once; see the class doc for why a naive neighbor-average blur doesn't
  conserve exactly on an irregular boundary). `World.step()` calls `AlgaeGrid.step()` before the
  fish system runs, so fish eat from already-grown cells.
- `com.fishsim.sim.fish.FishPopulation`: struct-of-arrays fish storage (SPEC.md §2's preferred
  data-oriented/pooled-entity style). Fish are identified purely by array index; `remove()` is
  swap-remove, so an index is only stable within one tick.
- `com.fishsim.sim.fish.FishSystem`: per-tick behavior — gene-weighted steering will arrive with
  Milestone 3's genome; for now every fish uses the same `FishConfig` weights. Combines three
  steering forces (wander via a persistent random-walked heading, seek the richest nearby algae
  cell, soft fish-fish separation via the spatial hash), integrates drag-based physics, clamps to
  world bounds, then handles eating, basal metabolism (`mass^0.75`, Kleiber's law), movement cost
  (`speed² * mass`), aging, and death. Iterates fish **backward** so a mid-loop swap-remove is
  safe (the fish swapped into the current slot is always one already visited this tick).
- `com.fishsim.sim.spatial.SpatialHash` + `IntList`: a uniform-grid neighbor index (SPEC.md
  §4.4), rebuilt from scratch every tick but allocation-free to rebuild (bucket arrays are
  cleared and reused, not reallocated). Used today for fish-fish separation queries; food lookups
  don't need it since `AlgaeGrid` is already a grid. `queryRadius` filters to exact circular
  distance using caller-supplied position arrays, so results match a brute-force check exactly
  (`SpatialHashTest`).

Death currently destroys the dying fish's stored energy rather than returning it to the
environment — there's no corpse/detritus system yet (SPEC.md §4.2, arriving with predation in
Milestone 6). This is why `World.totalSystemEnergy()` can drop sharply when fish die off; it
never *increases* without algae growth, which is the invariant `WorldEnergyConservationTest`
actually checks (SPEC.md §11).

## Genetics (SPEC.md §5, §4.7)

- `com.fishsim.sim.genetics.GeneRegistry`: an ordered list of `GeneDef`s; a gene's registration
  order is its index into every `Genome`'s `float[]`. `GeneRegistry.STANDARD` is the sim's one
  registry, with `*_INDEX` constants for genes that specific systems (fish physics, rendering)
  need to read directly; generic code (future inspector/stats) should iterate `genes()` instead.
- `Genome`: one float per registered gene. `mutate()` implements SPEC.md §4.7 exactly — each gene
  independently has `mutationRate` chance to mutate, by Gaussian noise scaled by that gene's
  `mutationScale` (rarely, `rareMutationScaleMultiplier` times larger), clamped to range.
- `GeneticDistance`: weighted, range-normalized Euclidean distance (SPEC.md §5.2). Not used by
  anything yet (mate compatibility/speciation are Milestone 7) but built now as core genome
  infrastructure, per the SPEC.md §11 test list.
- Body mass and metabolism rate are read from the genome once at birth and cached in
  `FishPopulation`'s plain arrays (see the class doc) — the per-tick hot loop never touches a
  `Genome` object. `FishSystem.reproduce()` runs as a second pass after the main physics/death
  loop each tick: eligible fish (energy above their own `reproductionEnergyThreshold` gene) spawn
  `clutchSize` mutated-clone offspring, scattered near the parent, paying `clutchSize × eggEnergy`
  from their own energy.

## Tradeoffs (SPEC.md §12 Milestone 4)

`bodyLength` and `metabolismRate` each carry both a cost and a benefit, so selection has an actual
tradeoff to weigh rather than a one-directional pressure toward a gene's minimum:

- `bodyLength` doubles as mass, which costs more in basal metabolism and movement (Milestones
  2-3) but also raises the per-tick eating-rate ceiling (`eatRate × mass^0.75`, same exponent as
  basal metabolism, deliberately — see `docs/DECISIONS.md`).
- `metabolismRate` costs energy every tick but also scales `maxSpeed`/`maxAcceleration` via a
  cached `speedMultiplier = metabolismRate / GeneRegistry.METABOLISM_RATE_DEFAULT` in
  `FishPopulation` (same caching pattern as mass, for the same hot-loop reason).

`sim.world.WorldSelectionTest` verifies selection actually acts on this (SPEC.md's explicit
Milestone 4 requirement) by seeding a 50/50 mix of two genotypes and measuring which one a real
reproduction/death run under scarcity ends up dominated by, rather than asserting an assumed
direction. The measured result was not the first guess — see `docs/GENES.md`'s "What Milestone 4
changed" section and `docs/DECISIONS.md` for the full story.

## Environment (SPEC.md §4.9, Milestone 5)

- `com.fishsim.sim.environment.Biome`: resolved runtime form of a `BiomeSpec` (temperature,
  light, `foodGrowthMultiplier`, current vector, background hue).
- `BiomeMap`: a grid of `Biome`s loaded from a PNG (`javax.imageio` — part of the JDK's
  `java.desktop` module, not LibGDX, so still legal in `sim`) whose pixel colors are matched
  (nearest, for anti-aliased edges) against each biome's `mapColor`. The image's own pixel
  dimensions become the biome grid's resolution, independent of the algae grid's cell size.
  `BiomeMap.uniform()` skips image I/O entirely for tests and for a config with no `mapImage` set
  (see `EnvironmentConfig`'s doc — this is what keeps `new SimConfig()` filesystem-free, so every
  pre-Milestone-5 unit test still works unmodified).
- `Barrier`/`BarrierSet`: rectangular no-entry zones, toggleable at runtime (`setActive`) to
  script a vicariance event. A wall "with a gap" is just two barriers with space between them.
- `Environment`: the facade `FishSystem`/`AlgaeGrid`/rendering actually query — combines the
  biome map, barriers, and a depth gradient (`y=0` shallow/surface, increasing `y` is deeper):
  temperature drops linearly with depth, light attenuates exponentially (Beer-Lambert-like).

How this reaches fish: `FishSystem` adds the biome's current vector as a steering force, reverts
a move entirely if it would enter an active barrier (simple and correct as long as a barrier is
at least as thick as one tick's worth of max movement), and charges an energy penalty scaled by
how far the local temperature is from the fish's own `optimalTemperature` gene beyond its
`temperatureTolerance` gene (plus a small constant tax on tolerance width itself — otherwise wide
tolerance would be a free upgrade). `AlgaeGrid.step(config, environment)` scales each cell's
growth by its biome's `foodGrowthMultiplier`. See `docs/GENES.md` for the two new genes and
`docs/DECISIONS.md` for why `EnvironmentConfig` defaults to a single uniform biome with no image.

## Rendering (SPEC.md §7)

`FishSimApp` owns an `OrthographicCamera` for world-space rendering (panned/zoomed by
`CameraController`) and a separate screen-space `hudCamera` for the tick/mode/fps/population
readout, so the HUD doesn't pan or zoom with the world. Draw order: `EnvironmentRenderer` (biome
background tint + active barriers as solid rock) underneath, `AlgaeRenderer` (cells tinted by
energy, alpha-blended so the biome shows through barren cells) on top of that, `WorldRenderer`
(bounds outline) and `FishRenderer` on top of everything.
`FishRenderer` draws each fish as a small triangle: size from the `bodyLength` gene, hue from the
`bodyHue` gene, and saturation/brightness dimmed toward grey as energy runs low — so genome and
health are both visible without one drowning out the other. Real fish silhouettes (fins, eyes,
pattern) need more morphology genes than exist yet. `HsvColor` is a small shared HSV→RGB helper
(LibGDX's `Color` has no built-in HSV) used by both `FishRenderer` and `EnvironmentRenderer`.
