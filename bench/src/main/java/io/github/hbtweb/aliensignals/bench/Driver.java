package io.github.hbtweb.aliensignals.bench;

/**
 * One unit of reactive work. Implemented by closures over a prebuilt graph, so
 * the timed call performs the writes and reads and nothing else.
 *
 * <p>Top-level rather than nested in {@link Shapes} because {@code RefShapes}
 * returns it too: the comparison is only worth anything if both sides are
 * driven through an identical call shape.
 */
public interface Driver { int run(int i); }
