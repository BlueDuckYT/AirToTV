# Decisions

Places where a design choice in `SPEC.md` turned out to need a concrete pick the spec left open,
or where we deviated from the obvious reading — and why (SPEC.md §13).

## Milestone 1

**Gson for config JSON in `sim`, not LibGDX's `Json`.** `sim` must never depend on LibGDX
(SPEC.md §3.1), so `com.badlogic.gdx.utils.Json` isn't available to it. Gson is a small,
well-established, dependency-light JSON library that works the same in a unit test, the headless
CLI, and eventually inside `core`. `core`/`lwjgl3`/`headless` could still use LibGDX's `Json` for
anything LibGDX-specific later, but sharing one JSON library for `SimConfig` avoids maintaining
two parsers for the same file format.

**`headless` does not use `gdx-backend-headless`.** The gdx-liftoff scaffold generated a
headless module that runs an `ApplicationListener` through LibGDX's headless backend. Since
`sim` has no LibGDX dependency and the headless runner (SPEC.md §8) only needs to construct a
`World`, loop `step()`, and write files, pulling in the LibGDX application lifecycle added
nothing but startup overhead and an extra dependency on `core`. `headless` is now a plain Java
`application` module depending only on `sim`.

**Package base renamed from `io.github.some_example_name` to `com.fishsim`.** Purely a scaffold
default; renamed for readability once real modules existed.

**`FixedTimestepAccumulator` lives in `sim`, not `core`.** It's pure math (converts real delta
time into a tick count) with no LibGDX dependency, so it can be unit tested directly and reused
by any future driver (headless real-time throttling, a test harness) without pulling in
rendering code.
