package io.github.hbtweb.aliensignals.conformance;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Stale Evaluation Order and Untracked / Unsampled Reads. */
final class StaleAndUntracked {

    private StaleAndUntracked() {}

    static Map<String, Consumer<Fw>> staleEvaluation() {
        Map<String, Consumer<Fw>> c = new LinkedHashMap<>();

        c.put("#94 stale invocation does not trigger pending computations", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] bCalls = {0};
            Fw.Comp<Integer> b = fw.computed(() -> { bCalls[0]++; return a.read(); });
            Fw.Comp<String> cc = fw.computed(() -> { a.read(); return "c"; });
            int[] dCalls = {0};
            Fw.Comp<String> d = fw.computed(() -> { dCalls[0]++; return b.read() + " " + cc.read(); });

            Expect.toBe(d.read(), "0 c");
            bCalls[0] = 0; dCalls[0] = 0;

            a.write(1);
            Expect.toBe(d.read(), "1 c");
            Expect.toBe(bCalls[0], 1);
            Expect.toBe(dCalls[0], 1);
        });

        c.put("#95 stale computations evaluated before their dependees", fw -> {
            List<String> order = new ArrayList<>();
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(() -> { order.add("b"); return a.read(); });
            Fw.Comp<Integer> cc = fw.computed(() -> { order.add("c"); return b.read(); });

            Expect.toBe(cc.read(), 0);
            order.clear();

            a.write(1);
            Expect.toBe(cc.read(), 1);
            Expect.toBeLessThan(order.indexOf("b"), order.indexOf("c"));
        });

        c.put("#158 stale chained computed accessed after update: values fresh", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(() -> a.read() + 1);
            Fw.Comp<Integer> cc = fw.computed(() -> b.read() + 1);
            Fw.Comp<Integer> d = fw.computed(() -> cc.read() + 1);

            Expect.toBe(d.read(), 3);
            a.write(10);
            Expect.toBe(b.read(), 11);
            Expect.toBe(cc.read(), 12);
            Expect.toBe(d.read(), 13);
        });

        c.put("#159 pending computation created after dirty signal still updates", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(() -> a.read() * 2);

            a.write(5);

            Fw.Comp<Integer> cc = fw.computed(() -> b.read() + 1);
            Expect.toBe(cc.read(), 11);

            a.write(10);
            Expect.toBe(cc.read(), 21);
        });

        c.put("#97 flags indirectly updated during dirty-checking", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(a::read);
            Fw.Comp<Integer> cc = fw.computed(b::read);
            Fw.Comp<Integer> d = fw.computed(() -> a.read() + cc.read());

            Expect.toBe(d.read(), 0);
            a.write(1);
            Expect.toBe(d.read(), 2);
        });

        return c;
    }

    static Map<String, Consumer<Fw>> untracked() {
        Map<String, Consumer<Fw>> c = new LinkedHashMap<>();

        c.put("#75 untracked read in effect does not create dependency", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            int[] runs = {0};

            fw.effect(() -> {
                a.read();
                fw.untracked(b::read);
                runs[0]++;
            });
            Expect.toBe(runs[0], 1);

            a.write(1);
            Expect.toBe(runs[0], 2);

            b.write(1);
            Expect.toBe(runs[0], 2);
        });

        c.put("#76 untracked read in computed does not create dependency", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(10);

            Fw.Comp<Integer> cc = fw.computed(() -> a.read() + fw.untracked(b::read));

            Expect.toBe(cc.read(), 10);

            a.write(1);
            Expect.toBe(cc.read(), 11);

            b.write(20);
            Expect.toBe(cc.read(), 11);
        });

        c.put("#117 untracked read of stale computed returns fresh value", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(() -> a.read() * 2);

            Expect.toBe(b.read(), 0);
            a.write(5);
            Expect.toBe(fw.untracked(b::read), 10);
        });

        c.put("#118 untracked transitively doesn't track through nested deps", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(() -> a.read() * 2);

            int[] effectRuns = {0};
            fw.effect(() -> { fw.untracked(b::read); effectRuns[0]++; });
            Expect.toBe(effectRuns[0], 1);

            a.write(1);
            Expect.toBe(effectRuns[0], 1);

            a.write(2);
            Expect.toBe(effectRuns[0], 1);
        });

        c.put("#156 untracked write inside effect doesn't throw", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            boolean threw = false;

            try {
                fw.effect(() -> {
                    a.read();
                    fw.untracked(() -> { b.write(a.read() * 10); return null; });
                });
            } catch (RuntimeException e) {
                threw = true;
            }

            if (!threw) {
                Expect.toBe(b.read(), 0);
                a.write(1);
                Expect.toBe(b.read(), 10);
            }
        });

        c.put("#218 untracked read survives across batched writes", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            int[] runs = {0};

            fw.effect(() -> { a.read(); fw.untracked(b::read); runs[0]++; });
            Expect.toBe(runs[0], 1);

            fw.batch(() -> b.write(1));
            Expect.toBe(runs[0], 1);

            fw.batch(() -> { b.write(2); a.write(1); });
            Expect.toBe(runs[0], 2);
        });

        c.put("#219 batch inside untracked still coalesces writes", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] runs = {0};

            fw.effect(() -> { a.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);

            fw.untracked(() -> {
                fw.batch(() -> { a.write(1); a.write(2); a.write(3); });
                return null;
            });
            Expect.toBe(runs[0], 2);
            Expect.toBe(a.read(), 3);
        });

        return c;
    }
}
