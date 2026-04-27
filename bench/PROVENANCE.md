# The paired benchmark

`SignalsBench` measures two implementations inside a single Java
Microbenchmark Harness (JMH) run, through `@Param({"opt","ref"})`. That
matters because this is a shared machine. A run taken minutes after
another isn't comparable with it, and a slow drift in background load
looks exactly like a 20% improvement.

`opt` is the library. `ref` is a package-renamed copy of it, **generated,
not committed**. `rebase-ref.sh` produces it, the build runs that script in
`generate-sources`, and the directory stays gitignored. A checked-in copy
would be twelve files of duplication that drift without saying so, and
drift is precisely what stops the two arms being comparable.

## Measure a change

`ref` regenerates from whatever sits in `src/main` at build time, so:

1. Build the benchmark on the baseline tree, which snapshots `ref`.
2. Make the change to `src/main`.
3. Rebuild with `-Dexec.skip=true`, which leaves `ref` alone, and run.

Skip step 3 and both arms become the changed code, so the run measures
nothing but the harness noise floor. That floor is itself worth knowing,
and it's the normal resting state.

## Two traps, both already sprung here

**Harness symmetry.** `RefShapes.java` must stay a verbatim copy of
`Shapes.java` apart from the package and class name. A boxing fix once
landed in one and not the other, so one arm allocated an `Integer` per
operation and the other didn't. That manufactured a 16 B/op "improvement"
which was entirely the harness. `HarnessSymmetryTest` checks it, and CI
runs the check.

**Wall-clock.** Not usable here. Three disjoint-CI benchmark results
reversed sign on replication, one of them by 28 percentage points. Use
`instr-slope.sh`, which counts instructions retired. It covers only this
process's own work, so a neighbour stealing cycles can't touch it. It also
takes a two-point slope, which cancels Java Virtual Machine (JVM) startup
and just-in-time compilation. Its floor is about ±200 instr/op.
