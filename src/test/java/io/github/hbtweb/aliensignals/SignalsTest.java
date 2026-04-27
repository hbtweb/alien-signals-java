package io.github.hbtweb.aliensignals;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static io.github.hbtweb.aliensignals.Signals.batch;
import static io.github.hbtweb.aliensignals.Signals.computed;
import static io.github.hbtweb.aliensignals.Signals.effect;
import static io.github.hbtweb.aliensignals.Signals.signal;
import static io.github.hbtweb.aliensignals.Signals.untrack;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Behavioural parity with stackblitz/alien-signals 3.1.2. The TS upstream
 * has eight Vitest spec files; this Java suite covers the load-bearing
 * paths (basic reactivity, computed memoisation, effect lifecycle, batch
 * semantics, untrack, dispose, diamond topology). Failures here are
 * load-bearing — they mean the JVM port has diverged from npm semantics.
 */
class SignalsTest {

    @Test
    void signalGetReturnsInitialValue() {
        Signal<Integer> a = signal(42);
        assertEquals(42, a.get());
    }

    @Test
    void signalSetUpdatesValue() {
        Signal<Integer> a = signal(0);
        a.set(7);
        assertEquals(7, a.get());
    }

    @Test
    void computedRunsOnceAndMemoises() {
        AtomicInteger runs = new AtomicInteger(0);
        Signal<Integer> a = signal(2);
        Computed<Integer> b = computed(prev -> {
            runs.incrementAndGet();
            return a.get() * 10;
        });
        assertEquals(20, b.get());
        assertEquals(20, b.get());
        assertEquals(20, b.get());
        assertEquals(1, runs.get(),
            "computed should memoise — three reads, one execution");
    }

    @Test
    void computedRecomputesWhenSignalChanges() {
        Signal<Integer> a = signal(2);
        Computed<Integer> b = computed(prev -> a.get() * 10);
        assertEquals(20, b.get());
        a.set(3);
        assertEquals(30, b.get());
    }

    @Test
    void effectRunsOnceImmediately() {
        AtomicInteger runs = new AtomicInteger(0);
        Signal<Integer> a = signal(1);
        effect(() -> {
            a.get();
            runs.incrementAndGet();
        });
        assertEquals(1, runs.get(), "effect runs eagerly on creation");
    }

    @Test
    void effectRerunsOnSignalChange() {
        AtomicInteger runs = new AtomicInteger(0);
        Signal<Integer> a = signal(1);
        effect(() -> {
            a.get();
            runs.incrementAndGet();
        });
        a.set(2);
        a.set(3);
        assertEquals(3, runs.get());
    }

    @Test
    void effectStopBreaksDependency() {
        AtomicInteger runs = new AtomicInteger(0);
        Signal<Integer> a = signal(1);
        Effect e = effect(() -> {
            a.get();
            runs.incrementAndGet();
        });
        a.set(2);
        assertEquals(2, runs.get());
        e.stop();
        a.set(3);
        a.set(4);
        assertEquals(2, runs.get(), "stopped effect must not re-run");
    }

    @Test
    void effectThroughComputed() {
        // effect → computed → signal: changing the signal must re-run the effect
        AtomicInteger runs = new AtomicInteger(0);
        Signal<Integer> a = signal(1);
        Computed<Integer> b = computed(prev -> a.get() * 2);
        effect(() -> {
            b.get();
            runs.incrementAndGet();
        });
        assertEquals(1, runs.get());
        a.set(2);
        assertEquals(2, runs.get());
    }

    @Test
    void clearSubscriptionsWhenUntracked() {
        // direct port of upstream effect.spec.ts test #1
        AtomicInteger bRunTimes = new AtomicInteger(0);

        Signal<Integer> a = signal(1);
        Computed<Integer> b = computed(prev -> {
            bRunTimes.incrementAndGet();
            return a.get() * 2;
        });
        Effect stop = effect(() -> { b.get(); });

        assertEquals(1, bRunTimes.get());
        a.set(2);
        assertEquals(2, bRunTimes.get());
        stop.stop();
        a.set(3);
        assertEquals(2, bRunTimes.get(),
            "after stop, the computed has no watcher and must not recompute");
    }

