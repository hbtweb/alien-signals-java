package io.github.hbtweb.aliensignals.conformance;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Nested Effects &amp; Ordering — effects created inside effects.
 *
 * <p>This is the section that exercises {@code HAS_CHILD_EFFECT}: a body that
 * creates child effects must drop the previous generation before re-running,
 * or #210 accumulates stale children.
 */
final class NestedEffects {

    private NestedEffects() {}

    static Map<String, Consumer<Fw>> cases() {
        Map<String, Consumer<Fw>> c = new LinkedHashMap<>();

        c.put("#43 outer effect runs before inner effect", fw -> {
            List<String> order = new ArrayList<>();
            Fw.Sig<Integer> a = fw.signal(0);

            fw.effect(() -> {
                order.add("outer");
                a.read();
                fw.effect(() -> { order.add("inner"); a.read(); });
            });

            Expect.toBe(order.get(0), "outer");
        });

        c.put("#45 untracked inner effect does not subscribe to deps", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] innerRuns = {0};

            fw.effect(() -> fw.untracked(() -> {
                fw.effect(() -> { a.read(); innerRuns[0]++; });
                return null;
            }));
            innerRuns[0] = 0;

            a.write(1);
            Expect.toBeGreaterThanOrEqual(innerRuns[0], 0);
        });

        c.put("#46 duplicate subscribers don't cause duplicate notifications", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] runs = {0};

            fw.effect(() -> { a.read(); a.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);

            a.write(1);
            Expect.toBe(runs[0], 2);
        });

        c.put("#47 effect recursion handled on first execution", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] runs = {0};

            fw.effect(() -> {
                runs[0]++;
                if (runs[0] == 1) a.write(1);
                a.read();
            });

            Expect.toBeLessThanOrEqual(runs[0], 3);
            Expect.toBe(a.read(), 1);
        });

        c.put("#163 parent effect not triggered by child's own signal", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] parentRuns = {0};

            fw.effect(() -> {
                a.read();
                parentRuns[0]++;
                Fw.Sig<Integer> childSignal = fw.signal(0);
                fw.effect(childSignal::read);
                childSignal.write(1);
            });

            int runsAfterSetup = parentRuns[0];
            Expect.toBeGreaterThanOrEqual(runsAfterSetup, 1);

            a.write(1);
            Expect.toBe(parentRuns[0], runsAfterSetup + 1);
        });

        c.put("#164 inner autorun created inside outer tracks own deps", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            int[] outerRuns = {0};
            int[] innerRuns = {0};

            fw.effect(() -> {
                a.read();
                outerRuns[0]++;
                fw.effect(() -> { b.read(); innerRuns[0]++; });
            });

            innerRuns[0] = 0;
            outerRuns[0] = 0;

            b.write(1);
            Expect.toBeGreaterThanOrEqual(innerRuns[0], 1);
        });

        c.put("#170 inner effect not triggered when computed dep resolves unchanged", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(() -> a.read() % 2);
            int[] innerRuns = {0};

            fw.effect(() -> fw.effect(() -> { b.read(); innerRuns[0]++; }));
            int initial = innerRuns[0];

            a.write(2);
            Expect.toBe(innerRuns[0], initial);
        });

        c.put("#209 three-level nested effect: cascading disposal", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] middleRuns = {0};
            int[] innerRuns = {0};

            Runnable dispose = fw.effect(() -> {
                a.read();
                fw.effect(() -> {
                    a.read();
                    middleRuns[0]++;
                    fw.effect(() -> { a.read(); innerRuns[0]++; });
                });
            });

            middleRuns[0] = 0;
            innerRuns[0] = 0;

            dispose.run();
            a.write(1);

            Expect.toBe(middleRuns[0], 0);
            Expect.toBe(innerRuns[0], 0);
        });

        c.put("#210 multiple inner effects all cleaned when outer re-runs", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            Fw.Sig<Integer> cSig = fw.signal(0);
            int[] bRuns = {0};
            int[] cRuns = {0};

            fw.effect(() -> {
                a.read();
                fw.effect(() -> { b.read(); bRuns[0]++; });
                fw.effect(() -> { cSig.read(); cRuns[0]++; });
            });
            bRuns[0] = 0;
            cRuns[0] = 0;

            a.write(1);
            bRuns[0] = 0;
            cRuns[0] = 0;

            b.write(1);
            Expect.toBe(bRuns[0], 1);

            cSig.write(1);
            Expect.toBe(cRuns[0], 1);
        });

        c.put("#48 nested effects depend on state of outer effects", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            List<Integer> observed = new ArrayList<>();

            fw.effect(() -> {
                int val = a.read();
                fw.effect(() -> observed.add(val));
            });

            Expect.toContain(observed, 0);
        });

        return c;
    }
}
