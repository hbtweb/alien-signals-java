# Verification

Two oracles, because they fail in different ways.

## First oracle, upstream's conformance suite

alien-signals runs
[`reactive-framework-test-suite`](https://www.npmjs.com/package/reactive-framework-test-suite),
179 cases across 14 sections, in its own `conformance.spec.ts`. This port
transcribes all 179 into `src/test/java/.../conformance/`, one JUnit test
each, keeping upstream's case numbers so a failure reads straight against the
TypeScript original.

One extra case covers what upstream can't express. `#28b` writes the same
unboxed value at 1000, outside the Integer cache. JavaScript never boxes a
number, so `1000 !== 1000` is already false there. In Java the case separates
identity from value equality.

The *Behavioural Differences* section characterises rather than conforms.
Upstream's cases there return a classification, because more than one answer
is legitimate. Each one asserts against upstream's own answer, taken by
running those cases against the vendored build. Thirteen match. The rest differ by design
over `NaN`, where `Double.equals` compares by `doubleToLongBits` and so
treats `NaN` equal to itself.

## Second oracle, differential fuzzing against the real upstream

`DifferentialTest` generates randomised graphs and operation sequences, then
runs each one against this port and against the unmodified
`alien-signals@3.2.1` ES-module build under Node. The repository vendors that
build under `src/test/resources/upstream/`. The test compares the full trace:
every computed function, every effect body, every cleanup, each with its
value. So a divergence in *recomputation count* fails, and not merely a wrong
final answer.

Scenarios include writes from inside effect and computed bodies, nested
effects, conditional throws, disposal mid-run, batches, and untracked reads.
Half of them carry each signal value in a fresh one-element wrapper, so every
write is equal without being the same object. That half runs with
`Signals.UPSTREAM`.

Java generates the scenarios and ships them to the JavaScript side in JSON, so
neither side owns a random-number generator the other must match. That's how a
cross-language fuzzer stops comparing the same thing without saying so.

This oracle needs Node. The test skips when Node is missing, which is right
on a laptop and wrong in CI, so `-Ddifferential.required=true` turns a skip
into a failure, and CI sets it.

## What they pin down

Mutation testing, which means breaking one behaviour and checking that
something fails:

| deliberate break | conformance | differential |
|---|---|---|
| `innerWrite` Recursed marking removed | none | 22 fail |
| `runDepth` never fed to propagate | none | 22 fail |
| `shallowPropagate` RecursedCheck exclusion removed | none | 38 fail |
| `flush` finally re-mark removed | none | 4 fail |
| `HasChildEffect` dep purge switched off | none | 66 fail |
| `notify` span reversal removed | none | 42 fail |
| `checkDirty` disposed-sub guard removed | 1 fail | 2 fail |
| `checkDirty` reads `dep.subs` after `update` | 1 error | none |
| default gate applied to wrappers | none | 292 fail |

**The hand-written cases caught two of these.** The fuzzer caught seven. At
first it caught *none*, because its generated effects only *read*. Once the
generator grew inner writes, nested effects, conditional throws, and mid-run
disposal, it lit up. When a fuzzer catches nothing, suspect the generator
before the code.

**A fuzzer's value domain scopes every claim it makes.** At first every
generated value was a small `int`: unboxed in JavaScript, an `Integer` under
`Objects.equals` in Java. In that domain the two change-detection gates
provably coincide. "1000 scenarios match upstream" was true, and bounded
without saying so. The wrapper half exists to cover that, and the last row of
the table shows how big the gap was.

## The one break neither oracle kills

Starting a computed at `Mutable|Dirty` instead of `None` survives all 1226
tests. `flags == 0` holds only before a computed's first read, and the two
paths converge on the same flags, value, and dep set. `updateComputed` also
bumps `cycle`. That counter only rises, so it can make link versions differ
but can't make them match falsely. It returns a changed-flag too, which gets
dropped, because a fresh computed has no subscribers to shallow-propagate to.
Reasoned and tested hard, not proven.

## Change-detection gate, measured

Writing a value that's equal without being the same object, in both
runtimes:

| value kind | upstream `!==` | default `VALUE` | |
|---|---|---|---|
| number, boolean | skips | skips | agree |
| string | skips | skips | agree |
| class without `equals` override | re-runs | re-runs | agree |
| **collection, map, record** | **re-runs** | **skips** | **diverge** |

Writing back the same reference skips in both, for every kind.

Neither substrate does what the shorthand suggests. JavaScript is no pure
reference gate, because it compares unboxed values by value. Java is no pure
value gate, because for a class with no `equals` override it compares by
identity. They agree at both ends and disagree in the middle, over wrappers.
`Signals.UPSTREAM` mirrors the JavaScript split exactly and matches on every
row. `GatingTest` locks the table.
