package io.github.hbtweb.aliensignals.conformance;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Inner Write — writes originating inside an effect or computed body.
 *
 * <p>This is the section that exercises the {@code innerWrite} flag threaded
 * into propagate and the {@code runDepth} counter that supplies it, neither of
 * which existed before the 3.2.1 port.
 *
 * <p>Six of the 29 cases accept a range rather than one value, because upstream
 * does: a framework may legitimately forbid writes from inside a computed.
 * Those are transcribed with the same tolerance rather than pinned to this
 * library's choice.
 */
final class InnerWrite {

    private InnerWrite() {}

    static Map<String, Consumer<Fw>> cases() {
        Map<String, Consumer<Fw>> c = new LinkedHashMap<>();

        c.put("#50 effect writes back to signal", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);

            fw.effect(() -> b.write(a.read() * 2));

            Expect.toBe(b.read(), 0);
            a.write(5);
            Expect.toBe(b.read(), 10);
        });

        c.put("#51 effect cleanup modifying dependency does not retrigger", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] runs = {0};

            fw.effectWithCleanup(() -> {
                runs[0]++;
                a.read();
                return () -> a.write(999);
            });
            Expect.toBe(runs[0], 1);

            a.write(1);
            Expect.toBeGreaterThanOrEqual(runs[0], 2);
            Expect.toBeLessThanOrEqual(runs[0], 3);
        });

        c.put("#52 computed writing to signal", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> sideChannel = fw.signal(0);

            try {
                Fw.Comp<Integer> cc = fw.computed(() -> {
                    int v = a.read();
                    sideChannel.write(v * 10);
                    return v;
                });
                cc.read();
            } catch (RuntimeException e) {
                return;  // computed side effects forbidden — a valid choice
            }

            Expect.toBe(sideChannel.read(), 0);
        });

        c.put("#53 inner write: only final value observed", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            List<Integer> values = new ArrayList<>();

            fw.effect(() -> values.add(a.read()));
            Expect.toBe(values, List.of(0));

            a.write(1);
            a.write(2);
            a.write(3);
            Expect.toBe(values.get(values.size() - 1), 3);
        });

        c.put("#54 inner mutations propagate until changes settle", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);

            fw.effect(() -> {
                if (a.read() > 0 && b.read() == 0) {
                    b.write(a.read());
                }
            });

            a.write(5);
            Expect.toBe(b.read(), 5);
        });

        c.put("#56 effect re-scheduled after reading from derived then writing", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(a::read);
            List<Integer> values = new ArrayList<>();

            fw.effect(() -> values.add(b.read()));
            Expect.toBe(values, List.of(0));

            a.write(1);
            Expect.toBe(values.get(values.size() - 1), 1);
        });

        c.put("#112 computed side-effect doesn't affect sibling computeds", fw -> {
            Fw.Sig<Integer> src = fw.signal(0);
            Fw.Sig<Integer> sideChannel = fw.signal(0);

            Fw.Comp<Integer> writer;
            try {
                writer = fw.computed(() -> {
                    int v = src.read();
                    sideChannel.write(v * 10);
                    return v;
                });
                writer.read();
            } catch (RuntimeException e) {
                return;
            }

            Fw.Comp<Integer> reader = fw.computed(sideChannel::read);
            Expect.toBe(reader.read(), 0);

            src.write(1);
            writer.read();
            Expect.toBe(reader.read(), 10);
        });

        c.put("#114 inner write final value unchanged: no downstream notification", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] effectRuns = {0};
            int[] downstreamRuns = {0};

            try {
                fw.effect(() -> {
                    effectRuns[0]++;
                    if (effectRuns[0] > 20) throw new IllegalStateException("bail");
                    int v = a.read();
                    if (v == 1) a.write(0);
                });

                Fw.Comp<Integer> cc = fw.computed(a::read);
                fw.effect(() -> { cc.read(); downstreamRuns[0]++; });

                int downstreamBefore = downstreamRuns[0];
                a.write(1);

                Expect.toBe(a.read(), 0);
                Expect.toBeLessThanOrEqual(downstreamRuns[0], downstreamBefore + 1);
            } catch (RuntimeException e) {
                // upstream swallows here too
            }
        });

        c.put("#133 listener writes back: second listener skipped if no net change", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            List<Integer> values1 = new ArrayList<>();
            List<Integer> values2 = new ArrayList<>();

            fw.effect(() -> {
                int v = a.read();
                values1.add(v);
                if (v == 1) a.write(0);
            });

            fw.effect(() -> values2.add(a.read()));

            a.write(1);

            Expect.toBe(a.read(), 0);
            Expect.toBe(values2.get(values2.size() - 1), 0);
        });

        c.put("#134 listener writes back: second listener gets final value", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            List<Integer> finalValues = new ArrayList<>();

            fw.effect(() -> {
                int v = a.read();
                if (v == 1) a.write(10);
            });

            fw.effect(() -> finalValues.add(a.read()));

            a.write(1);
            Expect.toBe(a.read(), 10);
            Expect.toBe(finalValues.get(finalValues.size() - 1), 10);
        });

        c.put("#135 chained computed inner write: downstream only sees settled", fw -> {
            Fw.Sig<Integer> src = fw.signal(0);
            Fw.Sig<Integer> target = fw.signal(0);

            Fw.Comp<Integer> c1;
            try {
                c1 = fw.computed(() -> {
                    int v = src.read();
                    target.write(v * 10);
                    return v;
                });
                c1.read();
            } catch (RuntimeException e) {
                return;
            }

            Fw.Comp<Integer> c2 = fw.computed(target::read);
            Expect.toBe(c2.read(), 0);

            src.write(1);
            c1.read();
            Expect.toBe(target.read(), 10);
            Expect.toBe(c2.read(), 10);
        });

        c.put("#136 computed inner write unchanged: no downstream notification", fw -> {
            Fw.Sig<Integer> src = fw.signal(0);
            Fw.Sig<Integer> side = fw.signal(0);

            Fw.Comp<Integer> cc;
            try {
                cc = fw.computed(() -> { int v = src.read(); side.write(0); return v; });
                cc.read();
            } catch (RuntimeException e) { return; }

            int[] downstreamRuns = {0};
            fw.effect(() -> { side.read(); downstreamRuns[0]++; });
            downstreamRuns[0] = 0;

            src.write(1);
            cc.read();
            Expect.toBeLessThanOrEqual(downstreamRuns[0], 1);
        });

        c.put("#137 computed inner write changed: downstream notified", fw -> {
            Fw.Sig<Integer> src = fw.signal(0);
            Fw.Sig<Integer> side = fw.signal(0);

            Fw.Comp<Integer> cc;
            try {
                cc = fw.computed(() -> { int v = src.read(); side.write(v * 100); return v; });
                cc.read();
            } catch (RuntimeException e) { return; }

            src.write(1);
            cc.read();
            Expect.toBe(side.read(), 100);
        });

        c.put("#138 independent computeds sharing source, one inner-writes", fw -> {
            Fw.Sig<Integer> src = fw.signal(0);
            Fw.Sig<Integer> shared = fw.signal(0);

            Fw.Comp<Integer> writer;
            try {
                writer = fw.computed(() -> { int v = src.read(); shared.write(v * 10); return v; });
                writer.read();
            } catch (RuntimeException e) { return; }

            Fw.Comp<Integer> reader = fw.computed(() -> shared.read() + 1);
            Expect.toBe(shared.read(), 0);
            Expect.toBe(reader.read(), 1);

            src.write(2);
            writer.read();
            Expect.toBe(shared.read(), 20);
            Expect.toBe(reader.read(), 21);
        });

        c.put("#172 computed writing to own dep: never caches", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] computeCalls = {0};

            try {
                Fw.Comp<Integer> cc = fw.computed(() -> {
                    computeCalls[0]++;
                    a.write(a.read() + 1);
                    return a.read();
                });

                cc.read();
                int callsAfterFirst = computeCalls[0];

                cc.read();
                Expect.toBeGreaterThan(computeCalls[0], callsAfterFirst);
            } catch (RuntimeException e) {
                // cycle detection is also valid
            }
        });

        // The case that pins down innerWrite: it branches on whether the effect
        // re-runs after writing its own upstream, and asserts a DIFFERENT final
        // state for each branch. A framework that fails to mark the write as
        // inner settles in the other branch and fails the follow-up assertions.
        c.put("#180 inner write through computed chain resets signal", fw -> {
            Fw.Sig<Boolean> s = fw.signal(false);
            Fw.Comp<Boolean> cc = fw.computed(s::read);
            int[] runs = {0};

            fw.effect(() -> {
                runs[0]++;
                if (cc.read()) s.write(false);
            });

            Expect.toBe(runs[0], 1);

            s.write(true);
            Expect.toBe(s.read(), false);
            Expect.toBeGreaterThanOrEqual(runs[0], 2);

            boolean effectReRuns = runs[0] >= 3;
            int runsAfterFirst = runs[0];

            s.write(true);
            if (effectReRuns) {
                Expect.toBe(s.read(), false);
                Expect.toBeGreaterThanOrEqual(runs[0], runsAfterFirst + 2);
            } else {
                Expect.toBe(s.read(), true);
                Expect.toBe(runs[0], runsAfterFirst);
            }
        });

        c.put("#179 computed self-increment: intra-run read-after-write values correct", fw -> {
            Fw.Sig<Integer> s = fw.signal(1);
            Fw.Comp<Integer> cc = fw.computed(() -> { s.write(s.read() + 1); return s.read(); });

            Expect.toBe(cc.read(), 2);
            Expect.toBe(s.read(), 2);

            Expect.toBe(cc.read(), 3);
            Expect.toBe(s.read(), 3);
        });

        c.put("#113 inner write convergence: converges or cycle-detects", fw -> {
            Fw.Sig<Integer> counter = fw.signal(0);
            final int target = 5;
            int[] iterations = {0};
            try {
                fw.effect(() -> {
                    iterations[0]++;
                    if (iterations[0] > 100) throw new IllegalStateException("bail");
                    int v = counter.read();
                    if (v < target) counter.write(v + 1);
                });
            } catch (RuntimeException e) { /* bail is a valid outcome */ }

            int value = counter.read();
            boolean converged = value == target;
            boolean cycleDet = iterations[0] <= 100 && value < target;

            Expect.toBe(converged || cycleDet, true);
            if (converged) {
                Expect.toBe(value, target);
                Expect.toBeLessThanOrEqual(iterations[0], target + 1);
            }
        });

        c.put("#57 computed side effect triggers downstream", fw -> {
            Fw.Sig<Integer> src = fw.signal(0);
            Fw.Sig<Integer> sideEffect = fw.signal(0);

            Fw.Comp<Integer> cc = fw.computed(() -> {
                int v = src.read();
                sideEffect.write(v * 10);
                return v;
            });

            List<Integer> values = new ArrayList<>();
            fw.effect(() -> values.add(sideEffect.read()));

            cc.read();
            Expect.toBe(sideEffect.read(), 0);

            src.write(1);
            cc.read();
            Expect.toBe(sideEffect.read(), 10);
        });

        c.put("#181 computed writes multiple signals: downstream sees consistent pair", fw -> {
            Fw.Sig<Integer> src = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            Fw.Sig<Integer> cSig = fw.signal(0);

            Fw.Comp<Integer> writer;
            try {
                writer = fw.computed(() -> {
                    int v = src.read();
                    b.write(v + 1);
                    cSig.write(v + 2);
                    return v;
                });
                writer.read();
            } catch (RuntimeException e) { return; }

            Fw.Comp<String> pair = fw.computed(() -> b.read() + "," + cSig.read());
            Expect.toBe(pair.read(), "1,2");

            src.write(10);
            writer.read();
            Expect.toBe(pair.read(), "11,12");
        });

        c.put("#182 computed side effect + batch: writes visible after flush", fw -> {
            Fw.Sig<Integer> src = fw.signal(0);
            Fw.Sig<Integer> side = fw.signal(0);

            Fw.Comp<Integer> cc;
            try {
                cc = fw.computed(() -> { int v = src.read(); side.write(v * 10); return v; });
                cc.read();
            } catch (RuntimeException e) { return; }
            final Fw.Comp<Integer> c1 = cc;

            int[] effectRuns = {0};
            fw.effect(() -> { side.read(); effectRuns[0]++; });
            effectRuns[0] = 0;

            fw.batch(() -> {
                src.write(5);
                Expect.toBe(c1.read(), 5);
                Expect.toBe(side.read(), 50);
            });
            Expect.toBeGreaterThanOrEqual(effectRuns[0], 1);
            Expect.toBe(side.read(), 50);
        });

        c.put("#183 branch switch stops computed side effect", fw -> {
            Fw.Sig<Boolean> flag = fw.signal(true);
            Fw.Sig<Integer> src = fw.signal(0);
            Fw.Sig<Integer> side = fw.signal(-1);

            Fw.Comp<Integer> writer;
            try {
                writer = fw.computed(() -> { int v = src.read(); side.write(v); return v; });
                writer.read();
            } catch (RuntimeException e) { return; }
            final Fw.Comp<Integer> w = writer;

            Fw.Comp<Integer> branch = fw.computed(() -> flag.read() ? w.read() : 999);

            Expect.toBe(branch.read(), 0);
            Expect.toBe(side.read(), 0);

            src.write(1);
            branch.read();
            Expect.toBe(side.read(), 1);

            flag.write(false);
            Expect.toBe(branch.read(), 999);

            src.write(2);
            branch.read();
            Expect.toBe(side.read(), 1);
        });

        c.put("#184 nested computeds: outer reads inner, both have side effects", fw -> {
            Fw.Sig<Integer> src = fw.signal(0);
            Fw.Sig<Integer> innerSide = fw.signal(0);
            Fw.Sig<Integer> outerSide = fw.signal(0);

            Fw.Comp<Integer> outer;
            try {
                Fw.Comp<Integer> inner = fw.computed(() -> {
                    int v = src.read();
                    innerSide.write(v * 10);
                    return v + 1;
                });
                outer = fw.computed(() -> {
                    int iv = inner.read();
                    outerSide.write(iv * 100);
                    return iv;
                });
                outer.read();
            } catch (RuntimeException e) { return; }

            Expect.toBe(innerSide.read(), 0);
            Expect.toBe(outerSide.read(), 100);

            src.write(2);
            outer.read();
            Expect.toBe(innerSide.read(), 20);
            Expect.toBe(outerSide.read(), 300);
        });

        c.put("#185 computed side effect write visible despite later throw", fw -> {
            if (!fw.hasComputedThrows()) throw new Fw.SkipTest("no computedThrows");
            Fw.Sig<Integer> src = fw.signal(0);
            Fw.Sig<Integer> side = fw.signal(-1);

            Fw.Comp<Integer> cc;
            try {
                cc = fw.computed(() -> {
                    int v = src.read();
                    side.write(v * 10);
                    if (v > 0) throw new IllegalStateException("intended");
                    return v;
                });
                cc.read();
            } catch (RuntimeException e) { return; }

            Expect.toBe(side.read(), 0);

            src.write(1);
            boolean threw = false;
            try { cc.read(); } catch (RuntimeException e) { threw = true; }

            if (threw) Expect.toBe(side.read(), 10);
        });

        c.put("#186 effect observes computed side-channel write during propagation", fw -> {
            Fw.Sig<Integer> src = fw.signal(0);
            Fw.Sig<Integer> side = fw.signal(0);

            Fw.Comp<Integer> cc;
            try {
                cc = fw.computed(() -> { int v = src.read(); side.write(v); return v; });
                cc.read();
            } catch (RuntimeException e) { return; }
            final Fw.Comp<Integer> c1 = cc;

            List<Integer> observed = new ArrayList<>();
            fw.effect(() -> observed.add(c1.read() + side.read()));

            Expect.toBe(observed.get(observed.size() - 1), 0);

            src.write(5);
            Expect.toBe(observed.get(observed.size() - 1), 10);
        });

        c.put("#213 inner write during initial effect execution doesn't block future propagation", fw -> {
            Fw.Sig<Integer> s = fw.signal(1);
            Fw.Comp<Integer> cc = fw.computed(s::read);

            fw.effect(() -> { if (cc.read() > 0) s.write(0); });

            Expect.toBe(s.read(), 0);

            s.write(2);
            Expect.toBe(s.read(), 0);

            s.write(3);
            Expect.toBe(s.read(), 0);
        });

        c.put("#212 inner write through computed doesn't block future propagation", fw -> {
            Fw.Sig<Integer> s = fw.signal(0);
            Fw.Comp<Integer> cc = fw.computed(s::read);

            fw.effect(() -> { if (cc.read() > 0) s.write(0); });

            s.write(1);
            Expect.toBe(s.read(), 0);

            s.write(2);
            Expect.toBe(s.read(), 0);

            s.write(3);
            Expect.toBe(s.read(), 0);
        });

        c.put("#224 effect sees fresh computed after sibling's mid-flush inner write", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            Fw.Comp<Integer> cc = fw.computed(() -> a.read() + b.read());

            List<Integer> observed = new ArrayList<>();

            fw.effect(() -> { if (a.read() == 1) b.write(10); });
            fw.effect(() -> observed.add(cc.read()));

            Expect.toBe(observed, List.of(0));

            a.write(1);
            Expect.toBe(observed.get(observed.size() - 1), 11);
        });

        c.put("#225 mid-flush fan-in: e3 sees both sibling effects' inner writes", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b1 = fw.signal(0);
            Fw.Sig<Integer> b2 = fw.signal(0);
            Fw.Comp<Integer> cc = fw.computed(() -> b1.read() + b2.read());

            List<Integer> observed = new ArrayList<>();

            fw.effect(() -> { if (a.read() == 1) b1.write(10); });
            fw.effect(() -> { if (a.read() == 1) b2.write(20); });
            fw.effect(() -> observed.add(cc.read()));

            Expect.toBe(observed, List.of(0));

            a.write(1);
            Expect.toBe(observed.get(observed.size() - 1), 30);
        });

        return c;
    }
}
