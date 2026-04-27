package io.github.hbtweb.aliensignals.bench;

/**
 * Fixed-work driver for measuring instructions retired per operation.
 *
 * <p>Exists because wall-clock is not usable on a shared machine. JMH's
 * confidence interval assumes iterations are i.i.d. samples of a stationary
 * process; a neighbour taking bursts of CPU makes them autocorrelated, so the
 * interval comes out far too narrow. Three disjoint-CI results reversed sign on
 * replication before this was built — one of them by 28 percentage points.
 *
 * <p>{@code instructions:u} counts only this process's own retired work, so a
 * neighbour stealing cycles does not touch it. Run at two different N and take
 * the SLOPE, which cancels JVM startup, class loading and JIT and leaves the
 * per-operation cost:
 *
 * <pre>
 *   instr/op = (instructions(N2) - instructions(N1)) / (N2 - N1)
 * </pre>
 *
 * <p>{@code instr-slope.sh} drives both arms. Known floor on HBT-LAP-04:
 * roughly ±200 instructions/op run to run, so an effect smaller than that is
 * not resolvable — a measured delta of ~100 means "at or below the floor",
 * not "measured as 100".
 */
public final class InstrSlope {

    private InstrSlope() {}

    private static Driver shape(String impl, String name) {
        boolean opt = impl.equals("opt");
        return switch (name) {
            case "bareSignal"        -> opt ? Shapes.bareSignal()          : RefShapes.bareSignal();
            case "deepChain"         -> opt ? Shapes.deepChain(100)        : RefShapes.deepChain(100);
            case "diamond"           -> opt ? Shapes.diamond(50)           : RefShapes.diamond(50);
            case "broadEffects"      -> opt ? Shapes.broadEffects(50)      : RefShapes.broadEffects(50);
            case "mux"               -> opt ? Shapes.mux(50)               : RefShapes.mux(50);
            case "avoidable"         -> opt ? Shapes.avoidable(20)         : RefShapes.avoidable(20);
            case "repeatedObservers" -> opt ? Shapes.repeatedObservers(50) : RefShapes.repeatedObservers(50);
            case "cellx"             -> opt ? Shapes.cellx(50)             : RefShapes.cellx(50);
            case "batchedEffect"     -> opt ? Shapes.batchedEffect(20)     : RefShapes.batchedEffect(20);
            case "effectChurn"       -> opt ? Shapes.effectChurn(20)       : RefShapes.effectChurn(20);
            case "dynamicDeps"       -> opt ? Shapes.dynamicDeps(20)       : RefShapes.dynamicDeps(20);
            default -> throw new IllegalArgumentException("unknown shape: " + name);
        };
    }

    public static void main(String[] args) {
        if (args.length != 3) {
            System.err.println("usage: InstrSlope <opt|ref> <shape> <iterations>");
            System.exit(2);
        }
        Driver d = shape(args[0], args[1]);
        int n = Integer.parseInt(args[2]);

        int sink = 0;
        for (int i = 0; i < 200_000; i++) sink += d.run(i);   // warm to C2

        for (int i = 0; i < n; i++) sink += d.run(i);

        // consumed so nothing above can be eliminated
        System.err.println(args[0] + " " + args[1] + " sink=" + sink);
    }
}
