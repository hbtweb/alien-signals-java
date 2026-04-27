package io.github.hbtweb.aliensignals.bench;

import org.openjdk.jmh.annotations.*;

import java.util.concurrent.TimeUnit;

/**
 * JMH benchmarks for the reactive core. Single-threaded by construction: the
 * library shares one graph, one activeSub and one flush queue, so a
 * multi-threaded harness would measure a race, not a cost.
 *
 * <p>{@code impl} selects between the current implementation and {@code ref},
 * a verbatim copy of the tree before the optimisation pass. Both are measured
 * inside one JMH run rather than across two, because this machine is shared:
 * background load drifts over tens of minutes, which is long enough to swamp a
 * few percent when the two sides are measured half an hour apart, and short
 * enough to cancel when they are measured a minute apart. The two are also
 * separately class-loaded, so neither profile-pollutes the other.
 *
 * <p>Each benchmark drives one iteration of a fixed graph shape and returns the
 * result, so nothing folds away. The counter {@code i} is state, not a
 * parameter, so successive writes carry distinct values and never hit the
 * equality short-circuit. Graph values are masked into the Integer cache: the
 * harness must not allocate, or its boxing swamps the library's own footprint.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
@Warmup(iterations = 4, time = 1)
@Measurement(iterations = 6, time = 1)
@Fork(value = 3, jvmArgs = {"-Xms2g", "-Xmx2g", "-XX:+AlwaysPreTouch"})
public class SignalsBench {

    @Param({"opt", "ref"})
    public String impl;

    private int i;

    private Driver bareSignal;
    private Driver deepChain;
    private Driver diamond;
    private Driver broadEffects;
    private Driver mux;
    private Driver avoidable;
    private Driver repeatedObservers;
    private Driver cellx;
    private Driver batchedEffect;
    private Driver effectChurn;
    private Driver dynamicDeps;

    @Setup(Level.Trial)
    public void setup() {
        boolean opt = impl.equals("opt");
        bareSignal        = opt ? Shapes.bareSignal()           : RefShapes.bareSignal();
        deepChain         = opt ? Shapes.deepChain(100)         : RefShapes.deepChain(100);
        diamond           = opt ? Shapes.diamond(50)            : RefShapes.diamond(50);
        broadEffects      = opt ? Shapes.broadEffects(50)       : RefShapes.broadEffects(50);
        mux               = opt ? Shapes.mux(50)                : RefShapes.mux(50);
        avoidable         = opt ? Shapes.avoidable(20)          : RefShapes.avoidable(20);
        repeatedObservers = opt ? Shapes.repeatedObservers(50)  : RefShapes.repeatedObservers(50);
        cellx             = opt ? Shapes.cellx(50)              : RefShapes.cellx(50);
        batchedEffect     = opt ? Shapes.batchedEffect(20)      : RefShapes.batchedEffect(20);
        effectChurn       = opt ? Shapes.effectChurn(20)        : RefShapes.effectChurn(20);
        dynamicDeps       = opt ? Shapes.dynamicDeps(20)        : RefShapes.dynamicDeps(20);
    }

    @Benchmark public int bareSignal()        { return bareSignal.run(++i); }
    @Benchmark public int deepChain()         { return deepChain.run(++i); }
    @Benchmark public int diamond()           { return diamond.run(++i); }
    @Benchmark public int broadEffects()      { return broadEffects.run(++i); }
    @Benchmark public int mux()               { return mux.run(++i); }
    @Benchmark public int avoidable()         { return avoidable.run(++i); }
    @Benchmark public int repeatedObservers() { return repeatedObservers.run(++i); }
    @Benchmark public int cellx()             { return cellx.run(++i); }
    @Benchmark public int batchedEffect()     { return batchedEffect.run(++i); }
    @Benchmark public int effectChurn()       { return effectChurn.run(++i); }
    @Benchmark public int dynamicDeps()       { return dynamicDeps.run(++i); }
}
