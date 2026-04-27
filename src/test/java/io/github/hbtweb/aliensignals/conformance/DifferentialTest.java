package io.github.hbtweb.aliensignals.conformance;

import io.github.hbtweb.aliensignals.Computed;
import io.github.hbtweb.aliensignals.Effect;
import io.github.hbtweb.aliensignals.Signal;
import io.github.hbtweb.aliensignals.Signals;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Differential test against the real upstream implementation.
 *
 * <p>The transcribed conformance suite checks the cases upstream thought to
 * write down. This checks the ones nobody wrote down: randomised graphs and
 * operation sequences run against both this port and the vendored
 * {@code alien-signals@3.2.1} ES-module build under Node, and the full traces
 * are compared. A trace records every computed evaluation, every effect body
 * and every cleanup, with its value, so a divergence in recomputation count
 * shows up, not only a wrong final answer.
 *
 * <p>Scenarios are generated once, in Java, and shipped to the JS side as
 * JSON. Neither side owns a random number generator the other has to match,
 * which is the usual way a cross-language fuzzer quietly stops comparing the
 * same thing.
 *
 * <p>Skipped, not failed, when Node is unavailable.
 *
 * <p><b>Scope limit — read before trusting a green run.</b> Every value this
 * generates is a small {@code int}: a primitive in JS, an {@code Integer} under
 * {@code Objects.equals} in Java. On that domain the two change-detection gates
 * provably coincide, so this test cannot see a divergence caused by equality
 * semantics — it cannot even express an equal-but-not-identical write. That
 * whole axis is covered by {@code GatingTest} instead, which enumerates it per
 * value kind and records where the port deliberately differs.
 */
class DifferentialTest {

    private static final int SCENARIOS = 1000;

    /**
     * A body that writes to its own upstream can cycle. Both sides count log
     * entries against the same budget and bail identically, so a cycle shows
     * up as a matching {@code !BUDGET} rather than as a hang on one side.
     */
    private static final int BUDGET = 2000;

    private static final class BudgetExceeded extends RuntimeException {}

    // ─────────────────────────────────────────────────────────────────
    // Scenario model
    // ─────────────────────────────────────────────────────────────────

    /** A dep reference: kind 0 = signal, kind 1 = computed. */
    private record Ref(int kind, int index) {}

    private record CompSpec(List<Ref> deps, int mode, int gate, int write) {}

    /**
     * @param write   signal index this body writes to, or -1 — the inner-write
     *                path, which needs a body that writes to reach it at all
     * @param child   a nested effect this body creates each run, or null
     * @param throwAt run number on which this body throws, or -1
     */
    private record EffSpec(List<Ref> deps, boolean cleanup, int write,
                           List<Ref> child, int throwAt) {}

    private record Op(String t, int i, int v, List<int[]> sets) {}

    /**
     * @param wrapped hold each signal value in a fresh one-element aggregate, so
     *                every write is equal-but-not-identical — the axis plain int
     *                values structurally cannot reach
     */
    private record Scenario(List<Integer> signals, List<CompSpec> computeds,
                            List<EffSpec> effects, List<Op> ops, boolean wrapped) {}

