package io.github.hbtweb.aliensignals.conformance;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Error Handling — throwing computeds and effects, and recovery afterwards. */
final class ErrorHandling {

    private ErrorHandling() {}

    static Map<String, Consumer<Fw>> cases() {
        Map<String, Consumer<Fw>> c = new LinkedHashMap<>();

        c.put("#84 graph stays consistent after error in initial computed", fw -> {
            if (!fw.hasComputedThrows()) throw new Fw.SkipTest("no computedThrows");
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(() -> {
                if (a.read() == 0) throw new IllegalStateException("initial error");
                return a.read();
            });

            Expect.toThrow(b::read, "initial error");

            a.write(1);
            Expect.toBe(b.read(), 1);
        });

        c.put("#89 effect cleanup reset when effect throws", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            boolean[] cleanupCalled = {false};

            try {
                fw.effectWithCleanup(() -> {
                    a.read();
                    if (a.read() == 1) throw new IllegalStateException("effect error");
                    return () -> cleanupCalled[0] = true;
                });
            } catch (RuntimeException e) { /* expected */ }

            try { a.write(1); } catch (RuntimeException e) { /* expected */ }

            Expect.toBe(cleanupCalled[0], true);
        });

        c.put("#90 effect disposed when cleanup throws", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] effectRuns = {0};

            try {
                fw.effectWithCleanup(() -> {
                    effectRuns[0]++;
                    a.read();
                    return () -> { throw new IllegalStateException("cleanup error"); };
                });
            } catch (RuntimeException e) { /* expected */ }

            try { a.write(1); } catch (RuntimeException e) { /* expected */ }

            int runsAfterError = effectRuns[0];

            try { a.write(2); } catch (RuntimeException e) { /* expected */ }

            Expect.toBeLessThanOrEqual(effectRuns[0], runsAfterError + 1);
        });

        c.put("#91 exception halts propagation but other branches remain intact", fw -> {
            if (!fw.hasComputedThrows()) throw new Fw.SkipTest("no computedThrows");
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(10);

            Fw.Comp<Integer> bad = fw.computed(() -> {
                if (a.read() > 0) throw new IllegalStateException("branch error");
                return a.read();
            });

            int[] goodCalls = {0};
            Fw.Comp<Integer> good = fw.computed(() -> { goodCalls[0]++; return b.read() * 2; });

            Expect.toBe(good.read(), 20);

            a.write(1);
            try { bad.read(); } catch (RuntimeException e) { /* expected */ }

            goodCalls[0] = 0;
            b.write(20);
            Expect.toBe(good.read(), 40);
            Expect.toBe(goodCalls[0], 1);
        });

        c.put("#92 no stale scheduled updates left after exception", fw -> {
            if (!fw.hasComputedThrows()) throw new Fw.SkipTest("no computedThrows");
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(() -> {
                if (a.read() == 1) throw new IllegalStateException("stale error");
                return a.read() * 2;
            });

            Expect.toBe(b.read(), 0);

            a.write(1);
            Expect.toThrow(b::read, "stale error");

            a.write(2);
            Expect.toBe(b.read(), 4);

            a.write(3);
            Expect.toBe(b.read(), 6);
        });

        c.put("#154 batch throw: effects survive, graph consistent", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] runs = {0};

            fw.effect(() -> { a.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);

            try {
                fw.batch(() -> { a.write(1); throw new IllegalStateException("batch boom"); });
            } catch (RuntimeException e) { /* expected */ }

            Expect.toBeGreaterThanOrEqual(runs[0], 2);

            a.write(2);
            Expect.toBeGreaterThanOrEqual(runs[0], 3);
            Expect.toBe(a.read(), 2);
        });

        c.put("#155 errors cached when watched by effect (live caching)", fw -> {
            if (!fw.hasComputedThrows()) throw new Fw.SkipTest("no computedThrows");
            Fw.Sig<Integer> a = fw.signal(0);
            int[] computeCalls = {0};
            Fw.Comp<Integer> cc = fw.computed(() -> {
                computeCalls[0]++;
                if (a.read() == 0) throw new IllegalStateException("live error");
                return a.read();
            });

            try {
                fw.effect(() -> {
                    try { cc.read(); } catch (RuntimeException e) { /* observed */ }
                });
            } catch (RuntimeException e) { /* expected */ }

            int callsAfter = computeCalls[0];

            try { cc.read(); } catch (RuntimeException e) { /* expected */ }

            Expect.toBeLessThanOrEqual(computeCalls[0], callsAfter + 1);

            a.write(1);
            Expect.toBe(cc.read(), 1);
        });

        c.put("#177 skipped effects from failed flush not re-triggered by unrelated signal", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            Fw.Sig<Integer> cSig = fw.signal(0);
            Fw.Comp<Integer> d = fw.computed(cSig::read);

            fw.effect(a::read);

            try {
                fw.effect(() -> {
                    if (a.read() == 2) throw new IllegalStateException("effect2 error");
                });
            } catch (RuntimeException e) { /* expected */ }

            int[] effect3Runs = {0};
            fw.effect(() -> { a.read(); d.read(); effect3Runs[0]++; });
            effect3Runs[0] = 0;

            try { a.write(2); } catch (RuntimeException e) { /* expected */ }
            effect3Runs[0] = 0;

            b.write(1);
            Expect.toBe(effect3Runs[0], 0);
        });

        c.put("#211 computed error chain: downstream computed also throws", fw -> {
            if (!fw.hasComputedThrows()) throw new Fw.SkipTest("no computedThrows");
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(() -> {
                if (a.read() == 1) throw new IllegalStateException("source error");
                return a.read();
            });
            Fw.Comp<Integer> cc = fw.computed(() -> b.read() * 2);

            Expect.toBe(cc.read(), 0);

            a.write(1);
            Expect.toThrow(cc::read, null);

            a.write(2);
            Expect.toBe(b.read(), 2);
            Expect.toBe(cc.read(), 4);
        });

        c.put("#93 exception recovery in computed", fw -> {
            if (!fw.hasComputedThrows()) throw new Fw.SkipTest("no computedThrows");
            Fw.Sig<Boolean> a = fw.signal(true);
            Fw.Comp<String> b = fw.computed(() -> {
                if (a.read()) throw new IllegalStateException("fail");
                return "ok";
            });

            Expect.toThrow(b::read, "fail");

            a.write(false);
            Expect.toBe(b.read(), "ok");

            a.write(true);
            Expect.toThrow(b::read, "fail");
        });

        return c;
    }
}
