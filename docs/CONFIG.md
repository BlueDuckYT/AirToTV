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

More fields will be added here as milestones introduce them (food growth rates, energy costs,
mutation rates, biome definitions, ...) — SPEC.md §3.4 requires every tunable to be documented.