    private static Scenario generate(long seed) {
        Random r = new Random(seed);
        int nSignals  = 2 + r.nextInt(4);
        int nComputed = 1 + r.nextInt(8);
        int nEffects  = r.nextInt(4);

        List<Integer> signals = new ArrayList<>();
        for (int i = 0; i < nSignals; i++) signals.add(r.nextInt(8));

        List<CompSpec> computeds = new ArrayList<>();
        for (int c = 0; c < nComputed; c++) {
            int arity = 1 + r.nextInt(3);
            List<Ref> deps = new ArrayList<>();
            for (int k = 0; k < arity; k++) {
                // may reference any signal, or any EARLIER computed
                boolean useComputed = c > 0 && r.nextInt(2) == 0;
                deps.add(useComputed ? new Ref(1, r.nextInt(c)) : new Ref(0, r.nextInt(nSignals)));
            }
            // a computed that writes to a signal: the side-channel path
            int cWrite = r.nextInt(6) == 0 ? r.nextInt(nSignals) : -1;
            computeds.add(new CompSpec(deps, r.nextInt(2), r.nextInt(nSignals), cWrite));
        }

        List<EffSpec> effects = new ArrayList<>();
        for (int e = 0; e < nEffects; e++) {
            int arity = 1 + r.nextInt(3);
            List<Ref> deps = new ArrayList<>();
            for (int k = 0; k < arity; k++) {
                boolean useComputed = r.nextInt(2) == 0;
                deps.add(useComputed ? new Ref(1, r.nextInt(nComputed)) : new Ref(0, r.nextInt(nSignals)));
            }
            int write = r.nextInt(3) == 0 ? r.nextInt(nSignals) : -1;
            List<Ref> child = null;
            if (r.nextInt(3) == 0) {
                int ca = 1 + r.nextInt(2);
                child = new ArrayList<>();
                for (int k = 0; k < ca; k++) {
                    boolean uc = r.nextInt(2) == 0;
                    child.add(uc ? new Ref(1, r.nextInt(nComputed)) : new Ref(0, r.nextInt(nSignals)));
                }
            }
            int throwAt = r.nextInt(8) == 0 ? 1 + r.nextInt(3) : -1;
            effects.add(new EffSpec(deps, r.nextInt(3) == 0, write, child, throwAt));
        }

        List<Op> ops = new ArrayList<>();
        List<Integer> liveEffects = new ArrayList<>();
        for (int e = 0; e < nEffects; e++) liveEffects.add(e);
        int nOps = 8 + r.nextInt(25);
        for (int o = 0; o < nOps; o++) {
            int pick = r.nextInt(10);
            if (pick < 4) {
                ops.add(new Op("set", r.nextInt(nSignals), r.nextInt(8), null));
            } else if (pick < 6) {
                ops.add(new Op("read", r.nextInt(nComputed), 0, null));
            } else if (pick < 8) {
                int n = 1 + r.nextInt(3);
                List<int[]> sets = new ArrayList<>();
                for (int k = 0; k < n; k++) sets.add(new int[]{r.nextInt(nSignals), r.nextInt(8)});
                ops.add(new Op("batch", 0, 0, sets));
            } else if (pick == 8) {
                ops.add(new Op("untrack", r.nextInt(nComputed), 0, null));
            } else if (!liveEffects.isEmpty()) {
                ops.add(new Op("dispose", liveEffects.remove(r.nextInt(liveEffects.size())), 0, null));
            }
        }
        return new Scenario(signals, computeds, effects, ops, seed % 2 == 1);
    }

    // ─────────────────────────────────────────────────────────────────
    // Java interpreter — must mirror driver.mjs exactly
    // ─────────────────────────────────────────────────────────────────

