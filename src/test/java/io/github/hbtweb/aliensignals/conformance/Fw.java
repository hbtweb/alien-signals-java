package io.github.hbtweb.aliensignals.conformance;

import java.util.function.Supplier;

/**
 * The reactive-framework surface the upstream conformance suite is written
 * against — a Java transcription of {@code ReactiveFramework} from
 * {@code reactive-framework-test-suite@0.0.2}, the suite
 * {@code stackblitz/alien-signals} runs itself against in
 * {@code tests/conformance.spec.ts}.
 *
 * <p>Cases are written to this interface and never to the library directly, so
 * the same 179 cases can be pointed at any implementation — which is the whole
 * reason the suite exists, and the reason it is a usable oracle for a port.
 */
public interface Fw {

    interface Sig<T> {
        T read();
        void write(T v);
    }

    interface Comp<T> {
        T read();
    }

    <T> Sig<T> signal(T initialValue);

    <T> Comp<T> computed(Supplier<T> fn);

    /** Returns the disposer, mirroring the function upstream's effect() returns. */
    Runnable effect(Runnable fn);

    /** An effect whose body returns a cleanup; the disposer is returned. */
    Runnable effectWithCleanup(java.util.function.Supplier<Runnable> fn);

    /** Run fn inside an effect scope and dispose the scope, as fw.run does upstream. */
    void run(Runnable fn);

    void batch(Runnable fn);

    /** Batch forwarding the body's result. */
    <T> T batchValue(Supplier<T> fn);

    <T> T untracked(Supplier<T> fn);

    /**
     * Whether {@code effect} supports returning a cleanup function. Upstream
     * probes for this and skips the cases that need it; 3.2.1 added it, and a
     * port that has not caught up yet should skip rather than fail.
     */
    default boolean hasEffectCleanup() { return true; }

    /** Thrown by a case that the implementation under test cannot support. */
    final class SkipTest extends RuntimeException {
        SkipTest(String reason) { super(reason); }
    }

    /**
     * Whether a computed may throw and the graph then recover — upstream probes
     * for this rather than assuming it, because a framework that forbids it is
     * also considered conformant.
     */
    default boolean hasComputedThrows() {
        boolean[] ok = {false};
        try {
            run(() -> {
                Sig<Integer> s = signal(1);
                Comp<Integer> c = computed(() -> {
                    if (s.read() == 0) throw new IllegalStateException("probe");
                    return s.read();
                });
                boolean threw = false;
                try { s.write(0); } catch (RuntimeException e) { threw = true; }
                try { c.read(); } catch (RuntimeException e) { threw = true; }
                if (!threw) return;
                s.write(1);
                if (c.read() != 1) throw new IllegalStateException("no recovery");
                ok[0] = true;
            });
        } catch (RuntimeException e) {
            return false;
        }
        return ok[0];
    }
}
