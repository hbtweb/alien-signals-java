package io.github.hbtweb.aliensignals.conformance;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Batching / Transaction.
 *
 * <p>Includes the cases that pin down {@code flush}'s finally clause: #69 and
 * #121 both require pending effects to still run after something throws
 * mid-batch.
 */
final class Batching {

    private Batching() {}

    static Map<String, Consumer<Fw>> cases() {
        Map<String, Consumer<Fw>> c = new LinkedHashMap<>();

        c.put("#66 nested batches: outer completion triggers propagation", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] runs = {0};
            fw.effect(() -> { a.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);

            fw.batch(() -> {
                a.write(1);
                fw.batch(() -> a.write(2));
                Expect.toBe(runs[0], 1);
                a.write(3);
            });
            Expect.toBe(runs[0], 2);
            Expect.toBe(a.read(), 3);
        });

        c.put("#67 signals readable with updated value inside batch", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            fw.batch(() -> {
                a.write(1);
                Expect.toBe(a.read(), 1);
                a.write(2);
                Expect.toBe(a.read(), 2);
            });
        });

        c.put("#69 pending effects run even if batch callback throws", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] runs = {0};
            fw.effect(() -> { a.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);

            try {
                fw.batch(() -> { a.write(1); throw new IllegalStateException("batch error"); });
            } catch (RuntimeException e) { /* expected */ }

            Expect.toBe(runs[0], 2);
            Expect.toBe(a.read(), 1);
        });

        c.put("#70 effect first run is immediate even inside batch", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] runs = {0};

            fw.batch(() -> {
                fw.effect(() -> { a.read(); runs[0]++; });
                Expect.toBe(runs[0], 1);
            });
        });

        c.put("#72 intermediate values skipped (only final value observed)", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            List<Integer> values = new ArrayList<>();
            fw.effect(() -> values.add(a.read()));
            Expect.toBe(values, List.of(0));

            fw.batch(() -> { a.write(1); a.write(2); a.write(3); });
            Expect.toBe(values, List.of(0, 3));
        });

        c.put("#119 batch: computed same result despite source change — no effect run", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            Fw.Comp<Integer> cc = fw.computed(() -> a.read() + b.read());
            int[] runs = {0};
            fw.effect(() -> { cc.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);
            Expect.toBe(cc.read(), 0);

            fw.batch(() -> { a.write(1); b.write(-1); });

            Expect.toBe(cc.read(), 0);
            Expect.toBe(runs[0], 1);
        });

        c.put("#120 cleanup writes inside effect are implicitly batched", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            List<String> log = new ArrayList<>();

            fw.effectWithCleanup(() -> { a.read(); return () -> b.write(a.read()); });
            fw.effect(() -> log.add("b:" + b.read()));

            log.clear();
            a.write(1);

            Expect.toBeGreaterThanOrEqual(log.size(), 1);
            Expect.toBe(log.get(log.size() - 1), "b:1");
        });

        c.put("#121 pending effects run even if some effects throw during batch", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] goodRuns = {0};

            fw.effect(() -> { a.read(); goodRuns[0]++; });

            try {
                fw.effect(() -> { if (a.read() > 0) throw new IllegalStateException("bad effect"); });
            } catch (RuntimeException e) { /* expected */ }

            Expect.toBe(goodRuns[0], 1);

            try {
                fw.batch(() -> a.write(1));
            } catch (RuntimeException e) { /* expected */ }

            Expect.toBeGreaterThanOrEqual(goodRuns[0], 2);
        });

        c.put("#122 post-batch writes work normally", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] runs = {0};
            fw.effect(() -> { a.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);

            fw.batch(() -> a.write(1));
            Expect.toBe(runs[0], 2);

            a.write(2);
            Expect.toBe(runs[0], 3);
            Expect.toBe(a.read(), 2);
        });

        c.put("#123 repeated no-op batches don't re-trigger effects", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] runs = {0};
            fw.effect(() -> { a.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);

            fw.batch(() -> { a.write(1); a.write(0); });
            Expect.toBe(runs[0], 1);

            fw.batch(() -> { a.write(2); a.write(0); });
            Expect.toBe(runs[0], 1);

            fw.batch(() -> { a.write(3); a.write(0); });
            Expect.toBe(runs[0], 1);
        });

        c.put("#124 trigger+dispose+retrigger in batch = no run", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] runs = {0};
            Runnable dispose = fw.effect(() -> { a.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);

            fw.batch(() -> { a.write(1); dispose.run(); a.write(2); });
            Expect.toBe(runs[0], 1);
        });

        c.put("#125 batch: source reverts → computed not notified", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> cc = fw.computed(() -> a.read() * 2);
            int[] runs = {0};
            fw.effect(() -> { cc.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);

            fw.batch(() -> { a.write(5); a.write(0); });
            Expect.toBe(runs[0], 1);
            Expect.toBe(cc.read(), 0);
        });

        c.put("#126 new effect inside batch after write sees updated value", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] seen = {-1};

            fw.batch(() -> {
                a.write(42);
                fw.effect(() -> seen[0] = a.read());
            });

            Expect.toBe(seen[0], 42);
        });

        c.put("#127 unsubscribe inside batch: not called at end", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] runs = {0};
            Runnable dispose = fw.effect(() -> { a.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);

            fw.batch(() -> { a.write(1); dispose.run(); });
            Expect.toBe(runs[0], 1);
        });

        c.put("#128 reading computed in batch forces upstream evaluation", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(() -> a.read() + 1);
            Fw.Comp<Integer> cc = fw.computed(() -> b.read() * 2);

            fw.batch(() -> {
                a.write(5);
                Expect.toBe(cc.read(), 12);
                Expect.toBe(b.read(), 6);
            });
        });

        c.put("#129 reading one computed doesn't notify sibling effect early", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> c1 = fw.computed(() -> a.read() + 1);
            Fw.Comp<Integer> c2 = fw.computed(() -> a.read() * 2);
            int[] c2Runs = {0};

            fw.effect(() -> { c2.read(); c2Runs[0]++; });
            Expect.toBe(c2Runs[0], 1);

            fw.batch(() -> {
                a.write(5);
                c1.read();
                Expect.toBe(c2Runs[0], 1);
            });
            Expect.toBe(c2Runs[0], 2);
        });

        c.put("#130 effect inner writes are implicitly batched", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            Fw.Sig<Integer> cSig = fw.signal(0);
            List<String> log = new ArrayList<>();

            fw.effect(() -> {
                int v = a.read();
                b.write(v + 1);
                cSig.write(v + 2);
            });

            fw.effect(() -> log.add(b.read() + "," + cSig.read()));

            log.clear();
            a.write(10);

            Expect.toBe(log.get(log.size() - 1), "11,12");
        });

        c.put("#131 derived-of-derived: source reverts in batch", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(10);
            Fw.Comp<Integer> c1 = fw.computed(() -> a.read() * 2);
            Fw.Comp<Integer> c2 = fw.computed(() -> c1.read() + b.read());
            int[] runs = {0};
            fw.effect(() -> { c2.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);

            fw.batch(() -> { a.write(5); a.write(0); b.write(20); });

            Expect.toBe(c2.read(), 20);
            Expect.toBe(runs[0], 2);
        });

        c.put("#132 batch: computed not recomputed if dep reverts", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] cCalls = {0};
            Fw.Comp<Integer> cc = fw.computed(() -> { cCalls[0]++; return a.read() * 2; });

            fw.effect(cc::read);
            cCalls[0] = 0;

            fw.batch(() -> { a.write(5); a.write(0); });

            cc.read();
            Expect.toBe(cCalls[0], 0);
        });

        c.put("#74 multiple signals grouped in single update", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            int[] runs = {0};
            fw.effect(() -> { a.read(); b.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);

            fw.batch(() -> { a.write(1); b.write(1); });
            Expect.toBe(runs[0], 2);
            Expect.toBe(a.read(), 1);
            Expect.toBe(b.read(), 1);
        });

        return c;
    }
}
