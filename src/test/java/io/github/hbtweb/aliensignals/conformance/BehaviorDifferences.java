package io.github.hbtweb.aliensignals.conformance;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Behavioural Differences — characterisation, not conformance.
 *
 * <p>Upstream's cases in this section return a string classifying what the
 * framework does rather than asserting a single right answer, because more
 * than one answer is legitimate. Each case here asserts the classification
 * this port produces, which turns the section into a regression lock: a change
 * that silently moves the port from one legitimate behaviour to another fails.
 *
 * <p>The expected string is upstream's own answer, obtained by running these
 * same cases against the vendored {@code alien-signals@3.2.1} build under
 * Node. Where the port deliberately differs, the case says so and says why.
 */
final class BehaviorDifferences {

    private BehaviorDifferences() {}

    private static void classifies(String actual, String expected) {
        Expect.toBe(actual, expected);
    }

    static Map<String, Consumer<Fw>> cases() {
        Map<String, Consumer<Fw>> c = new LinkedHashMap<>();

        c.put("#17 computed evaluation timing [lazy]", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] calls = {0};
            Fw.Comp<Integer> b = fw.computed(() -> { calls[0]++; return a.read(); });
            int eagerCalls = calls[0];
            b.read();
            classifies(eagerCalls == 0 ? "lazy" : "eager", "lazy");
        });

        c.put("#15 unread computed subscription [no subscription]", fw -> {
            Fw.Sig<String> a = fw.signal("a");
            Fw.Comp<String> b = fw.computed(a::read);

            int[] cCalls = {0};
            Fw.Comp<String> cc = fw.computed(() -> { cCalls[0]++; return a.read(); });
            b.read();
            int before = cCalls[0];
            a.write("aa");
            b.read();
            classifies(cCalls[0] == before ? "no subscription" : "subscribes eagerly",
                       "no subscription");
        });

        c.put("#146 recompute count on multiple dep changes [single recompute]", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            int[] cCalls = {0};
            Fw.Comp<Integer> cc = fw.computed(() -> { cCalls[0]++; return a.read() + b.read(); });
            cc.read();
            cCalls[0] = 0;
            a.write(1);
            b.write(1);
            cc.read();
            classifies(cCalls[0] <= 1 ? "single recompute" : cCalls[0] + " recomputes",
                       "single recompute");
        });

        // DELIBERATE DIVERGENCE. Upstream classifies "===" because JS NaN !== NaN.
        // This port classifies "Object.is" because Double.equals compares by
        // doubleToLongBits, making NaN equal to itself — the same rule Java
        // collections use, and a direct consequence of the documented decision to
        // read upstream's !== as Objects.equals. See the Equality section of the
        // README.
        c.put("#29 NaN equality semantics [Object.is — differs from upstream '===']", fw -> {
            Fw.Sig<Double> a = fw.signal(Double.NaN);
            int[] calls = {0};
            Fw.Comp<Double> cc = fw.computed(() -> { calls[0]++; return a.read(); });
            cc.read();
            calls[0] = 0;
            a.write(Double.NaN);
            cc.read();
            classifies(calls[0] == 0 ? "Object.is" : "===", "Object.is");
        });

        c.put("#167 computed NaN downstream propagation [Object.is — differs from upstream '===']", fw -> {
            Fw.Sig<Integer> a = fw.signal(1);
            double[] value = {5};
            Fw.Comp<Double> cc = fw.computed(() -> { a.read(); return value[0]; });
            int[] dCalls = {0};
            Fw.Comp<Double> d = fw.computed(() -> { dCalls[0]++; return cc.read(); });
            d.read();

            value[0] = Double.NaN;
            a.write(2);
            d.read();
            dCalls[0] = 0;

            a.write(3);
            d.read();
            classifies(dCalls[0] == 0 ? "Object.is" : "===", "Object.is");
        });

        c.put("#30 same-reference signal write [skips]", fw -> {
            Object obj = new Object();
            Fw.Sig<Object> a = fw.signal(obj);
            int[] calls = {0};
            Fw.Comp<Object> cc = fw.computed(() -> { calls[0]++; return a.read(); });
            cc.read();
            calls[0] = 0;
            a.write(obj);
            cc.read();
            classifies(calls[0] == 0 ? "skips" : "propagates", "skips");
        });

        c.put("#176 batch return value [returns value]", fw -> {
            Integer result = fw.batchValue(() -> 42);
            classifies(result != null && result == 42 ? "returns value" : "returns void",
                       "returns value");
        });

        c.put("#173 mid-propagation read isolation [post-write]", fw -> {
            Fw.Sig<Boolean> a = fw.signal(false);
            Fw.Sig<Integer> b = fw.signal(0);
            Integer[] saw = {null};
            String verdict;
            try {
                fw.effect(() -> { if (a.read()) b.write(1); });
                fw.effect(() -> { if (a.read()) saw[0] = b.read(); });
                a.write(true);
                verdict = saw[0] == null ? "unknown"
                        : saw[0] == 0 ? "pre-write"
                        : saw[0] == 1 ? "post-write" : "unknown";
            } catch (RuntimeException e) {
                verdict = "throws";
            }
            classifies(verdict, "post-write");
        });

        c.put("#174 intra-run read-after-write [post-write]", fw -> {
            Fw.Sig<Boolean> a = fw.signal(false);
            Fw.Sig<Integer> b = fw.signal(0);
            Integer[] raw = {null};
            String verdict;
            try {
                fw.effect(() -> { if (a.read()) { b.write(1); raw[0] = b.read(); } });
                a.write(true);
                verdict = raw[0] == null ? "unknown"
                        : raw[0] == 0 ? "pre-write"
                        : raw[0] == 1 ? "post-write" : "unknown";
            } catch (RuntimeException e) {
                verdict = "throws";
            }
            classifies(verdict, "post-write");
        });

        c.put("#88 effect subscription after first-run throw [keeps subscribed]", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] runs = {0};
            try {
                fw.effect(() -> { runs[0]++; a.read(); throw new IllegalStateException("first run error"); });
            } catch (RuntimeException e) { /* expected */ }
            runs[0] = 0;
            try { a.write(1); } catch (RuntimeException e) { /* expected */ }
            classifies(runs[0] == 0 ? "unsubscribes" : "keeps subscribed", "keeps subscribed");
        });

        c.put("#106 effect throw isolation in flush [halts flush]", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] runs1 = {0};
            int[] runs3 = {0};
            fw.effect(() -> { a.read(); runs1[0]++; });
            try {
                fw.effect(() -> { if (a.read() == 1) throw new IllegalStateException("effect2 error"); });
            } catch (RuntimeException e) { /* expected */ }
            fw.effect(() -> { a.read(); runs3[0]++; });
            runs1[0] = 0;
            runs3[0] = 0;
            try { a.write(1); } catch (RuntimeException e) { /* expected */ }
            classifies(runs1[0] > 0 && runs3[0] > 0 ? "continues" : "halts flush", "halts flush");
        });

        c.put("#86 computed error caching [returns stale]", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] calls = {0};
            Fw.Comp<Integer> b = fw.computed(() -> {
                calls[0]++;
                if (a.read() == 0) throw new IllegalStateException("cached error");
                return a.read();
            });
            try { b.read(); } catch (RuntimeException e) { /* expected */ }
            int callsAfter = calls[0];
            boolean secondThrew = false;
            try { b.read(); } catch (RuntimeException e) { secondThrew = true; }
            String verdict = calls[0] > callsAfter ? "re-evaluates"
                           : secondThrew ? "caches error" : "returns stale";
            classifies(verdict, "returns stale");
        });

        c.put("#107 non-Error throw caching [returns stale]", fw -> {
            // JS can throw a bare string; the Java analogue is a throwable that is
            // not the library's own, so a distinct unchecked type stands in.
            Fw.Sig<Integer> a = fw.signal(0);
            int[] calls = {0};
            Fw.Comp<Integer> b = fw.computed(() -> {
                calls[0]++;
                if (a.read() == 0) throw new IllegalArgumentException("string error");
                return a.read();
            });
            try { b.read(); } catch (RuntimeException e) { /* expected */ }
            int callsAfter = calls[0];
            boolean secondThrew = false;
            try { b.read(); } catch (RuntimeException e) { secondThrew = true; }
            String verdict = calls[0] > callsAfter ? "re-evaluates"
                           : secondThrew ? "caches error" : "returns stale";
            classifies(verdict, "returns stale");
        });

        c.put("#49 inner write re-run through computed chain [runs 1x per write]", fw -> {
            Fw.Sig<Integer> s = fw.signal(0);
            Fw.Comp<Integer> cc = fw.computed(s::read);
            int[] runs = {0};

            try {
                fw.effect(() -> {
                    runs[0]++;
                    if (runs[0] > 20) throw new IllegalStateException("bail");
                    if (cc.read() > 0) s.write(0);
                });
            } catch (RuntimeException e) { /* expected */ }

            runs[0] = 0;
            try { s.write(1); } catch (RuntimeException e) { /* expected */ }
            int run1 = runs[0];
            int val1 = s.read();

            runs[0] = 0;
            try { s.write(2); } catch (RuntimeException e) { /* expected */ }
            int run2 = runs[0];
            int val2 = s.read();

            String verdict = run1 == 0 ? "no re-run"
                           : val1 != 0 ? "broken"
                           : (val2 != 0 || run2 == 0) ? "runs " + run1 + "x, then blocks"
                           : "runs " + run1 + "x per write";
            classifies(verdict, "runs 1x per write");
        });

        c.put("#62 infinite loop in effect [no throw]", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] it = {0};
            String verdict;
            try {
                fw.effect(() -> {
                    if (it[0]++ > 200) throw new IllegalStateException("bail");
                    a.write(a.read() + 1);
                });
                verdict = "no throw";
            } catch (RuntimeException | StackOverflowError e) {
                verdict = it[0] <= 200 ? "cycle detected" : "manual bail (200+)";
            }
            classifies(verdict, "no throw");
        });

        c.put("#175 effect multi-signal write batching [unbatched (2 runs)]", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            Fw.Sig<Integer> cSig = fw.signal(0);
            fw.effect(() -> {
                int v = a.read();
                b.write(v + 1);
                cSig.write(v + 2);
            });
            Fw.Comp<Integer> d = fw.computed(() -> b.read() + cSig.read());
            int[] runs = {0};
            fw.effect(() -> { d.read(); runs[0]++; });
            runs[0] = 0;
            a.write(10);
            classifies(runs[0] <= 1 ? "batched" : "unbatched (" + runs[0] + " runs)",
                       "unbatched (2 runs)");
        });

        return c;
    }
}
