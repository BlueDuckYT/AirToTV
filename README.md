# Fish Evolution Simulator

A 2D aquatic ecosystem where fish carry genomes, compete for food, hunt and flee, reproduce with
mutation, and diverge into distinct species over thousands of generations — nothing about
species, predators, or strategies is hardcoded; it all emerges from genetics, energy economics,
and environmental pressure.

See `SPEC.md` for the full design spec (source of truth) and `docs/` for architecture, config,
gene, and decision documentation as the project grows.

Built with [LibGDX](https://libgdx.com/), generated with [gdx-liftoff](https://github.com/libgdx/gdx-liftoff).

## Modules

- `sim`: Pure Java simulation core — world, genome, ecology, speciation, stats. No LibGDX
  dependency, so it runs the same in a unit test, headless, or behind the renderer.
- `core`: LibGDX rendering, camera, input, UI. Reads `sim` state; never mutates it except by
  advancing ticks at tick boundaries.
- `lwjgl3`: Desktop launcher (LWJGL3 backend).
- `headless`: Plain-Java CLI for fast, graphics-free experiments (see `SPEC.md` §8).
- `configs`: JSON config presets (e.g. `configs/default.json`).

## Running

```bash
# Desktop app
./gradlew lwjgl3:run

# Headless experiment
./gradlew :headless:run --args="--config configs/default.json --seed 42 --ticks 500000 --out runs/run42"

# Tests
./gradlew test
```

### Desktop controls

- `Space`: pause / resume
- `.`: step one tick (while paused)
- `1` / `2` / `3` / `4`: 1x / 2x / 5x / 10x speed
- `M`: Max speed (simulate as fast as possible, render occasionally)
- `WASD` / arrow keys: pan camera
- Scroll wheel: zoom

## Gradle

This project uses [Gradle](https://gradle.org/) to manage dependencies. The Gradle wrapper is
included, so use `gradlew.bat` / `./gradlew`. Useful tasks:

- `build`: builds sources and archives of every project.
- `test`: runs unit tests.
- `lwjgl3:run`: starts the desktop application.
- `headless:run`: starts the headless CLI runner.
- `clean`: removes `build` folders.

Most tasks can be scoped to a single module with a `name:` prefix, e.g. `sim:test`.
