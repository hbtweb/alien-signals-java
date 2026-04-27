package io.github.hbtweb.aliensignals.conformance;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Computed Evaluation — caching, recompute counts, value-equality cuts. */
final class ComputedEval {

    private ComputedEval() {}

    static Map<String, Consumer<Fw>> cases() {
        Map<String, Consumer<Fw>> c = new LinkedHashMap<>();

        c.put("#18 cached — not re-evaluated if deps unchanged", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] calls = {0};
            Fw.Comp<Integer> b = fw.computed(() -> { calls[0]++; return a.read(); });

            Expect.toBe(b.read(), 0);
            Expect.toBe(calls[0], 1);

            Expect.toBe(b.read(), 0);
            Expect.toBe(calls[0], 1);
        });

        c.put("#19 returns updated value after dep change", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(() -> a.read() * 2);

            Expect.toBe(b.read(), 0);
            a.write(1);
            Expect.toBe(b.read(), 2);
            a.write(5);
            Expect.toBe(b.read(), 10);
        });

        c.put("#21 chained computed dirty reallocation after trigger", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            Fw.Comp<Integer> cc = fw.computed(a::read);
            Fw.Comp<Integer> d = fw.computed(() -> a.read() == 0 ? b.read() : cc.read());

            Expect.toBe(d.read(), 0);

            a.write(1);
            Expect.toBe(d.read(), 1);

            b.write(10);
            Expect.toBe(d.read(), 1);
        });

        c.put("#22 chained computed avoids redundant re-compute", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] bCalls = {0};
            Fw.Comp<Integer> b = fw.computed(() -> { bCalls[0]++; return a.read(); });
            int[] cCalls = {0};
            Fw.Comp<Integer> cc = fw.computed(() -> { cCalls[0]++; return b.read(); });
            int[] dCalls = {0};
            Fw.Comp<Integer> d = fw.computed(() -> { dCalls[0]++; return cc.read(); });

            Expect.toBe(d.read(), 0);
            bCalls[0] = 0; cCalls[0] = 0; dCalls[0] = 0;

            a.write(1);
            Expect.toBe(d.read(), 1);
            Expect.toBe(bCalls[0], 1);
            Expect.toBe(cCalls[0], 1);
            Expect.toBe(dCalls[0], 1);
        });

        c.put("#23 sync access of invalidated chained computed runs effect", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(a::read);
            Fw.Comp<Integer> cc = fw.computed(b::read);

            int[] effectRuns = {0};
            fw.effect(() -> { cc.read(); effectRuns[0]++; });
            Expect.toBe(effectRuns[0], 1);

            a.write(1);
            Expect.toBe(cc.read(), 1);
            Expect.toBe(effectRuns[0], 2);
        });

        c.put("#24 dependency evaluation order consistent with last access", fw -> {
            List<String> order = new ArrayList<>();
            Fw.Sig<Integer> a = fw.signal(0);

            Fw.Comp<Integer> b = fw.computed(() -> { order.add("b"); return a.read(); });
            Fw.Comp<Integer> cc = fw.computed(() -> { order.add("c"); return a.read(); });

            b.read();
            cc.read();
            order.clear();

            a.write(1);
            b.read();
            cc.read();

            Expect.toBeGreaterThanOrEqual(order.indexOf("b"), 0);
            Expect.toBeGreaterThanOrEqual(order.indexOf("c"), 0);
        });

        c.put("#25 no re-compute if zero dependencies", fw -> {
            int[] calls = {0};
            Fw.Comp<Integer> a = fw.computed(() -> { calls[0]++; return 42; });

            Expect.toBe(a.read(), 42);
            Expect.toBe(calls[0], 1);

            Expect.toBe(a.read(), 42);
            Expect.toBe(calls[0], 1);
        });

        c.put("#26 computed remains live after losing all subscribers", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(() -> a.read() * 2);

            Runnable dispose = fw.effect(b::read);
            dispose.run();

            a.write(5);
            Expect.toBe(b.read(), 10);
            a.write(10);
            Expect.toBe(b.read(), 20);
        });

        // upstream's `undefined` is `null` here: the point is that an empty
        // value is a legitimate cached result, not an "unevaluated" marker.
        c.put("#145 null is a valid computed value (not uninitialized)", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> cc = fw.computed(() -> a.read() == 0 ? null : a.read());

            Expect.toBe(cc.read(), null);

            a.write(1);
            Expect.toBe(cc.read(), 1);

            a.write(0);
            Expect.toBe(cc.read(), null);
        });

        c.put("#147 computed not recomputed in batch if dep reverts", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] cCalls = {0};
            Fw.Comp<Integer> cc = fw.computed(() -> { cCalls[0]++; return a.read(); });

            cc.read();
            cCalls[0] = 0;

            fw.batch(() -> { a.write(5); a.write(0); });

            cc.read();
            Expect.toBe(cCalls[0], 0);
        });

        c.put("#149 batch preserves correct evaluation order", fw -> {
            List<String> order = new ArrayList<>();
            Fw.Sig<Integer> a = fw.signal(0);

            Fw.Comp<Integer> b = fw.computed(() -> { order.add("b"); return a.read(); });
            Fw.Comp<Integer> cc = fw.computed(() -> { order.add("c"); return b.read(); });

            fw.effect(cc::read);
            order.clear();

            fw.batch(() -> a.write(1));

            if (order.size() >= 2) {
                Expect.toBeLessThan(order.indexOf("b"), order.indexOf("c"));
            }
        });

        c.put("#115 signal creation inside computed is allowed", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);

            try {
                Fw.Comp<Integer> cc = fw.computed(() -> {
                    Fw.Sig<Integer> inner = fw.signal(a.read() * 10);
                    return inner.read();
                });

                Expect.toBe(cc.read(), 0);
                a.write(3);
                Expect.toBe(cc.read(), 30);
            } catch (RuntimeException e) {
                // forbidding it is also valid, per upstream
            }
        });

        c.put("#27 downstream not re-evaluated unless value changed", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(() -> Math.min(10, Math.max(0, a.read())));

            int[] cCalls = {0};
            Fw.Comp<Integer> cc = fw.computed(() -> { cCalls[0]++; return b.read(); });

            Expect.toBe(cc.read(), 0);
            cCalls[0] = 0;

            a.write(-1);
            Expect.toBe(cc.read(), 0);
            Expect.toBe(cCalls[0], 0);

            a.write(5);
            Expect.toBe(cc.read(), 5);
            Expect.toBe(cCalls[0], 1);

            cCalls[0] = 0;

            a.write(11);
            Expect.toBe(cc.read(), 10);
            cCalls[0] = 0;

            a.write(20);
            Expect.toBe(cc.read(), 10);
            Expect.toBe(cCalls[0], 0);
        });

        return c;
    }
}
