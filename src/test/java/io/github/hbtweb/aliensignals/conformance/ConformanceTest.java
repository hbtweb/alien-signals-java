package io.github.hbtweb.aliensignals.conformance;

import io.github.hbtweb.aliensignals.Signals;
import org.junit.jupiter.api.DynamicContainer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.stream.Stream;

/**
 * Runs the transcribed conformance cases against this library, one JUnit test
 * per case so a failure names the upstream case that broke.
 */
class ConformanceTest {

    @TestFactory
    Stream<DynamicContainer> conformance() {
        return Sections.all().entrySet().stream().map(section ->
            DynamicContainer.dynamicContainer(
                section.getKey() + " (" + section.getValue().size() + "/"
                    + Sections.UPSTREAM_CASE_COUNTS.get(section.getKey()) + " transcribed)",
                section.getValue().entrySet().stream().map(entry ->
                    DynamicTest.dynamicTest(entry.getKey(), () -> {
                        Fw fw = new AlienFw();
                        try {
                            fw.run(() -> entry.getValue().accept(fw));
                        } catch (Fw.SkipTest skip) {
                            org.junit.jupiter.api.Assumptions.abort(skip.getMessage());
                        } finally {
                            // A failed case can leave the shared graph mid-tracking;
                            // the next case must not inherit it.
                            Signals.setActiveSub(null);
                        }
                    }))
                    .map(t -> (org.junit.jupiter.api.DynamicNode) t)
                    .toList()
                    .stream()));
    }

    /** Reports transcription coverage so a green run is not read as full conformance. */
    @TestFactory
    Stream<DynamicTest> coverage() {
        int done = Sections.all().values().stream().mapToInt(java.util.Map::size).sum();
        int total = Sections.UPSTREAM_CASE_COUNTS.values().stream().mapToInt(Integer::intValue).sum();
        List<String> missing = Sections.UPSTREAM_CASE_COUNTS.keySet().stream()
            .filter(s -> !Sections.all().containsKey(s)).sorted().toList();
        return Stream.of(DynamicTest.dynamicTest(
            "transcribed " + done + " of " + total + " upstream cases; sections not yet ported: " + missing,
            () -> {}));
    }
}
