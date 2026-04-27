package io.github.hbtweb.aliensignals.conformance;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Dynamic Dependencies — dep sets that change between evaluations.
 *
 * <p>Where upstream leans on JS truthiness of an object, the Java transcription
 * uses a nullable box and an explicit null test: the case is about the branch
 * being taken, not about what a language calls falsy.
 */
final class DynamicDeps {

    private DynamicDeps() {}

    static Map<String, Consumer<Fw>> cases() {
        Map<String, Consumer<Fw>> c = new LinkedHashMap<>();

        c.put("#12 active dep triggers, inactive dep does not", fw -> {
            Fw.Sig<String> a = fw.signal("a");
            Fw.Sig<String> b = fw.signal("b");
            Fw.Sig<Boolean> cond = fw.signal(true);

            int[] cCalls = {0};
            Fw.Comp<String> cc = fw.computed(() -> {
                cCalls[0]++;
                return cond.read() ? a.read() : b.read();
            });

            Expect.toBe(cc.read(), "a");
            Expect.toBe(cCalls[0], 1);

            b.write("bb");
            Expect.toBe(cc.read(), "a");
            Expect.toBe(cCalls[0], 1);

            a.write("aa");
            Expect.toBe(cc.read(), "aa");
            Expect.toBe(cCalls[0], 2);
        });

        c.put("#13 switching branches deactivates old deps", fw -> {
            Fw.Sig<String> a = fw.signal("a");
            Fw.Sig<String> b = fw.signal("b");
            Fw.Sig<Boolean> cond = fw.signal(true);

            int[] cCalls = {0};
            Fw.Comp<String> cc = fw.computed(() -> {
                cCalls[0]++;
                return cond.read() ? a.read() : b.read();
            });

            Expect.toBe(cc.read(), "a");
            cCalls[0] = 0;

            cond.write(false);
            Expect.toBe(cc.read(), "b");
            cCalls[0] = 0;

            a.write("aa");
            Expect.toBe(cc.read(), "b");
            Expect.toBe(cCalls[0], 0);

            b.write("bb");
            Expect.toBe(cc.read(), "bb");
            Expect.toBe(cCalls[0], 1);
        });

        c.put("#14 new deps updated before dependee", fw -> {
            Fw.Sig<Integer> a = fw.signal(1);
            Fw.Sig<Integer> b = fw.signal(10);
            Fw.Sig<Boolean> cond = fw.signal(false);

            Fw.Comp<Integer> cc = fw.computed(a::read);
            Fw.Comp<Integer> d = fw.computed(() -> cond.read() ? cc.read() : b.read());

            Expect.toBe(d.read(), 10);

            cond.write(true);
            a.write(2);
            Expect.toBe(d.read(), 2);
        });

        c.put("#16 lazy branch", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(a::read);
            Fw.Comp<Integer> cc = fw.computed(() -> a.read() > 0 ? a.read() : b.read());

            Expect.toBe(cc.read(), 0);
            a.write(1);
            Expect.toBe(cc.read(), 1);
            a.write(0);
            Expect.toBe(cc.read(), 0);
        });

        c.put("#165 computed dep cleanup doesn't delete sibling subscription", fw -> {
            Fw.Sig<Boolean> toggle = fw.signal(true);
            Fw.Sig<Integer> state = fw.signal(1);

            Fw.Comp<Integer> p = fw.computed(() -> toggle.read() ? state.read() : 111);
            Fw.Comp<Integer> pp = fw.computed(state::read);

            fw.effect(p::read);

            toggle.write(false);
            Expect.toBe(p.read(), 111);

            state.write(2);
            Expect.toBe(pp.read(), 2);
        });

        c.put("#166 after dep removed via branch switch, re-subscribing works", fw -> {
            Fw.Sig<Boolean> flag = fw.signal(true);
            Fw.Sig<Integer> src = fw.signal(1);
            Fw.Comp<Integer> cc = fw.computed(() -> flag.read() ? src.read() : 0);
            int[] seen = {-1};

            fw.effect(() -> seen[0] = cc.read());
            Expect.toBe(seen[0], 1);

            flag.write(false);
            Expect.toBe(seen[0], 0);

            src.write(2);

            flag.write(true);
            Expect.toBe(seen[0], 2);
        });

        c.put("#193 sequential dirty check: branch switch skips unreachable computed", fw -> {
            int[] cCalls = {0};
            Fw.Sig<Integer> a = fw.signal(1);          // upstream's {v:1}; null is its null
            Fw.Comp<Integer> b = fw.computed(a::read);
            Fw.Comp<Integer> cc = fw.computed(() -> { cCalls[0]++; return b.read(); });
            Fw.Comp<Integer> d = fw.computed(() -> b.read() != null ? cc.read() : 0);

            d.read();
            Expect.toBe(cCalls[0], 1);

            a.write(null);
            d.read();
            Expect.toBe(cCalls[0], 1);
        });

        c.put("#194 chained computed dirty reallocation via effect", fw -> {
            String[] seen = {""};
            Fw.Sig<int[]> items = fw.signal(null);
            Fw.Comp<Boolean> isLoaded = fw.computed(() -> items.read() != null);
            Fw.Comp<String> msg = fw.computed(() -> isLoaded.read() ? "loaded" : "not loaded");

            fw.effect(() -> seen[0] = msg.read());
            Expect.toBe(seen[0], "not loaded");

            items.write(new int[]{1, 2, 3});
            Expect.toBe(seen[0], "loaded");

            items.write(new int[]{4, 5});
            Expect.toBe(seen[0], "loaded");

            items.write(null);
            Expect.toBe(seen[0], "not loaded");
        });

