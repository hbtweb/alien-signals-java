package io.github.hbtweb.aliensignals.conformance;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Conformance cases transcribed from {@code reactive-framework-test-suite@0.0.2}
 * — the suite upstream alien-signals runs against in its own
 * {@code conformance.spec.ts}. Case numbers and names are kept verbatim so a
 * failure here can be read straight against the TypeScript original.
 *
 * <p>Sections are ported incrementally; {@link #ALL} lists what is covered so
 * far, and {@link #UPSTREAM_CASE_COUNTS} records the full inventory, so the
 * suite reports its own coverage rather than implying the untransribed
 * sections passed.
 */
public final class Sections {

    private Sections() {}

    /** Case counts in the upstream suite, by section — the denominator. */
    public static final Map<String, Integer> UPSTREAM_CASE_COUNTS = Map.ofEntries(
        Map.entry("Batching", 20),
        Map.entry("Behavior Differences", 16),
        Map.entry("Computed Evaluation", 13),
        Map.entry("Cycle Detection", 6),
        Map.entry("Dynamic Dependencies", 14),
        Map.entry("Effect Lifecycle", 19),
        Map.entry("Equality & Same-Value Optimization", 4),
        Map.entry("Error Handling", 10),
        Map.entry("Graph Propagation", 22),
        Map.entry("Inner Write", 29),
        Map.entry("Memory & GC", 4),
        Map.entry("Nested Effects", 10),
        Map.entry("Stale Evaluation", 5),
        Map.entry("Untracked", 7));

    public static Map<String, Map<String, Consumer<Fw>>> all() {
        Map<String, Map<String, Consumer<Fw>>> all = new LinkedHashMap<>();
        all.put("Equality & Same-Value Optimization", equality());
        all.put("Graph Propagation", graphPropagation());
        all.put("Stale Evaluation", StaleAndUntracked.staleEvaluation());
        all.put("Untracked", StaleAndUntracked.untracked());
        all.put("Effect Lifecycle", EffectLifecycle.cases());
        all.put("Inner Write", InnerWrite.cases());
        all.put("Nested Effects", NestedEffects.cases());
        all.put("Batching", Batching.cases());
        all.put("Computed Evaluation", ComputedEval.cases());
        all.put("Dynamic Dependencies", DynamicDeps.cases());
        all.put("Cycle Detection", CycleAndMemory.cycleDetection());
        all.put("Memory & GC", CycleAndMemory.memoryGc());
        all.put("Error Handling", ErrorHandling.cases());
        all.put("Behavior Differences", BehaviorDifferences.cases());
        return all;
    }

    // ─────────────────────────────────────────────────────────────────
    // Equality & Same-Value Optimization
    // ─────────────────────────────────────────────────────────────────

    static Map<String, Consumer<Fw>> equality() {
        Map<String, Consumer<Fw>> c = new LinkedHashMap<>();

        c.put("#28 same primitive value — no propagation", fw -> {
            Fw.Sig<Integer> a = fw.signal(1);
            int[] cCalls = {0};
            Fw.Comp<Integer> cc = fw.computed(() -> { cCalls[0]++; return a.read(); });

            Expect.toBe(cc.read(), 1);
            Expect.toBe(cCalls[0], 1);

            a.write(1);
            Expect.toBe(cc.read(), 1);
            Expect.toBe(cCalls[0], 1);
        });

        // The same case at a value outside the Integer cache. Not upstream's —
        // upstream cannot express it, because every JS number is a primitive
        // and 1000 !== 1000 is already false. In Java the distinction is real,
        // and it is exactly what identity-vs-equals change detection decides.
        c.put("#28b same primitive value outside the Integer cache", fw -> {
            Fw.Sig<Integer> a = fw.signal(1000);
            int[] cCalls = {0};
            Fw.Comp<Integer> cc = fw.computed(() -> { cCalls[0]++; return a.read(); });

            Expect.toBe(cc.read(), 1000);
            Expect.toBe(cCalls[0], 1);

            a.write(1000);
            Expect.toBe(cc.read(), 1000);
            Expect.toBe(cCalls[0], 1);
        });

        c.put("#34 pruning stops at first unchanged node", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(() -> a.read() > 0 ? 1 : 0);

            int[] cCalls = {0};
            Fw.Comp<Integer> cc = fw.computed(() -> { cCalls[0]++; return b.read(); });
            int[] dCalls = {0};
            Fw.Comp<Integer> d = fw.computed(() -> { dCalls[0]++; return cc.read(); });

            Expect.toBe(d.read(), 0);
            cCalls[0] = 0; dCalls[0] = 0;

            a.write(1);
            Expect.toBe(d.read(), 1);
            cCalls[0] = 0; dCalls[0] = 0;

            a.write(2);
            Expect.toBe(d.read(), 1);
            Expect.toBe(cCalls[0], 0);
            Expect.toBe(dCalls[0], 0);
        });

        c.put("#169 live pruning: effect not re-run when intermediate computed returns same", fw -> {
            Fw.Sig<Integer> s = fw.signal(0);
            Fw.Comp<Integer> c1 = fw.computed(s::read);
            Fw.Comp<Integer> c2 = fw.computed(() -> { c1.read(); return 5; });

            int[] runs = {0};
            fw.effect(() -> { c2.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);

            s.write(1);
            Expect.toBe(runs[0], 1);

            s.write(2);
            Expect.toBe(runs[0], 1);
        });

        c.put("#220 computed same object reference — no downstream propagation", fw -> {
            Object obj = new Object();
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Object> b = fw.computed(() -> { a.read(); return obj; });

            int[] cCalls = {0};
            Fw.Comp<Object> cc = fw.computed(() -> { cCalls[0]++; return b.read(); });

            Expect.toBe(cc.read(), obj);
            cCalls[0] = 0;

            a.write(1);
            Expect.toBe(cc.read(), obj);
            Expect.toBe(cCalls[0], 0);
        });

        return c;
    }

    // ─────────────────────────────────────────────────────────────────
    // Graph Propagation
    // ─────────────────────────────────────────────────────────────────

    static Map<String, Consumer<Fw>> graphPropagation() {
        Map<String, Consumer<Fw>> c = new LinkedHashMap<>();

        c.put("#1 diamond", fw -> {
            Fw.Sig<String> a = fw.signal("a");
            Fw.Comp<String> b = fw.computed(a::read);
            Fw.Comp<String> cc = fw.computed(a::read);

            int[] dCalls = {0};
            Fw.Comp<String> d = fw.computed(() -> { dCalls[0]++; return b.read() + " " + cc.read(); });

            Expect.toBe(d.read(), "a a");
            Expect.toBe(dCalls[0], 1);

            a.write("aa");
            Expect.toBe(d.read(), "aa aa");
            Expect.toBe(dCalls[0], 2);
        });

        c.put("#2 diamond + tail", fw -> {
            Fw.Sig<String> a = fw.signal("a");
            Fw.Comp<String> b = fw.computed(a::read);
            Fw.Comp<String> cc = fw.computed(a::read);
            Fw.Comp<String> d = fw.computed(() -> b.read() + " " + cc.read());

            int[] eCalls = {0};
            Fw.Comp<String> e = fw.computed(() -> { eCalls[0]++; return d.read(); });

            Expect.toBe(e.read(), "a a");
            Expect.toBe(eCalls[0], 1);

            a.write("aa");
            Expect.toBe(e.read(), "aa aa");
            Expect.toBe(eCalls[0], 2);
        });

        c.put("#3 jagged diamond + tails", fw -> {
            Fw.Sig<String> a = fw.signal("a");
            Fw.Comp<String> b = fw.computed(a::read);
            Fw.Comp<String> cc = fw.computed(a::read);
            Fw.Comp<String> d = fw.computed(cc::read);

            int[] eCalls = {0};
            Fw.Comp<String> e = fw.computed(() -> { eCalls[0]++; return b.read() + " " + d.read(); });
            int[] fCalls = {0};
            Fw.Comp<String> f = fw.computed(() -> { fCalls[0]++; return e.read(); });
            int[] gCalls = {0};
            Fw.Comp<String> g = fw.computed(() -> { gCalls[0]++; return e.read(); });

            Expect.toBe(f.read(), "a a");
            Expect.toBe(g.read(), "a a");
            eCalls[0] = 0; fCalls[0] = 0; gCalls[0] = 0;

            a.write("b");
            Expect.toBe(e.read(), "b b");
            Expect.toBe(eCalls[0], 1);
            Expect.toBe(f.read(), "b b");
            Expect.toBe(fCalls[0], 1);
            Expect.toBe(g.read(), "b b");
            Expect.toBe(gCalls[0], 1);
        });

        c.put("#5 drop A→B→A updates", fw -> {
            Fw.Sig<Integer> a = fw.signal(2);
            Fw.Comp<Integer> b = fw.computed(() -> a.read() - 1);
            Fw.Comp<Integer> cc = fw.computed(() -> a.read() + b.read());

            int[] dCalls = {0};
            Fw.Comp<String> d = fw.computed(() -> { dCalls[0]++; return "d: " + cc.read(); });

            Expect.toBe(d.read(), "d: 3");
            Expect.toBe(dCalls[0], 1);

            a.write(4);
            Expect.toBe(d.read(), "d: 7");
            Expect.toBe(dCalls[0], 2);
        });

        c.put("#6 one unchanged dep does not block update from changed dep", fw -> {
            Fw.Sig<String> a = fw.signal("a");
            Fw.Comp<String> b = fw.computed(a::read);
            Fw.Comp<String> cc = fw.computed(() -> { a.read(); return "c"; });

            int[] dCalls = {0};
            Fw.Comp<String> d = fw.computed(() -> { dCalls[0]++; return b.read() + " " + cc.read(); });

            Expect.toBe(d.read(), "a c");
            dCalls[0] = 0;

            a.write("aa");
            Expect.toBe(d.read(), "aa c");
            Expect.toBe(dCalls[0], 1);
        });

        c.put("#7 unchanged computed values stop propagation to downstream", fw -> {
            Fw.Sig<String> a = fw.signal("a");
            Fw.Comp<String> b = fw.computed(() -> { a.read(); return "b"; });
            Fw.Comp<String> cc = fw.computed(() -> { a.read(); return "c"; });

            int[] dCalls = {0};
            Fw.Comp<String> d = fw.computed(() -> { dCalls[0]++; return b.read() + " " + cc.read(); });

            Expect.toBe(d.read(), "b c");
            dCalls[0] = 0;

            a.write("aa");
            Expect.toBe(d.read(), "b c");
            Expect.toBe(dCalls[0], 0);
        });

        c.put("#8 topological order", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            java.util.List<String> order = new java.util.ArrayList<>();

            Fw.Comp<Integer> b = fw.computed(() -> { int v = a.read(); order.add("b"); return v; });
            Fw.Comp<Integer> cc = fw.computed(() -> { int v = a.read(); order.add("c"); return v; });
            Fw.Comp<Integer> d = fw.computed(() -> {
                int v = b.read() + cc.read(); order.add("d"); return v;
            });

            Expect.toBe(d.read(), 0);
            order.clear();

            a.write(1);
            Expect.toBe(d.read(), 2);
            Expect.toBeGreaterThan(order.indexOf("d"), order.indexOf("b"));
            Expect.toBeGreaterThan(order.indexOf("d"), order.indexOf("c"));
            Expect.toHaveLength(order.stream().filter("d"::equals).toList(), 1);
        });

        c.put("#9 linear convergence", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(a::read);

            int[] cCalls = {0};
            Fw.Comp<Integer> cc = fw.computed(() -> { cCalls[0]++; return a.read() + b.read(); });
            int[] dCalls = {0};
            Fw.Comp<Integer> d = fw.computed(() -> { dCalls[0]++; return a.read() + cc.read(); });

            Expect.toBe(d.read(), 0);
            cCalls[0] = 0; dCalls[0] = 0;

            a.write(1);
            Expect.toBe(d.read(), 3);
            Expect.toBe(cCalls[0], 1);
            Expect.toBe(dCalls[0], 1);
        });

        c.put("#10 exponential convergence", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(a::read);

            int[] cCalls = {0};
            Fw.Comp<Integer> cc = fw.computed(() -> { cCalls[0]++; return b.read() + a.read(); });
            int[] dCalls = {0};
            Fw.Comp<Integer> d = fw.computed(() -> { dCalls[0]++; return cc.read() + b.read(); });
            int[] eCalls = {0};
            Fw.Comp<Integer> e = fw.computed(() -> { eCalls[0]++; return d.read() + cc.read(); });

            Expect.toBe(e.read(), 0);
            cCalls[0] = 0; dCalls[0] = 0; eCalls[0] = 0;

            a.write(1);
            Expect.toBe(e.read(), 5);
            Expect.toBe(cCalls[0], 1);
            Expect.toBe(dCalls[0], 1);
            Expect.toBe(eCalls[0], 1);
        });

        c.put("#116 other listeners still notified after one disposes", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> cc = fw.computed(() -> a.read() * 2);
            int[] runs1 = {0};
            int[] runs2 = {0};

            Runnable dispose1 = fw.effect(() -> { cc.read(); runs1[0]++; });
            fw.effect(() -> { cc.read(); runs2[0]++; });

            Expect.toBe(runs1[0], 1);
            Expect.toBe(runs2[0], 1);

            dispose1.run();

            a.write(1);
            Expect.toBe(runs1[0], 1);
            Expect.toBe(runs2[0], 2);

            a.write(2);
            Expect.toBe(runs1[0], 1);
            Expect.toBe(runs2[0], 3);
        });

        c.put("#157 three-way diamond: sub updates when two of three deps unmark", fw -> {
            Fw.Sig<String> a = fw.signal("a");
            Fw.Comp<String> b = fw.computed(a::read);
            Fw.Comp<String> cc = fw.computed(() -> { a.read(); return "c"; });
            Fw.Comp<String> d = fw.computed(() -> { a.read(); return "d"; });

            int[] eCalls = {0};
            Fw.Comp<String> e = fw.computed(() -> {
                eCalls[0]++;
                return b.read() + " " + cc.read() + " " + d.read();
            });

            Expect.toBe(e.read(), "a c d");
            eCalls[0] = 0;

            a.write("aa");
            Expect.toBe(e.read(), "aa c d");
            Expect.toBe(eCalls[0], 1);
        });

        c.put("#187 effect disposal deactivates upstream computed", fw -> {
            Fw.Sig<String> a = fw.signal("a");
            int[] bCalls = {0};
            Fw.Comp<String> b = fw.computed(() -> { bCalls[0]++; return a.read(); });
            int[] cCalls = {0};
            Fw.Comp<String> cc = fw.computed(() -> { cCalls[0]++; return b.read(); });
            Fw.Comp<String> d = fw.computed(a::read);

            String[] result = {""};
            Runnable dispose = fw.effect(() -> result[0] = cc.read());

            Expect.toBe(result[0], "a");
            Expect.toBe(d.read(), "a");

            bCalls[0] = 0; cCalls[0] = 0;
            dispose.run();

            a.write("aa");

            Expect.toBe(bCalls[0], 0);
            Expect.toBe(cCalls[0], 0);
            Expect.toBe(d.read(), "aa");
        });

        c.put("#188 batch + dynamic deps: unnecessary recompute avoided", fw -> {
            int[] cCalls = {0};
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            Fw.Comp<Integer> cc = fw.computed(() -> { b.read(); cCalls[0]++; return null; });
            Fw.Comp<Integer> d = fw.computed(() -> { if (a.read() == 0) cc.read(); return null; });
            d.read();
            Expect.toBe(cCalls[0], 1);

            fw.batch(() -> { b.write(1); a.write(1); });
            d.read();
            Expect.toBe(cCalls[0], 1);
        });

        c.put("#189 multi-signal change: topological ordering preserved", fw -> {
            Fw.Sig<Integer> a = fw.signal(1);
            Fw.Sig<Integer> b = fw.signal(1);
            Fw.Sig<Integer> cSig = fw.signal(1);

            int[] dCalls = {0};
            Fw.Comp<Integer> d = fw.computed(() -> { dCalls[0]++; return cSig.read(); });

            Fw.Comp<Integer> e = fw.computed(() -> {
                if (a.read() > 0) { b.read(); d.read(); } else { b.read(); }
                return null;
            });

            e.read();
            dCalls[0] = 0;

            a.write(2); b.write(2); cSig.write(2);
            e.read();
            Expect.toBe(dCalls[0], 1);

            dCalls[0] = 0;
            a.write(-1); b.write(-1); cSig.write(-1);
            e.read();
            Expect.toBe(dCalls[0], 0);
        });

        c.put("#190 computed notifies newly-subscribed effect after prior read", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(a::read);
            Fw.Comp<Integer> cc = fw.computed(b::read);
            cc.read();

            int[] runs = {0};
            fw.effect(() -> { cc.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);

            a.write(1);
            Expect.toBe(runs[0], 2);
        });

        c.put("#191 effect sees latest computed value when subscribing after source change", fw -> {
            Fw.Sig<Integer> s = fw.signal(0);
            Fw.Comp<Integer> cc = fw.computed(s::read);
            cc.read();

            s.write(1);

            Integer[] seen = {null};
            fw.effect(() -> seen[0] = cc.read());
            Expect.toBe(seen[0], 1);
        });

        c.put("#192 effect not re-run when computed dep value unchanged", fw -> {
            Fw.Sig<Integer> s = fw.signal(0);
            Fw.Comp<Integer> cc = fw.computed(() -> { s.read(); return 0; });
            int[] runs = {0};
            fw.effect(() -> { cc.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);

            s.write(1);
            Expect.toBe(runs[0], 1);
        });

        c.put("#204 multi-source fan-in", fw -> {
            Fw.Sig<Integer> a = fw.signal(1);
            Fw.Sig<Integer> b = fw.signal(10);

            int[] cCalls = {0};
            Fw.Comp<Integer> cc = fw.computed(() -> { cCalls[0]++; return a.read() + b.read(); });

            int[] runs = {0};
            fw.effect(() -> { cc.read(); runs[0]++; });
            Expect.toBe(cc.read(), 11);
            Expect.toBe(runs[0], 1);
            cCalls[0] = 0; runs[0] = 0;

            fw.batch(() -> { a.write(2); b.write(20); });
            Expect.toBe(cc.read(), 22);
            Expect.toBe(cCalls[0], 1);
            Expect.toBe(runs[0], 1);
        });

        c.put("#205 multi-source cross-diamond", fw -> {
            Fw.Sig<Integer> a = fw.signal(1);
            Fw.Sig<Integer> b = fw.signal(10);

            int[] cCalls = {0};
            Fw.Comp<Integer> cc = fw.computed(() -> { cCalls[0]++; return a.read() + b.read(); });
            int[] dCalls = {0};
            Fw.Comp<Integer> d = fw.computed(() -> { dCalls[0]++; return a.read() * b.read(); });
            int[] eCalls = {0};
            Fw.Comp<Integer> e = fw.computed(() -> { eCalls[0]++; return cc.read() + d.read(); });

            Expect.toBe(e.read(), 21);
            cCalls[0] = 0; dCalls[0] = 0; eCalls[0] = 0;

            a.write(2); b.write(20);
            Expect.toBe(e.read(), 62);
            Expect.toBe(cCalls[0], 1);
            Expect.toBe(dCalls[0], 1);
            Expect.toBe(eCalls[0], 1);
        });

        c.put("#206 stacked diamonds", fw -> {
            Fw.Sig<Integer> a = fw.signal(1);
            Fw.Comp<Integer> b = fw.computed(a::read);
            Fw.Comp<Integer> cc = fw.computed(a::read);

            int[] dCalls = {0};
            Fw.Comp<Integer> d = fw.computed(() -> { dCalls[0]++; return b.read() + cc.read(); });

            Fw.Comp<Integer> e = fw.computed(d::read);
            Fw.Comp<Integer> f = fw.computed(d::read);

            int[] gCalls = {0};
            Fw.Comp<Integer> g = fw.computed(() -> { gCalls[0]++; return e.read() + f.read(); });

            Expect.toBe(g.read(), 4);
            dCalls[0] = 0; gCalls[0] = 0;

            a.write(2);
            Expect.toBe(g.read(), 8);
            Expect.toBe(dCalls[0], 1);
            Expect.toBe(gCalls[0], 1);
        });

        c.put("#207 wide fan-out: all effects fire once", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            final int N = 6;
            int[] runs = new int[N];

            for (int i = 0; i < N; i++) {
                final int k = i;
                Fw.Comp<Integer> cc = fw.computed(() -> a.read() + k);
                fw.effect(() -> { cc.read(); runs[k]++; });
            }

            for (int i = 0; i < N; i++) Expect.toBe(runs[i], 1);

            a.write(1);
            for (int i = 0; i < N; i++) Expect.toBe(runs[i], 2);

            a.write(2);
            for (int i = 0; i < N; i++) Expect.toBe(runs[i], 3);
        });

        c.put("#208 deep asymmetric join (depth 3 vs 1)", fw -> {
            Fw.Sig<Integer> a = fw.signal(1);
            Fw.Comp<Integer> b = fw.computed(a::read);
            Fw.Comp<Integer> cc = fw.computed(b::read);
            Fw.Comp<Integer> d = fw.computed(cc::read);
            Fw.Comp<Integer> e = fw.computed(a::read);

            int[] fCalls = {0};
            Fw.Comp<Integer> f = fw.computed(() -> { fCalls[0]++; return d.read() + e.read(); });

            Expect.toBe(f.read(), 2);
            fCalls[0] = 0;

            a.write(2);
            Expect.toBe(f.read(), 4);
            Expect.toBe(fCalls[0], 1);
        });

        return c;
    }
}