    @Test
    void batchDefersFlushUntilOuterEnd() {
        AtomicInteger runs = new AtomicInteger(0);
        Signal<Integer> a = signal(0);
        Signal<Integer> b = signal(0);
        effect(() -> {
            a.get();
            b.get();
            runs.incrementAndGet();
        });
        assertEquals(1, runs.get());

        batch(() -> {
            a.set(1);
            b.set(1);
        });
        assertEquals(2, runs.get(), "batch coalesces two sets into one effect run");

        batch(() -> {
            a.set(2);
        });
        assertEquals(3, runs.get());
    }

    @Test
    void untrackPreventsDependency() {
        AtomicInteger runs = new AtomicInteger(0);
        Signal<Integer> a = signal(1);
        Signal<Integer> b = signal(10);
        effect(() -> {
            a.get();
            untrack(() -> { b.get(); return null; });
            runs.incrementAndGet();
        });
        assertEquals(1, runs.get());
        b.set(99);
        assertEquals(1, runs.get(), "untracked read must not subscribe");
        a.set(2);
        assertEquals(2, runs.get(), "tracked read still subscribes");
    }

    @Test
    void diamondTopologyEvaluatesOnce() {
        // a → b
        // a → c
        // b,c → d
        // setting a should run d exactly once, with consistent b/c.
        AtomicInteger dRuns = new AtomicInteger(0);
        List<Integer> seen = new ArrayList<>();
        Signal<Integer> a = signal(1);
        Computed<Integer> b = computed(prev -> a.get() + 1);
        Computed<Integer> c = computed(prev -> a.get() * 2);
        effect(() -> {
            int sum = b.get() + c.get();
            seen.add(sum);
            dRuns.incrementAndGet();
        });
        // a=1: b=2, c=2, sum=4
        assertEquals(1, dRuns.get());
        assertEquals(Arrays.asList(4), seen);

        a.set(5);
        // a=5: b=6, c=10, sum=16. Should be exactly one new run.
        assertEquals(2, dRuns.get(),
            "diamond topology: changing the root must re-run leaf exactly once");
        assertEquals(Arrays.asList(4, 16), seen,
            "leaf must see a self-consistent (b,c) pair, not an intermediate");
    }

    @Test
    void computedDoesNotRecomputeWhenValueDoesNotChange() {
        AtomicInteger bRuns = new AtomicInteger(0);
        AtomicInteger eRuns = new AtomicInteger(0);
        Signal<Integer> a = signal(1);
        Computed<Integer> b = computed(prev -> {
            bRuns.incrementAndGet();
            return a.get() % 2 == 0 ? 0 : 1;
        });
        effect(() -> {
            b.get();
            eRuns.incrementAndGet();
        });
        assertEquals(1, bRuns.get());
        assertEquals(1, eRuns.get());

        a.set(3);   // odd → b stays 1 → effect should NOT re-run
        assertEquals(2, bRuns.get(), "b must recheck since a changed");
        assertEquals(1, eRuns.get(), "e must not re-run since b's value is unchanged");

        a.set(2);   // even → b becomes 0 → effect should re-run
        assertEquals(3, bRuns.get());
        assertEquals(2, eRuns.get());
    }

    @Test
    void nestedEffectStopsWhenOuterStops() {
        AtomicInteger inner = new AtomicInteger(0);
        Signal<Integer> a = signal(1);
        Effect outer = effect(() -> {
            effect(() -> {
                a.get();
                inner.incrementAndGet();
            });
        });
        assertEquals(1, inner.get());
        a.set(2);
        assertEquals(2, inner.get());
        outer.stop();
        a.set(3);
        assertEquals(2, inner.get(),
            "stopping outer effect should stop nested inner effects too");
    }

    // ──────────── upstream computed.spec.ts ports ────────────────────