        c.put("#195 chained computed dirty reallocation via manual read", fw -> {
            Fw.Sig<int[]> items = fw.signal(null);
            Fw.Comp<Boolean> isLoaded = fw.computed(() -> items.read() != null);
            Fw.Comp<String> msg = fw.computed(() -> isLoaded.read() ? "loaded" : "not loaded");

            Expect.toBe(msg.read(), "not loaded");

            items.write(new int[]{1, 2, 3});
            isLoaded.read();
            Expect.toBe(msg.read(), "loaded");

            items.write(null);
            Expect.toBe(msg.read(), "not loaded");
        });

        c.put("#196 maybe-dirty diamond: first dep unmarked, second still triggers", fw -> {
            int[] c3Calls = {0};
            Fw.Sig<Integer> src1 = fw.signal(0);
            Fw.Sig<Integer> src2 = fw.signal(0);
            Fw.Comp<Integer> c1 = fw.computed(src1::read);
            Fw.Comp<Integer> c2 = fw.computed(() -> (src1.read() % 2) + src2.read());
            Fw.Comp<Integer> c3 = fw.computed(() -> { c3Calls[0]++; return c1.read() + c2.read(); });

            c3.read();
            Expect.toBe(c3Calls[0], 1);

            src1.write(2);
            c3.read();
            Expect.toBe(c3Calls[0], 2);

            src2.write(1);
            c3.read();
            Expect.toBe(c3Calls[0], 3);
        });

        c.put("#197 chained value-equality stops propagation across multiple writes", fw -> {
            int[] c1Calls = {0};
            int[] c2Calls = {0};
            int[] effectRuns = {0};

            Fw.Sig<Integer> src = fw.signal(0);
            Fw.Comp<Integer> c1 = fw.computed(() -> { c1Calls[0]++; return src.read() % 2; });
            Fw.Comp<Integer> c2 = fw.computed(() -> { c2Calls[0]++; return c1.read() + 1; });

            fw.effect(() -> { c2.read(); effectRuns[0]++; });

            Expect.toBe(effectRuns[0], 1);
            c1Calls[0] = 0; c2Calls[0] = 0; effectRuns[0] = 0;

            src.write(2);
            src.write(4);
            src.write(6);

            Expect.toBeGreaterThanOrEqual(c1Calls[0], 1);
            Expect.toBe(c2Calls[0], 0);
            Expect.toBe(effectRuns[0], 0);
        });

        c.put("#198 effect discovers new branch deps", fw -> {
            Fw.Sig<Boolean> cond = fw.signal(false);
            Fw.Sig<String> a = fw.signal("value");
            int[] runs = {0};
            String[] seen = {""};

            fw.effect(() -> { runs[0]++; seen[0] = cond.read() ? a.read() : "other"; });

            Expect.toBe(seen[0], "other");
            Expect.toBe(runs[0], 1);

            a.write("Hi");
            Expect.toBe(seen[0], "other");
            Expect.toBe(runs[0], 1);

            cond.write(true);
            Expect.toBe(seen[0], "Hi");
            Expect.toBe(runs[0], 2);

            a.write("World");
            Expect.toBe(seen[0], "World");
            Expect.toBe(runs[0], 3);
        });

        c.put("#199 effect ignores inactive branch dep", fw -> {
            Fw.Sig<Boolean> cond = fw.signal(true);
            Fw.Sig<String> a = fw.signal("value");
            int[] runs = {0};
            String[] seen = {""};

            fw.effect(() -> { runs[0]++; seen[0] = cond.read() ? a.read() : "other"; });

            Expect.toBe(seen[0], "value");
            Expect.toBe(runs[0], 1);

            cond.write(false);
            Expect.toBe(seen[0], "other");
            Expect.toBe(runs[0], 2);

            a.write("changed");
            Expect.toBe(seen[0], "other");
            Expect.toBe(runs[0], 2);
        });

        c.put("#200 independent dep tracking across effects with dynamic deps", fw -> {
            Fw.Sig<Integer> a = fw.signal(1);
            Fw.Sig<Integer> b = fw.signal(2);
            Fw.Sig<Integer> cSig = fw.signal(0);
            Fw.Sig<Integer> fx1Out = fw.signal(0);
            Fw.Sig<Integer> fx2Out = fw.signal(0);

            int[] fx1Runs = {0};
            fw.effect(() -> {
                fx1Runs[0]++;
                int result = 0;
                if (cSig.read() < 2) result += a.read();
                if (cSig.read() > 1) result += b.read();
                fx1Out.write(result);
            });

            int[] fx2Runs = {0};
            fw.effect(() -> {
                fx2Runs[0]++;
                int result = 0;
                if (cSig.read() > 1) result += a.read();
                if (cSig.read() < 3) result += b.read();
                result += fx1Out.read();
                fx2Out.write(result);
            });

            Expect.toBe(fx1Out.read(), 1);
            Expect.toBe(fx2Out.read(), 3);

            fx1Runs[0] = 0; fx2Runs[0] = 0;

            b.write(3);
            Expect.toBe(fx1Out.read(), 1);
            Expect.toBe(fx2Out.read(), 4);
            Expect.toBe(fx1Runs[0], 0);
            Expect.toBe(fx2Runs[0], 1);

            fx1Runs[0] = 0; fx2Runs[0] = 0;

            cSig.write(2);
            Expect.toBe(fx1Out.read(), 3);
            Expect.toBe(fx2Out.read(), 7);
        });

        return c;
    }
}
