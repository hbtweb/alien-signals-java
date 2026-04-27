package io.github.hbtweb.aliensignals.conformance;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Effect Lifecycle — creation, re-run, cleanup, disposal. */
final class EffectLifecycle {

    private EffectLifecycle() {}

    static Map<String, Consumer<Fw>> cases() {
        Map<String, Consumer<Fw>> c = new LinkedHashMap<>();

        c.put("#35 effect runs callback immediately on creation", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] runs = {0};
            fw.effect(() -> { a.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);
        });

        c.put("#36 effect re-runs when dependency changes", fw -> {
            Fw.Sig<String> a = fw.signal("a");
            List<String> values = new ArrayList<>();
            fw.effect(() -> values.add(a.read()));
            Expect.toBe(values, List.of("a"));

            a.write("b");
            Expect.toBe(values, List.of("a", "b"));

            a.write("c");
            Expect.toBe(values, List.of("a", "b", "c"));
        });

        c.put("#38 effect cleanup fn called before each re-run", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            List<String> log = new ArrayList<>();
            fw.effectWithCleanup(() -> {
                int v = a.read();
                log.add("run:" + v);
                return () -> log.add("cleanup:" + v);
            });
            Expect.toBe(log, List.of("run:0"));

            a.write(1);
            Expect.toBe(log, List.of("run:0", "cleanup:0", "run:1"));

            a.write(2);
            Expect.toBe(log, List.of("run:0", "cleanup:0", "run:1", "cleanup:1", "run:2"));
        });

        c.put("#39 effect cleanup fn called on disposal", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            boolean[] cleanupCalled = {false};
            Runnable dispose = fw.effectWithCleanup(() -> {
                a.read();
                return () -> cleanupCalled[0] = true;
            });
            Expect.toBe(cleanupCalled[0], false);

            dispose.run();
            Expect.toBe(cleanupCalled[0], true);
        });

        c.put("#40 effect cleanup runs outside reactive evaluation context", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(100);
            int[] effectRuns = {0};

            fw.effectWithCleanup(() -> {
                a.read();
                effectRuns[0]++;
                return b::read;
            });
            Expect.toBe(effectRuns[0], 1);

            a.write(1);
            Expect.toBe(effectRuns[0], 2);

            b.write(200);
            Expect.toBe(effectRuns[0], 2);
        });

        c.put("#42 effect not executed if disposed during pending batch", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] runs = {0};
            Runnable dispose = fw.effect(() -> { a.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);

            fw.batch(() -> { a.write(1); dispose.run(); });
            Expect.toBe(runs[0], 1);
        });

        c.put("#108 effect self-dispose during execution is safe", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] runs = {0};
            Runnable[] dispose = new Runnable[1];

            dispose[0] = fw.effect(() -> {
                runs[0]++;
                a.read();
                if (runs[0] == 2 && dispose[0] != null) dispose[0].run();
            });
            Expect.toBe(runs[0], 1);

            a.write(1);
            Expect.toBe(runs[0], 2);

            a.write(2);
            Expect.toBe(runs[0], 2);
        });

        c.put("#110 double-dispose is safe", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] cleanupCount = {0};
            Runnable dispose = fw.effectWithCleanup(() -> {
                a.read();
                return () -> cleanupCount[0]++;
            });

            dispose.run();
            Expect.toBe(cleanupCount[0], 1);

            dispose.run();  // must not throw
            Expect.toBeLessThanOrEqual(cleanupCount[0], 2);
        });

        c.put("#111 cleanup-triggered dispose prevents re-run", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] runs = {0};
            Runnable[] dispose = new Runnable[1];

            dispose[0] = fw.effectWithCleanup(() -> {
                runs[0]++;
                a.read();
                return () -> { if (dispose[0] != null) dispose[0].run(); };
            });
            Expect.toBe(runs[0], 1);

            a.write(1);
            Expect.toBeLessThanOrEqual(runs[0], 2);

            a.write(2);
            Expect.toBeLessThanOrEqual(runs[0], 2);
        });

        c.put("#141 dispose during execution then continue: no re-run", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            int[] runs = {0};
            Runnable[] dispose = new Runnable[1];

            dispose[0] = fw.effect(() -> {
                runs[0]++;
                int va = a.read();
                if (va == 1 && dispose[0] != null) dispose[0].run();
                b.read();
            });
            Expect.toBe(runs[0], 1);

            a.write(1);
            Expect.toBe(runs[0], 2);

            b.write(1);
            Expect.toBe(runs[0], 2);

            a.write(2);
            Expect.toBe(runs[0], 2);
        });

        c.put("#143 destroyed effect not re-scheduled on later updates", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            int[] runs = {0};

            Runnable dispose = fw.effect(() -> { a.read(); b.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);

            dispose.run();

            a.write(1); b.write(1); a.write(2); b.write(2);
            Expect.toBe(runs[0], 1);
        });

        c.put("#178 dispose cleanup reads don't leak to parent tracking context", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(100);
            int[] outerRuns = {0};

            Runnable disposeInner = fw.effectWithCleanup(() -> {
                a.read();
                return b::read;
            });

            fw.effect(() -> {
                a.read();
                outerRuns[0]++;
                if (a.read() == 1) disposeInner.run();
            });
            outerRuns[0] = 0;

            a.write(1);
            Expect.toBe(outerRuns[0], 1);

            outerRuns[0] = 0;
            b.write(200);
            Expect.toBe(outerRuns[0], 0);
        });

        c.put("#214 parent disposes and recreates child: downstream sees correct value", fw -> {
            Fw.Sig<Integer> a = fw.signal(1);
            @SuppressWarnings("unchecked")
            Fw.Comp<Integer>[] innerComputed = new Fw.Comp[1];

            fw.effect(() -> {
                Fw.Comp<Integer> cc = fw.computed(a::read);
                a.read();
                innerComputed[0] = cc;
            });

            Expect.toBe(innerComputed[0].read(), 1);

            a.write(2);
            Expect.toBe(innerComputed[0].read(), 2);

            a.write(3);
            Expect.toBe(innerComputed[0].read(), 3);
        });

        c.put("#201 computed-triggered disposal: effect skipped and no subscription leak", fw -> {
            Fw.Sig<Integer> s = fw.signal(0);
            Runnable[] dispose1 = new Runnable[1];
            int[] e1runs = {0};

            Fw.Comp<Integer> a = fw.computed(() -> {
                if (s.read() == 1) dispose1[0].run();
                return s.read();
            });

            dispose1[0] = fw.effect(() -> { a.read(); e1runs[0]++; });
            fw.effect(a::read);

            Expect.toBe(e1runs[0], 1);
            s.write(1);
            Expect.toBe(e1runs[0], 1);

            s.write(2);
            s.write(3);
            Expect.toBe(e1runs[0], 1);
        });

        c.put("#202 computed-triggered disposal: sibling effects still notified", fw -> {
            Fw.Sig<Integer> s = fw.signal(0);
            Runnable[] dispose1 = new Runnable[1];
            int[] e2Value = {-1};

            Fw.Comp<Integer> a = fw.computed(() -> {
                if (s.read() == 1) dispose1[0].run();
                return s.read();
            });

            dispose1[0] = fw.effect(a::read);
            fw.effect(() -> e2Value[0] = a.read());

            Expect.toBe(e2Value[0], 0);
            s.write(1);
            Expect.toBe(e2Value[0], 1);
        });

        c.put("#203 computed disposal with unchanged-value sibling computed", fw -> {
            Fw.Sig<Integer> s = fw.signal(0);
            Runnable[] dispose = new Runnable[1];

            Fw.Comp<Integer> a = fw.computed(() -> { s.read(); return 0; });
            Fw.Comp<Integer> a2 = fw.computed(() -> {
                if (s.read() != 0) dispose[0].run();
                return s.read();
            });
            Fw.Comp<Integer> b = fw.computed(() -> { a.read(); a2.read(); return 0; });

            dispose[0] = fw.effect(b::read);

            s.write(1);  // must not crash
        });

        c.put("#216 effects fire in creation order on shared signal", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            List<Integer> order = new ArrayList<>();

            fw.effect(() -> { a.read(); order.add(1); });
            fw.effect(() -> { a.read(); order.add(2); });
            fw.effect(() -> { a.read(); order.add(3); });
            order.clear();

            a.write(1);
            Expect.toBe(order, List.of(1, 2, 3));

            order.clear();
            a.write(2);
            Expect.toBe(order, List.of(1, 2, 3));
        });

        c.put("#217 new effect after dispose works normally", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] e1Runs = {0};
            int[] e2Runs = {0};

            Runnable dispose1 = fw.effect(() -> { a.read(); e1Runs[0]++; });
            Expect.toBe(e1Runs[0], 1);

            dispose1.run();
            a.write(1);
            Expect.toBe(e1Runs[0], 1);

            fw.effect(() -> { a.read(); e2Runs[0]++; });
            Expect.toBe(e2Runs[0], 1);

            a.write(2);
            Expect.toBe(e2Runs[0], 2);
            Expect.toBe(e1Runs[0], 1);
        });

        c.put("#222 effect created inside cleanup tracks its own deps", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            int[] innerRuns = {0};

            fw.effectWithCleanup(() -> {
                a.read();
                return () -> fw.effect(() -> { b.read(); innerRuns[0]++; });
            });
            Expect.toBe(innerRuns[0], 0);

            a.write(1);
            Expect.toBe(innerRuns[0], 1);

            b.write(1);
            Expect.toBe(innerRuns[0], 2);
        });

        return c;
    }
}
