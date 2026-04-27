package io.github.hbtweb.aliensignals.bench;

/**
 * Guards the one invariant the paired benchmark depends on: RefShapes must be
 * Shapes with nothing but the package and class name changed.
 *
 * <p>This is not hypothetical. A boxing fix was once applied to Shapes and not
 * to RefShapes, so one arm allocated an Integer per operation and the other did
 * not — and the resulting "16 B/op improvement" was entirely the harness.
 *
 * <p>Run via {@code java io.github.hbtweb.aliensignals.bench.HarnessSymmetryTest <srcdir>};
 * exits non-zero on drift. Kept as a main rather than a JUnit test because the
 * bench module carries no test framework.
 */
public final class HarnessSymmetryTest {

    public static void main(String[] args) throws Exception {
        java.nio.file.Path dir = java.nio.file.Path.of(
            args.length > 0 ? args[0] : "src/main/java/io.github.hbtweb.aliensignals/bench");
        String shapes = java.nio.file.Files.readString(dir.resolve("Shapes.java"));
        String ref    = java.nio.file.Files.readString(dir.resolve("RefShapes.java"));

        String normalised = ref
            .replace("import io.github.hbtweb.aliensignals.ref.*;", "import io.github.hbtweb.aliensignals.*;")
            .replace("class RefShapes", "class Shapes")
            .replace("RefShapes()", "Shapes()");

        if (!normalised.equals(shapes)) {
            System.err.println("RefShapes has drifted from Shapes; the benchmark arms "
                               + "are no longer comparable. Regenerate RefShapes.");
            System.exit(1);
        }
        System.out.println("benchmark arms identical");
    }
}
