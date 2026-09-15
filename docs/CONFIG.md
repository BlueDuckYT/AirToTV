# Config

All tunable simulation numbers live in JSON config files (SPEC.md §3.4), loaded into
`com.fishsim.sim.config.SimConfig`. A config file may omit any field; omitted fields fall back
to the defaults below. `configs/default.json` is the baseline preset.

| Field | Type | Default | Meaning |
|---|---|---|---|
| `tickRate` | double | `30.0` | Simulated ticks per simulated second. The fixed timestep (SPEC.md §3.2); must be positive. |
| `worldWidth` | double | `1000.0` | World width in world units. |
| `worldHeight` | double | `1000.0` | World height in world units. |
| `seed` | long | `1` | Default RNG seed (SPEC.md §3.3), used unless something overrides it (e.g. the headless runner's `--seed` flag). |
| `maxTicksPerFrame` | int | `10` | Safety cap on how many ticks a single real-time frame will simulate, so a stalled frame (GC pause, debugger breakpoint) can't spiral into simulating forever trying to catch up. Does not apply to `MAX` speed mode, which is time-budgeted instead (see `docs/ARCHITECTURE.md`). |

## `algae` (SPEC.md §4.2)

| Field | Type | Default | Meaning |
|---|---|---|---|
| `algae.cellSize` | double | `20.0` | Algae grid cell size in world units. |
| `algae.maxEnergyPerCell` | double | `10.0` | Energy cap per cell; growth approaches this asymptotically. |
| `algae.growthRate` | double | `0.05` | Energy a cell gains per tick, scaled down as it nears the cap (logistic-ish growth). Environmental input — this is where new energy legitimately enters the system (SPEC.md §4.1). |
| `algae.spreadRate` | double | `0.05` | Fraction of the energy difference between adjacent cells exchanged each tick ("spreads to neighbors"). Implemented as an exact energy-conserving flux (see `AlgaeGrid`), so it only redistributes, never creates. Kept within `[0, 0.25]` to avoid one tick's diffusion overshooting a neighbor's cap. `0` disables diffusion. |
| `algae.initialFillFraction` | double | `0.5` | Fraction of `maxEnergyPerCell` every cell starts with. |

## `fish` (SPEC.md §4.1, §4.3, §4.6 stage 1)

Body mass and metabolism rate are genome-driven (see `docs/GENES.md`); everything below is still
uniform across all fish.

| Field | Type | Default | Meaning |
|---|---|---|---|
| `fish.initialCount` | int | `200` | Fish spawned at world creation, at uniform-random positions. |
| `fish.maxPopulation` | int | `5000` | Hard cap: reproduction stops once this many fish are alive. A blunt safeguard against unbounded population growth (SPEC.md §11), not emergent carrying capacity — see `docs/DECISIONS.md`. |
| `fish.startingEnergy` | double | `5.0` | Energy each spawned fish starts with. |
| `fish.maxAgeTicks` | long | `30000` | Ticks a fish can live before dying of old age (1000 sim-seconds at the default tick rate). |
| `fish.maxSpeed` | double | `60.0` | Speed cap for a fish with the registry-default metabolismRate, world units/sim-second. Scaled per-fish by `metabolismRate / METABOLISM_RATE_DEFAULT` (Milestone 4 — see `docs/GENES.md`). |
| `fish.maxAcceleration` | double | `90.0` | Same idea as `maxSpeed`, for combined steering acceleration, world units/sim-second². |
| `fish.dragRetentionPerTick` | double | `0.96` | Fraction of velocity kept each tick after drag; `1` = no drag, `0` = stops instantly. |
| `fish.movementCostCoefficient` | double | `0.00008` | Movement cost per tick = `movementCostCoefficient * speed^2 * mass`. |
| `fish.reproductionScatterRadius` | double | `10.0` | How far (world units) a newborn is placed from its parent. |
| `fish.senseRadius` | double | `60.0` | How far (world units) a fish scans the algae grid for the richest nearby cell. |
| `fish.eatThreshold` | double | `1.0` | Minimum cell energy considered worth seeking out or eating. |
| `fish.eatRate` | double | `1.0` | Max energy a fish can strip from its current cell per tick, per unit of `mass^0.75` (Milestone 4 — a bigger `bodyLength` raises this ceiling, same scaling as basal metabolism). |
| `fish.digestionEfficiency` | double | `0.7` | Fraction of eaten energy actually retained; the rest is digestion loss (not created energy). |
| `fish.separationRadius` | double | `15.0` | Personal-space radius for the soft fish-fish separation steering force. |
| `fish.spatialCellSize` | double | `60.0` | Spatial hash cell size for fish neighbor queries (SPEC.md §4.4); should cover the largest interaction radius in use. |
| `fish.wanderWeight` | double | `30.0` | Steering weight for the wander behavior. |
| `fish.wanderJitter` | double | `0.15` | Std. dev. (radians) of the per-tick random walk applied to each fish's wander heading. Kept small relative to the drag relaxation time — see `docs/DECISIONS.md`. |
| `fish.seekFoodWeight` | double | `50.0` | Steering weight for heading toward nearby food. |
| `fish.separationWeight` | double | `100.0` | Steering weight for the fish-fish separation force. |

## `genetics` (SPEC.md §4.7)

| Field | Type | Default | Meaning |
|---|---|---|---|
| `genetics.mutationRate` | double | `0.1` | Per-gene probability of mutating at all, on each reproduction event. |
| `genetics.rareMutationChance` | double | `0.01` | Of the genes that do mutate, the fraction that get a rare large-effect mutation instead. |
| `genetics.rareMutationScaleMultiplier` | double | `5.0` | Multiplier applied to a gene's `mutationScale` for a rare mutation (helps escape local optima). |

## Example

```json
{
  "tickRate": 30,
  "worldWidth": 1000.0,
  "worldHeight": 1000.0,
  "seed": 1,
  "maxTicksPerFrame": 10
}
```

`algae` and `fish` may be omitted entirely (as in `configs/default.json` above) to take every
default listed in this file, or overridden partially — e.g. `{"fish": {"initialCount": 500}}`
keeps every other `fish.*` default.

More fields will be added here as milestones introduce them (mutation rates, biome definitions,
predation, ...) — SPEC.md §3.4 requires every tunable to be documented.
