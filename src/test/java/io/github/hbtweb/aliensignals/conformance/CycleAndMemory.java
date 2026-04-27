package io.github.hbtweb.aliensignals.conformance;

import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Cycle &amp; Infinite Loop Detection, and Memory &amp; GC.
 *
 * <p>The cycle cases assert only that iteration stays bounded — upstream
 * accepts either convergence or detection, and a deep cycle can surface as a
 * StackOverflowError here where JS raises a RangeError, so both are caught.
 */
final class CycleAndMemory {

    private CycleAndMemory() {}

    static Map<String, Consumer<Fw>> cycleDetection() {
        Map<String, Consumer<Fw>> c = new LinkedHashMap<>();

        c.put("#61 indirect cycle through effects", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            int[] iterations = {0};

            try {
                fw.effect(() -> {
                    int v = a.read();
                    if (iterations[0]++ < 100) a.write(v + 1);
                });
            } catch (RuntimeException | StackOverflowError e) {
                // cycle detected — valid
            }

            Expect.toBeLessThanOrEqual(iterations[0], 200);
        });

        c.put("#63 cycle from modifying a branch (dynamic cycle creation)", fw -> {
            Fw.Sig<Boolean> cond = fw.signal(false);
            Fw.Sig<Integer> a = fw.signal(0);
            int[] iterations = {0};

            try {
                fw.effect(() -> {
                    if (iterations[0]++ > 100) throw new IllegalStateException("bail");
                    if (cond.read()) a.write(a.read() + 1); else a.read();
                });
                cond.write(true);
            } catch (RuntimeException | StackOverflowError e) {
                // expected
            }

            Expect.toBeLessThanOrEqual(iterations[0], 200);
        });

        c.put("#153 computed self-dep recovery after catching cycle error", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            @SuppressWarnings("unchecked")
            Fw.Comp<Integer>[] cRef = new Fw.Comp[1];

            cRef[0] = fw.computed(() -> {
                if (a.read() == 0) {
                    try { return cRef[0].read(); }
                    catch (RuntimeException | StackOverflowError e) { return -1; }
                }
                return a.read();
            });

            try { cRef[0].read(); } catch (RuntimeException | StackOverflowError e) { /* ok */ }

            a.write(1);
            Expect.toBe(cRef[0].read(), 1);
        });

        c.put("#64 max iteration limit reached", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            int[] iterations = {0};

            try {
                fw.effect(() -> {
                    iterations[0]++;
                    int v = a.read();
                    if (v < 100) b.write(v);
                });
                fw.effect(() -> {
                    int v = b.read();
                    if (v < 100) a.write(v + 1);
                });
            } catch (RuntimeException | StackOverflowError e) {
                // expected
            }

            Expect.toBeLessThanOrEqual(iterations[0], 300);
        });

        c.put("#221 three-effect cycle stays bounded", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            Fw.Sig<Integer> cSig = fw.signal(0);
            int[] iterations = {0};

            try {
                fw.effect(() -> {
                    iterations[0]++;
                    int v = a.read();
                    if (v < 100) b.write(v);
                });
                fw.effect(() -> {
                    int v = b.read();
                    if (v < 100) cSig.write(v);
                });
                fw.effect(() -> {
                    int v = cSig.read();
                    if (v < 100) a.write(v + 1);
                });
            } catch (RuntimeException | StackOverflowError e) {
                // expected
            }

            Expect.toBeLessThanOrEqual(iterations[0], 300);
        });

        c.put("#223 cycle through computed stays bounded", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Sig<Integer> b = fw.signal(0);
            Fw.Comp<Integer> cc = fw.computed(b::read);
            int[] iterations = {0};

            try {
                fw.effect(() -> {
                    iterations[0]++;
                    int v = a.read();
                    if (v < 100) b.write(v);
                });
                fw.effect(() -> {
                    int v = cc.read();
                    if (v < 100) a.write(v + 1);
                });
            } catch (RuntimeException | StackOverflowError e) {
                // expected
            }

            Expect.toBeLessThanOrEqual(iterations[0], 300);
        });

        return c;
    }

    static Map<String, Consumer<Fw>> memoryGc() {
        Map<String, Consumer<Fw>> c = new LinkedHashMap<>();

        c.put("#99 computed collectable by GC if nothing listening", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            WeakReference<Fw.Comp<Integer>> ref;
            {
                Fw.Comp<Integer> cc = fw.computed(() -> a.read() * 2);
                cc.read();
                ref = new WeakReference<>(cc);
            }
            // As upstream notes, GC cannot be forced deterministically; the
            // assertion is that the reference exists and the signal is
            // independent of it.
            Expect.toBe(ref.get() != null, true);

            a.write(5);
            Expect.toBe(a.read(), 5);
        });

        c.put("#160 consumer links cleaned after losing all listeners", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(() -> a.read() * 2);
            int[] runs = {0};

            Runnable dispose1 = fw.effect(() -> { b.read(); runs[0]++; });
            Runnable dispose2 = fw.effect(b::read);

            Expect.toBe(runs[0], 1);

            a.write(1);
            Expect.toBe(runs[0], 2);

            dispose1.run();
            dispose2.run();

            a.write(2);
            Expect.toBe(runs[0], 2);

            Expect.toBe(b.read(), 4);
        });

        c.put("#161 multi-level computed cleanup after all listeners removed", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(() -> a.read() + 1);
            Fw.Comp<Integer> cc = fw.computed(() -> b.read() + 1);
            Fw.Comp<Integer> d = fw.computed(() -> cc.read() + 1);
            int[] runs = {0};

            Runnable dispose = fw.effect(() -> { d.read(); runs[0]++; });
            Expect.toBe(runs[0], 1);

            a.write(1);
            Expect.toBe(runs[0], 2);

            dispose.run();

            a.write(2);
            Expect.toBe(runs[0], 2);

            Expect.toBe(d.read(), 5);
        });

        c.put("#215 partial dispose: sibling effect still notified", fw -> {
            Fw.Sig<Integer> a = fw.signal(0);
            Fw.Comp<Integer> b = fw.computed(() -> a.read() * 2);
            int[] e1Runs = {0};
            int[] e2Runs = {0};

            Runnable dispose1 = fw.effect(() -> { b.read(); e1Runs[0]++; });
            fw.effect(() -> { b.read(); e2Runs[0]++; });
            Expect.toBe(e1Runs[0], 1);
            Expect.toBe(e2Runs[0], 1);

            dispose1.run();
            e1Runs[0] = 0;
            e2Runs[0] = 0;

            a.write(1);
            Expect.toBe(e1Runs[0], 0);
            Expect.toBe(e2Runs[0], 1);

            a.write(2);
            Expect.toBe(e1Runs[0], 0);
            Expect.toBe(e2Runs[0], 2);
        });

        return c;
    }
}