    private static String runJava(Scenario sc) {
        List<String> log = new ArrayList<>();
        int[] steps = {0};
        java.util.function.Consumer<String> note = msg -> {
            if (++steps[0] > BUDGET) throw new BudgetExceeded();
            log.add(msg);
        };
        try {
            // Mirrors driver.mjs. When wrapped, each write carries a fresh
            // one-element List — equal-but-not-identical — and the signals are
            // built with Signals.UPSTREAM so the port gates aggregates by
            // identity exactly as JS does. Without this the fuzzer's whole
            // value domain sits where the two gates provably coincide.
            java.util.function.IntFunction<Object> box =
                sc.wrapped() ? n -> List.of(n) : n -> n;
            @SuppressWarnings("unchecked")
            java.util.function.ToIntFunction<Object> unbox = sc.wrapped()
                ? v -> v == null ? 0 : ((List<Integer>) v).get(0)
                : v -> v == null ? 0 : (Integer) v;
            java.util.function.BiPredicate<Object, Object> eq =
                sc.wrapped() ? Signals.UPSTREAM : null;

            List<Signal<Object>> sigs = new ArrayList<>();
            for (int v : sc.signals()) sigs.add(Signals.signal(box.apply(v), eq));
            List<Computed<Integer>> comps = new ArrayList<>();

            // See driver.mjs: a never-evaluated computed is undefined there and
            // null here, so both fold to 0 rather than diverging on the language's
            // choice of empty value.
            java.util.function.ToIntFunction<Ref> read = ref -> {
                if (ref.kind() == 0) return unbox.applyAsInt(sigs.get(ref.index()).get());
                Integer v = comps.get(ref.index()).get();
                return v == null ? 0 : v;
            };

            for (int id = 0; id < sc.computeds().size(); id++) {
                CompSpec spec = sc.computeds().get(id);
                final int cid = id;
                comps.add(Signals.computed(prev -> {
                    int sum = 0;
                    if (spec.mode() == 0) {
                        for (Ref d : spec.deps()) sum += read.applyAsInt(d);
                    } else {
                        int g = unbox.applyAsInt(sigs.get(spec.gate()).get());
                        int len = spec.deps().size();
                        int take = Math.floorMod(g, len) + 1;
                        for (int k = 0; k < take && k < len; k++) sum += read.applyAsInt(spec.deps().get(k));
                    }
                    sum &= 0xffff;
                    if (spec.write() >= 0) sigs.get(spec.write()).set(box.apply((sum + 1) & 7));
                    note.accept("C" + cid + "=" + sum);
                    return sum;
                }));
            }

            int[] runCounts = new int[sc.effects().size()];
            List<Runnable> disposers = new ArrayList<>();
            for (int id = 0; id < sc.effects().size(); id++) {
                EffSpec spec = sc.effects().get(id);
                final int eid = id;
                try {
                    Effect e = Signals.effectWithCleanup(() -> {
                        int sum = 0;
                        for (Ref d : spec.deps()) sum += read.applyAsInt(d);
                        sum &= 0xffff;
                        note.accept("E" + eid + "=" + sum);
                        int n = ++runCounts[eid];
                        if (spec.child() != null) {
                            Signals.effect(() -> {
                                int s2 = 0;
                                for (Ref d : spec.child()) s2 += read.applyAsInt(d);
                                note.accept("N" + eid + "=" + (s2 & 0xffff));
                            });
                        }
                        if (spec.write() >= 0) sigs.get(spec.write()).set(box.apply((sum + n) & 7));
                        if (spec.throwAt() >= 0 && n == spec.throwAt()) {
                            note.accept("T" + eid);
                            throw new IllegalStateException("eff");
                        }
                        return spec.cleanup() ? () -> note.accept("X" + eid) : null;
                    });
                    disposers.add(e::stop);
                } catch (BudgetExceeded be) {
                    throw be;
                } catch (RuntimeException ex) {
                    note.accept("!E" + eid);
                    disposers.add(() -> {});
                }
            }

            for (Op op : sc.ops()) {
                note.accept("|");
                try {
                    switch (op.t()) {
                        case "set" -> { note.accept("s" + op.i() + "=" + op.v()); sigs.get(op.i()).set(box.apply(op.v())); }
                        case "read" -> note.accept("r" + op.i() + "=>" + comps.get(op.i()).get());
                        case "batch" -> {
                            note.accept("b");
                            Signals.startBatch();
                            try {
                                for (int[] st : op.sets()) sigs.get(st[0]).set(box.apply(st[1]));
                            } finally { Signals.endBatch(); }
                        }
                        case "dispose" -> { note.accept("d" + op.i()); disposers.get(op.i()).run(); }
                        case "untrack" -> {
                            var prev = Signals.setActiveSub(null);
                            try { note.accept("u" + op.i() + "=>" + comps.get(op.i()).get()); }
                            finally { Signals.setActiveSub(prev); }
                        }
                        default -> throw new IllegalStateException(op.t());
                    }
                } catch (BudgetExceeded be) {
                    throw be;
                } catch (RuntimeException ex) {
                    note.accept("!op");
                }
            }
            note.accept("|final");
            for (int i = 0; i < comps.size(); i++) {
                try { note.accept("C" + i + ":" + comps.get(i).get()); }
                catch (BudgetExceeded be) { throw be; }
                catch (RuntimeException ex) { note.accept("C" + i + ":!"); }
            }
        } catch (BudgetExceeded be) {
            log.add("!BUDGET");
        } catch (RuntimeException | StackOverflowError e) {
            log.add("!THROW");
        } finally {
            Signals.setActiveSub(null);
        }
        return String.join(" ", log);
    }

    // ─────────────────────────────────────────────────────────────────
    // JSON out, Node in
    // ─────────────────────────────────────────────────────────────────

