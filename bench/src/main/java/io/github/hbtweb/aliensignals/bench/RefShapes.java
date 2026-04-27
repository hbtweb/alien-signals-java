package io.github.hbtweb.aliensignals.bench;

import io.github.hbtweb.aliensignals.ref.*;

import java.util.ArrayList;
import java.util.List;

/**
 * Graph shapes used by the benchmarks. Each builder returns a driver whose
 * run(i) performs one full unit of reactive work for iteration i.
 *
 * Shapes follow the js-reactivity-benchmark / cellx families that upstream
 * alien-signals is tuned against.
 */
public final class RefShapes {

    private RefShapes() {}

    /** Signal set/get with no subscribers: the flag + equality fast path. */
    public static Driver bareSignal() {
        Signal<Integer> s = Signals.signal(0);
        return i -> { s.set(i & 0x7f); return s.get(); };
    }

    /** One signal -> chain of `depth` computeds. Set head, read tail. */
    public static Driver deepChain(int depth) {
        Signal<Integer> head = Signals.signal(0);
        Computed<Integer> cur = Signals.computed(v -> (head.get() + 1) & 0x7f);
        for (int d = 1; d < depth; d++) {
            Computed<Integer> prev = cur;
            cur = Signals.computed(v -> (prev.get() + 1) & 0x7f);
        }
        Computed<Integer> tail = cur;
        return i -> { head.set(i & 0x7f); return tail.get(); };
    }

    /** One signal -> `width` sibling computeds -> one summing sink. */
    public static Driver diamond(int width) {
        Signal<Integer> head = Signals.signal(0);
        List<Computed<Integer>> mid = new ArrayList<>(width);
        for (int w = 0; w < width; w++) {
            final int k = w;
            mid.add(Signals.computed(v -> (head.get() + k) & 0x7f));
        }
        Computed<Integer> sink = Signals.computed(v -> {
            int sum = 0;
            for (Computed<Integer> c : mid) sum += c.get();
            return sum & 0x7f;
        });
        return i -> { head.set(i & 0x7f); return sink.get(); };
    }

    /** One signal -> `width` computeds, each with its own watching effect. */
    public static Driver broadEffects(int width) {
        Signal<Integer> head = Signals.signal(0);
        int[] sink = new int[1];
        for (int w = 0; w < width; w++) {
            final int k = w;
            Computed<Integer> c = Signals.computed(v -> (head.get() + k) & 0x7f);
            Signals.effect(() -> sink[0] += c.get());
        }
        return i -> { head.set(i & 0x7f); return sink[0]; };
    }

    /** `width` signals -> `width` computeds -> one sink; only one signal moves. */
    public static Driver mux(int width) {
        List<Signal<Integer>> heads = new ArrayList<>(width);
        for (int w = 0; w < width; w++) heads.add(Signals.signal(w));
        List<Computed<Integer>> mid = new ArrayList<>(width);
        for (int w = 0; w < width; w++) {
            final int k = w;
            mid.add(Signals.computed(v -> (heads.get(k).get() * 2) & 0x7f));
        }
        Computed<Integer> sink = Signals.computed(v -> {
            int sum = 0;
            for (Computed<Integer> c : mid) sum += c.get();
            return sum & 0x7f;
        });
        return i -> { heads.get(i % width).set(i & 0x7f); return sink.get(); };
    }

    /**
     * Propagation that stops early: the head feeds a computed that clamps to a
     * constant, so downstream never actually changes. Exercises checkDirty's
     * pending-resolution path.
     */
    public static Driver avoidable(int depth) {
        Signal<Integer> head = Signals.signal(0);
        Computed<Integer> gate = Signals.computed(v -> head.get() > 0 ? 1 : 0);
        Computed<Integer> cur = gate;
        for (int d = 0; d < depth; d++) {
            Computed<Integer> prev = cur;
            cur = Signals.computed(v -> (prev.get() + 1) & 0x7f);
        }
        Computed<Integer> tail = cur;
        return i -> { head.set((i & 0x3f) + 1); return tail.get(); };
    }

