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
| `fish.temperaturePenaltyCoefficient` | double | `0.002` | Energy/tick per (degrees beyond `temperatureTolerance`)². See the `optimalTemperature`/`temperatureTolerance` genes, `docs/GENES.md`. |
| `fish.temperatureToleranceCostCoefficient` | double | `0.0005` | Energy/tick per unit of `temperatureTolerance` — that gene's constant maintenance cost, charged even exactly at the optimum. |

## `genetics` (SPEC.md §4.7)

| Field | Type | Default | Meaning |
|---|---|---|---|
| `genetics.mutationRate` | double | `0.1` | Per-gene probability of mutating at all, on each reproduction event. |
| `genetics.rareMutationChance` | double | `0.01` | Of the genes that do mutate, the fraction that get a rare large-effect mutation instead. |
| `genetics.rareMutationScaleMultiplier` | double | `5.0` | Multiplier applied to a gene's `mutationScale` for a rare mutation (helps escape local optima). |

## `environment` (SPEC.md §4.9, Milestone 5)

Defaults to a single uniform biome and no map image, so `new SimConfig()` needs no filesystem
access — see `docs/DECISIONS.md`. `y` is depth: `0` is shallow/surface, increasing `y` is deeper.

| Field | Type | Default | Meaning |
|---|---|---|---|
| `environment.mapImage` | string or `null` | `null` | Path (repo-root-relative, like the main config file) to a PNG whose pixel colors are matched against each biome's `mapColor`. `null`/empty means "no map, use `biomes[0]` everywhere." The image's own pixel dimensions become the biome grid's resolution. |
| `environment.biomes` | list of biome | one default biome | See the sub-table below. |
| `environment.barriers` | list of barrier | `[]` | See the sub-table below. |
| `environment.lightAttenuationPerUnitDepth` | double | `0.0015` | Fraction of light lost per world unit of depth (exponential/Beer-Lambert-like: `light = biome.light * exp(-k*y)`). |
| `environment.temperatureDropPerUnitDepth` | double | `0.01` | Degrees lost per world unit of depth (linear). |

Each entry in `environment.biomes`:

| Field | Type | Default | Meaning |
|---|---|---|---|
| `id` | string | — (required) | Referenced by nothing else yet; useful for debugging/future UI. |
| `mapColor` | string | `"#000000"` | Hex color (`#RRGGBB`) matched (nearest) against `mapImage` pixels. |
| `temperature` | double | `15.0` | Baseline temperature before the depth gradient. Matches `optimalTemperature`'s gene default. |
| `light` | double | `1.0` | Baseline light before depth attenuation. |
| `foodGrowthMultiplier` | double | `1.0` | Multiplies the algae grid's `growthRate` for cells in this biome. |
| `currentX` / `currentY` | double | `0.0` | Steady push (world units/sim-second²) applied to fish in this biome, same as any other steering force. |
| `backgroundHue` | float | `0.55` | Hue `[0,1]` for rendering and future camouflage (Milestone 6). |

Each entry in `environment.barriers`:

| Field | Type | Default | Meaning |
|---|---|---|---|
| `id` | string | — (required) | Referenced at runtime by `BarrierSet.setActive(id, bool)` to script a vicariance event. |
| `minX`/`minY`/`maxX`/`maxY` | double | — (required) | The rectangle fish can't enter while `active`. A wall "with a gap" is just two barriers with space between them. |
| `active` | boolean | `true` | Whether the barrier currently blocks movement. |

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

`algae`, `fish`, `genetics`, and `environment` may be omitted entirely (as in the minimal example
above) to take every default listed in this file, or overridden partially — e.g.
`{"fish": {"initialCount": 500}}` keeps every other `fish.*` default. `configs/default.json`
overrides `environment` with a real four-biome map (`configs/maps/default.png`) and an example
(inactive) barrier; see that file for a complete, realistic `environment` block.

More fields will be added here as milestones introduce them (predation, senses, ...) — SPEC.md
§3.4 requires every tunable to be documented.