    private static String json(List<Scenario> scs) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < scs.size(); i++) {
            Scenario sc = scs.get(i);
            if (i > 0) b.append(',');
            b.append("{\"wrapped\":").append(sc.wrapped())
             .append(",\"signals\":").append(sc.signals());
            b.append(",\"computeds\":[");
            for (int c = 0; c < sc.computeds().size(); c++) {
                CompSpec s = sc.computeds().get(c);
                if (c > 0) b.append(',');
                b.append("{\"deps\":").append(refs(s.deps()))
                 .append(",\"mode\":").append(s.mode())
                 .append(",\"gate\":").append(s.gate())
                 .append(",\"write\":").append(s.write()).append('}');
            }
            b.append("],\"effects\":[");
            for (int e = 0; e < sc.effects().size(); e++) {
                EffSpec s = sc.effects().get(e);
                if (e > 0) b.append(',');
                b.append("{\"deps\":").append(refs(s.deps()))
                 .append(",\"cleanup\":").append(s.cleanup())
                 .append(",\"write\":").append(s.write())
                 .append(",\"throwAt\":").append(s.throwAt())
                 .append(",\"child\":");
                if (s.child() == null) b.append("null");
                else b.append("{\"deps\":").append(refs(s.child())).append('}');
                b.append('}');
            }
            b.append("],\"ops\":[");
            for (int o = 0; o < sc.ops().size(); o++) {
                Op op = sc.ops().get(o);
                if (o > 0) b.append(',');
                b.append("{\"t\":\"").append(op.t()).append("\",\"i\":").append(op.i())
                 .append(",\"v\":").append(op.v());
                if (op.sets() != null) {
                    b.append(",\"sets\":[");
                    for (int k = 0; k < op.sets().size(); k++) {
                        if (k > 0) b.append(',');
                        b.append('[').append(op.sets().get(k)[0]).append(',')
                         .append(op.sets().get(k)[1]).append(']');
                    }
                    b.append(']');
                }
                b.append('}');
            }
            b.append("]}");
        }
        return b.append(']').toString();
    }

    private static String refs(List<Ref> rs) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < rs.size(); i++) {
            if (i > 0) b.append(',');
            b.append('[').append(rs.get(i).kind()).append(',').append(rs.get(i).index()).append(']');
        }
        return b.append(']').toString();
    }

    /** Crude but sufficient: the driver emits a JSON array of plain strings. */
    private static List<String> parseStringArray(String s) {
        List<String> out = new ArrayList<>();
        int i = s.indexOf('[') + 1;
        while (i < s.length()) {
            while (i < s.length() && s.charAt(i) != '"') {
                if (s.charAt(i) == ']') return out;
                i++;
            }
            if (i >= s.length()) break;
            StringBuilder b = new StringBuilder();
            for (i++; i < s.length() && s.charAt(i) != '"'; i++) {
                char ch = s.charAt(i);
                if (ch == '\\') { i++; ch = s.charAt(i); }
                b.append(ch);
            }
            i++;
            out.add(b.toString());
        }
        return out;
    }

    @TestFactory
    Stream<DynamicTest> matchesUpstreamOnRandomGraphs() throws Exception {
        Path upstream = Path.of("src/test/resources/upstream");
        // Skipping is right on a laptop without node, and wrong in CI: 1000 tests
        // would vanish and the build would stay green. -Ddifferential.required=true
        // turns every skip here into a failure.
        boolean required = Boolean.getBoolean("differential.required");
        boolean haveUpstream = Files.exists(upstream.resolve("index.mjs"));
        boolean haveNode = nodeAvailable();
        if (required && !haveUpstream) {
            throw new IllegalStateException("differential.required=true but the vendored "
                + "upstream build is missing at " + upstream.toAbsolutePath());
        }
        if (required && !haveNode) {
            throw new IllegalStateException("differential.required=true but node is not on PATH");
        }
        Assumptions.assumeTrue(haveUpstream, "vendored upstream build missing");
        Assumptions.assumeTrue(haveNode, "node not on PATH");

        List<Scenario> scs = new ArrayList<>();
        for (long seed = 0; seed < SCENARIOS; seed++) scs.add(generate(seed));

        Path tmp = Files.createTempFile("scenarios", ".json");
        Files.writeString(tmp, json(scs));

        List<String> jsTraces;
        try {
            Process p = new ProcessBuilder("node", upstream.resolve("driver.mjs").toString(),
                                           tmp.toString())
                .redirectErrorStream(false)
                .start();
            String out = new String(p.getInputStream().readAllBytes());
            String err = new String(p.getErrorStream().readAllBytes());
            if (!p.waitFor(120, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IllegalStateException("node driver timed out");
            }
            if (p.exitValue() != 0) {
                throw new IllegalStateException("node driver failed: " + err);
            }
            jsTraces = parseStringArray(out);
        } finally {
            Files.deleteIfExists(tmp);
        }

        if (jsTraces.size() != scs.size()) {
            throw new IllegalStateException("expected " + scs.size() + " traces, got " + jsTraces.size());
        }

        return Stream.iterate(0, i -> i + 1).limit(scs.size()).map(i ->
            DynamicTest.dynamicTest("seed " + i, () -> {
                String expected = jsTraces.get(i);
                String actual   = runJava(scs.get(i));
                if (!expected.equals(actual)) {
                    throw new AssertionError(
                        "divergence from upstream at seed " + i
                        + "\n  upstream: " + expected
                        + "\n  port:     " + actual
                        + "\n  firstDiff at char " + firstDiff(expected, actual));
                }
            }));
    }

    private static int firstDiff(String a, String b) {
        int n = Math.min(a.length(), b.length());
        for (int i = 0; i < n; i++) if (a.charAt(i) != b.charAt(i)) return i;
        return n;
    }

    private static boolean nodeAvailable() {
        try {
            Process p = new ProcessBuilder("node", "--version").start();
            return p.waitFor(10, TimeUnit.SECONDS) && p.exitValue() == 0;
        } catch (IOException | InterruptedException e) {
            return false;
        }
    }
}
