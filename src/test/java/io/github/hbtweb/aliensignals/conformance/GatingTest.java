package io.github.hbtweb.aliensignals.conformance;

import io.github.hbtweb.aliensignals.Signal;
import io.github.hbtweb.aliensignals.Signals;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The change-detection gate, enumerated per value kind.
 *
 * <p>This exists because {@link DifferentialTest} structurally cannot see this
 * difference. Every value it generates is a small {@code int} — a primitive in
 * JS, an {@code Integer} under {@code Objects.equals} in Java — and on that
 * domain the two gates provably coincide. Its "1000 scenarios match upstream"
 * result is true and scoped; the scope is exactly this table.
 *
 * <p>The upstream column is measured, not assumed: the same probes were run
 * against the vendored {@code alien-signals@3.2.1} ESM build under Node.
 *
 * <pre>
 *   value kind                     upstream (!==)   this port (Objects.equals)
 *   number / boolean               skips            skips        AGREE
 *   string                         skips            skips        AGREE
 *   class without equals override  RE-RUNS          RE-RUNS      AGREE
 *   collection / map / record      RE-RUNS          skips        DIVERGE
 * </pre>
 *
 * <p>JS is not a pure reference gate and Java is not a pure value gate. JS
 * gates by value on its primitives and by identity on its objects; Java gates
 * by whatever {@code equals} the type defines. They agree at both ends and
 * disagree in the middle — on aggregates, which is every Clojure persistent
 * value and every Java record.
 */
class GatingTest {

    private enum Gate { RERUNS, SKIPS }

    private static <T> Gate gateOnEqualButNotIdentical(Supplier<T> mk) {
        return gateOnEqualButNotIdentical(mk, null);
    }

    private static <T> Gate gateOnEqualButNotIdentical(
            Supplier<T> mk, BiPredicate<? super T, ? super T> eq) {
        Signal<T> a = Signals.signal(mk.get(), eq);
        int[] runs = {0};
        Signals.effect(() -> { a.get(); runs[0]++; });
        int before = runs[0];
        a.set(mk.get());
        return runs[0] > before ? Gate.RERUNS : Gate.SKIPS;
    }

    private static <T> Gate gateOnIdentical(Supplier<T> mk) {
        Signal<T> a = Signals.signal(mk.get());
        int[] runs = {0};
        Signals.effect(() -> { a.get(); runs[0]++; });
        int before = runs[0];
        a.set(a.get());
        return runs[0] > before ? Gate.RERUNS : Gate.SKIPS;
    }

    private record Row(String kind, Supplier<?> mk, Gate equalNotIdentical, Gate upstream) {}

    private static final List<Row> TABLE = List.of(
        // agree: JS primitives compare by value, so does Objects.equals
        new Row("Integer 1000 (outside cache)", () -> 1000,                    Gate.SKIPS,  Gate.SKIPS),
        new Row("Boolean",                      () -> Boolean.valueOf(true),   Gate.SKIPS,  Gate.SKIPS),
        new Row("new String(\"abc\")",          () -> new String("abc"),       Gate.SKIPS,  Gate.SKIPS),
        // agree: no equals override, so Object.equals IS identity, as JS objects are
        new Row("new Object()",                 Object::new,                   Gate.RERUNS, Gate.RERUNS),
        // DIVERGE: value-based equals where JS sees an object
        new Row("List.of(1,2,3)",               () -> List.of(1, 2, 3),        Gate.SKIPS,  Gate.RERUNS),
        new Row("new ArrayList<>(1,2,3)",       () -> new ArrayList<>(List.of(1, 2, 3)),
                                                                               Gate.SKIPS,  Gate.RERUNS),
        new Row("Map.of(\"x\",1)",              () -> Map.of("x", 1),          Gate.SKIPS,  Gate.RERUNS));

    @TestFactory
    Stream<DynamicTest> gatePerValueKind() {
        return TABLE.stream().map(row -> DynamicTest.dynamicTest(
            row.kind() + " -> " + row.equalNotIdentical()
                + (row.equalNotIdentical() != row.upstream()
                   ? "  [DIVERGES from upstream " + row.upstream() + "]" : ""),
            () -> {
                Gate actual = gateOnEqualButNotIdentical(row.mk());
                if (actual != row.equalNotIdentical()) {
                    throw new AssertionError(
                        "gate changed for " + row.kind() + ": expected " + row.equalNotIdentical()
                        + " but got " + actual);
                }
            }));
    }

    /** Writing back the identical reference must never propagate, for any kind. */
    /**
     * The escape hatch, checked rather than asserted to exist.
     *
     * <p>{@link Signals#UPSTREAM} must reproduce upstream's measured answer on
     * EVERY row — that is the whole claim it makes. A bare identity predicate
     * closes the aggregate row but breaks the primitive rows, which is why it
     * is demonstrated here rather than shipped as a named constant.
     */
    @TestFactory
    Stream<DynamicTest> upstreamPredicateReproducesUpstreamOnEveryRow() {
        return TABLE.stream().map(row -> DynamicTest.dynamicTest(
            "UPSTREAM gate matches upstream: " + row.kind(),
            () -> {
                @SuppressWarnings("unchecked")
                Supplier<Object> mk = (Supplier<Object>) row.mk();
                Gate actual = gateOnEqualButNotIdentical(mk, Signals.UPSTREAM);
                if (actual != row.upstream()) {
                    throw new AssertionError(
                        "UPSTREAM predicate gave " + actual + " for " + row.kind()
                        + " but upstream measured " + row.upstream());
                }
            }));
    }

    @TestFactory
    Stream<DynamicTest> bareIdentityClosesAggregatesButNotPrimitives() {
        return TABLE.stream()
            .filter(row -> row.equalNotIdentical() != row.upstream())   // the divergent rows
            .map(row -> DynamicTest.dynamicTest(
                "bare identity closes divergence: " + row.kind(),
                () -> {
                    @SuppressWarnings("unchecked")
                    Supplier<Object> mk = (Supplier<Object>) row.mk();
                    Gate actual = gateOnEqualButNotIdentical(mk, (a, b) -> a == b);
                    if (actual != row.upstream()) {
                        throw new AssertionError(
                            "bare identity gave " + actual + " for " + row.kind()
                            + ", expected upstream's " + row.upstream());
                    }
                }));
    }

    @TestFactory
    Stream<DynamicTest> identicalWriteNeverPropagates() {
        return TABLE.stream().map(row -> DynamicTest.dynamicTest(
            "identical write skips: " + row.kind(),
            () -> {
                Gate actual = gateOnIdentical(row.mk());
                if (actual != Gate.SKIPS) {
                    throw new AssertionError("identical write propagated for " + row.kind());
                }
            }));
    }
}