    /** One signal read `n` times inside a single computed: link's dedupe path. */
    public static Driver repeatedObservers(int n) {
        Signal<Integer> s = Signals.signal(0);
        Computed<Integer> c = Signals.computed(v -> {
            int sum = 0;
            for (int k = 0; k < n; k++) sum += s.get();
            return sum & 0x7f;
        });
        return i -> { s.set(i & 0x7f); return c.get(); };
    }

    /**
     * cellx-style layered grid: `layers` rows of four cells, each row wired
     * from the row above in the classic rotate-and-mix pattern.
     */
    public static Driver cellx(int layers) {
        Signal<Integer> a = Signals.signal(1);
        Signal<Integer> b = Signals.signal(2);
        Signal<Integer> c = Signals.signal(3);
        Signal<Integer> d = Signals.signal(4);

        Computed<Integer>[] row = layered(a, b, c, d, layers);
        Computed<Integer> c0 = row[0], c1 = row[1], c2 = row[2], c3 = row[3];
        return i -> {
            a.set(i & 0x3f);
            d.set((i & 0x3f) + 1);
            return c0.get() + c1.get() + c2.get() + c3.get();
        };
    }

    @SuppressWarnings("unchecked")
    private static Computed<Integer>[] layered(Signal<Integer> a, Signal<Integer> b,
                                               Signal<Integer> c, Signal<Integer> d,
                                               int layers) {
        Computed<Integer> p0 = Signals.computed(v -> a.get());
        Computed<Integer> p1 = Signals.computed(v -> b.get());
        Computed<Integer> p2 = Signals.computed(v -> c.get());
        Computed<Integer> p3 = Signals.computed(v -> d.get());
        for (int l = 0; l < layers; l++) {
            Computed<Integer> q0 = p0, q1 = p1, q2 = p2, q3 = p3;
            p0 = Signals.computed(v -> q1.get());
            p1 = Signals.computed(v -> (q0.get() - q2.get()) & 0x7f);
            p2 = Signals.computed(v -> (q1.get() + q3.get()) & 0x7f);
            p3 = Signals.computed(v -> q2.get());
        }
        return new Computed[] { p0, p1, p2, p3 };
    }

    /** Batched writes to `width` signals feeding one effect. */
    public static Driver batchedEffect(int width) {
        List<Signal<Integer>> heads = new ArrayList<>(width);
        for (int w = 0; w < width; w++) heads.add(Signals.signal(w));
        int[] sink = new int[1];
        Signals.effect(() -> {
            int sum = 0;
            for (Signal<Integer> s : heads) sum += s.get();
            sink[0] = sum;
        });
        return i -> {
            Signals.batch(() -> { for (int w = 0; w < heads.size(); w++) heads.get(w).set((i + w) & 0x7f); });
            return sink[0];
        };
    }

    /**
     * Effects created and stopped every iteration: link/unlink churn, which is
     * where Link allocation dominates.
     */
    public static Driver effectChurn(int width) {
        List<Signal<Integer>> heads = new ArrayList<>(width);
        for (int w = 0; w < width; w++) heads.add(Signals.signal(w));
        int[] sink = new int[1];
        return i -> {
            Effect[] es = new Effect[heads.size()];
            for (int w = 0; w < heads.size(); w++) {
                final int k = w;
                es[w] = Signals.effect(() -> sink[0] += heads.get(k).get());
            }
            for (Effect e : es) e.stop();
            return sink[0];
        };
    }

    /**
     * A computed whose dependency set changes every run, forcing the
     * startTracking / endTracking purge path to do real work.
     */
    public static Driver dynamicDeps(int width) {
        List<Signal<Integer>> heads = new ArrayList<>(width);
        for (int w = 0; w < width; w++) heads.add(Signals.signal(w));
        Signal<Integer> pick = Signals.signal(0);
        Computed<Integer> c = Signals.computed(v -> {
            int p = pick.get();
            int sum = 0;
            for (int k = 0; k <= p % heads.size(); k++) sum += heads.get(k).get();
            return sum & 0x7f;
        });
        return i -> { pick.set(i & 0x7f); return c.get(); };
    }
}
