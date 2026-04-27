package io.github.hbtweb.aliensignals.conformance;

import java.util.List;
import java.util.Objects;

/**
 * The assertions the suite uses. {@code toBe} is upstream's {@code Object.is},
 * which for the numbers and strings these cases carry is value comparison —
 * so {@link Objects#equals} is its Java reading, not {@code ==}.
 */
final class Expect {

    private Expect() {}

    static void toBe(Object actual, Object expected) {
        if (!Objects.equals(actual, expected)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }

    static void toBeGreaterThan(int actual, int expected) {
        if (!(actual > expected)) {
            throw new AssertionError("expected " + actual + " > " + expected);
        }
    }

    static void toBeLessThan(int actual, int expected) {
        if (!(actual < expected)) {
            throw new AssertionError("expected " + actual + " < " + expected);
        }
    }

    static void toBeGreaterThanOrEqual(int actual, int expected) {
        if (!(actual >= expected)) {
            throw new AssertionError("expected " + actual + " >= " + expected);
        }
    }

    static void toBeLessThanOrEqual(int actual, int expected) {
        if (!(actual <= expected)) {
            throw new AssertionError("expected " + actual + " <= " + expected);
        }
    }

    static void toThrow(Runnable body, String messageFragment) {
        boolean threw = false;
        try {
            body.run();
        } catch (RuntimeException | StackOverflowError e) {
            threw = true;
            String m = String.valueOf(e.getMessage());
            if (messageFragment != null && !m.contains(messageFragment)) {
                throw new AssertionError("expected error containing \"" + messageFragment
                                         + "\" but got \"" + m + "\"");
            }
        }
        if (!threw) throw new AssertionError("expected body to throw but it did not");
    }

    static void toContain(List<?> actual, Object expected) {
        if (!actual.contains(expected)) {
            throw new AssertionError("expected " + actual + " to contain " + expected);
        }
    }

    static void toHaveLength(List<?> actual, int n) {
        if (actual.size() != n) {
            throw new AssertionError("expected length " + n + " but got " + actual.size()
                                     + " in " + actual);
        }
    }
}