    @Test
    void chainedComputedsPropagate() {
        Signal<Integer> src = signal(0);
        Computed<Integer> c1 = computed(prev -> src.get() % 2);
        Computed<Integer> c2 = computed(prev -> c1.get());
        Computed<Integer> c3 = computed(prev -> c2.get());

        c3.get();
        src.set(1);   // c1 -> dirty, c2/c3 -> pending
        c2.get();     // collapses c1/c2 to fresh
        src.set(3);   // c1 -> dirty, c2 -> pending
        assertEquals(1, c3.get());
    }

    @Test
    void diamondThroughBoolean() {
        // upstream: "should handle flags are indirectly updated during checkDirty"
        Signal<Boolean> a = signal(false);
        Computed<Boolean> b = computed(prev -> a.get());
        Computed<Integer>  c = computed(prev -> { b.get(); return 0; });
        Computed<Boolean> d = computed(prev -> { c.get(); return b.get(); });

        assertEquals(false, d.get());
        a.set(true);
        assertEquals(true, d.get());
    }

    @Test
    void revertedSignalDoesNotForceRecompute() {
        AtomicInteger times = new AtomicInteger(0);
        Signal<Integer> src = signal(0);
        Computed<Integer> c1 = computed(prev -> {
            times.incrementAndGet();
            return src.get();
        });
        c1.get();
        assertEquals(1, times.get());
        src.set(1);
        src.set(0);   // reverted before any read
        c1.get();
        assertEquals(1, times.get(),
            "if the source ends up at the original value, computed should NOT recompute");
    }

    // ──────────── upstream untrack.spec.ts ports (via setActiveSub) ──

    @Test
    void pauseTrackingInComputedViaSetActiveSub() {
        Signal<Integer> src = signal(0);
        AtomicInteger triggers = new AtomicInteger(0);
        Computed<Integer> c = computed(prev -> {
            triggers.incrementAndGet();
            ReactiveNode currentSub = Signals.setActiveSub(null);
            int value = src.get();
            Signals.setActiveSub(currentSub);
            return value;
        });
        assertEquals(0, c.get());
        assertEquals(1, triggers.get());
        src.set(1); src.set(2); src.set(3);
        assertEquals(0, c.get(), "computed kept the original value because src was untracked");
        assertEquals(1, triggers.get());
    }

    @Test
    void pauseTrackingInEffectViaSetActiveSub() {
        Signal<Integer> src = signal(0);
        Signal<Integer> is  = signal(0);
        AtomicInteger triggers = new AtomicInteger(0);
        effect(() -> {
            triggers.incrementAndGet();
            if (is.get() != 0) {
                ReactiveNode currentSub = Signals.setActiveSub(null);
                src.get();
                Signals.setActiveSub(currentSub);
            }
        });
        assertEquals(1, triggers.get());
        is.set(1);
        assertEquals(2, triggers.get());
        src.set(1); src.set(2); src.set(3);
        assertEquals(2, triggers.get(), "src reads were untracked, no re-run");
        is.set(2);
        assertEquals(3, triggers.get());
        is.set(0);
        assertEquals(4, triggers.get());
        src.set(7); src.set(8); src.set(9);
        assertEquals(4, triggers.get());
    }

    // ──────────── upstream effectScope.spec.ts ports ─────────────────

    @Test
    void effectScopeStopsContainedEffects() {
        Signal<Integer> count = signal(1);
        AtomicInteger triggers = new AtomicInteger(0);
        Effect stopScope = Signals.effectScope(() -> {
            effect(() -> { count.get(); triggers.incrementAndGet(); });
            assertEquals(1, triggers.get());
            count.set(2);
            assertEquals(2, triggers.get());
        });
        count.set(3);
        assertEquals(3, triggers.get());
        stopScope.stop();
        count.set(4);
        assertEquals(3, triggers.get(), "after scope stop, contained effect must be silent");
    }

    @Test
    void signalIdentityCheckSkipsNoOpWrite() {
        AtomicInteger runs = new AtomicInteger(0);
        Signal<Integer> a = signal(5);
        effect(() -> {
            a.get();
            runs.incrementAndGet();
        });
        assertEquals(1, runs.get());
        a.set(5);   // same value
        assertEquals(1, runs.get(), "writing identical value must not propagate");
    }
}
