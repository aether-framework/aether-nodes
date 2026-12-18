/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Performs deterministic greedy matching over resolved and indexed actual diagnostics.
 *
 * <p>Each actual is resolved once and then indexed by severity, unit/start-line and unit/start-offset. Exact-location
 * expectations scan only their bucket; unrestricted expectations scan their severity pool. Maps are lookup-only and
 * never determine report order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DiagnosticMatcher {

    /**
     * Prevents helper instantiation.
     */
    private DiagnosticMatcher() {
    }

    /**
     * Matches expectations in declaration order against actuals in stable source order.
     *
     * @param expectations normalized top-level expectations
     * @param diagnostics actual diagnostics in collection order
     * @param sources source-map lineage owning their spans
     * @param exhaustive severities whose unmatched actuals are failures
     * @return missing and unexpected views without re-running a match
     * @throws NullPointerException if an argument, expectation or severity is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    static Result match(@NotNull final List<ExpectedDiagnostic> expectations,
            @NotNull final DiagnosticList diagnostics,
            @NotNull final SourceMap sources,
            @NotNull final EnumSet<Severity> exhaustive) {
        final List<ExpectedDiagnostic> copiedExpectations = List.copyOf(
                Objects.requireNonNull(expectations, "expectations"));
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(exhaustive, "exhaustive");

        final List<ActualDiagnostic> actuals = new ArrayList<>(diagnostics.size());
        for (int index = 0; index < diagnostics.size(); index++) {
            actuals.add(ActualDiagnostic.resolve(index, diagnostics.get(index), sources));
        }
        actuals.sort(ActualDiagnostic.ORDER);

        final EnumMap<Severity, List<ActualDiagnostic>> severityPools = new EnumMap<>(Severity.class);
        final Map<LineKey, List<ActualDiagnostic>> lineBuckets = new HashMap<>();
        final Map<OffsetKey, List<ActualDiagnostic>> offsetBuckets = new HashMap<>();
        for (final ActualDiagnostic actual : actuals) {
            severityPools.computeIfAbsent(actual.diagnostic().severity(), ignored -> new ArrayList<>()).add(actual);
            final ActualDiagnostic.Location location = actual.location();
            if (location.placement() == ActualDiagnostic.Placement.LOCATED) {
                lineBuckets.computeIfAbsent(new LineKey(actual.diagnostic().severity(),
                                location.display().unit(), location.startLine()), ignored -> new ArrayList<>())
                        .add(actual);
                offsetBuckets.computeIfAbsent(new OffsetKey(actual.diagnostic().severity(),
                                location.display().unit(), location.display().start()), ignored -> new ArrayList<>())
                        .add(actual);
            }
        }

        final boolean[] matchedActual = new boolean[diagnostics.size()];
        final List<ExpectedDiagnostic> missing = new ArrayList<>();
        for (final ExpectedDiagnostic expected : copiedExpectations) {
            final ActualDiagnostic matched = findFirst(
                    expected, severityPools, lineBuckets, offsetBuckets, matchedActual);
            if (matched == null) {
                missing.add(expected);
            } else {
                matchedActual[matched.index()] = true;
            }
        }

        final List<ActualDiagnostic> unexpected = new ArrayList<>();
        for (final ActualDiagnostic actual : actuals) {
            if (!matchedActual[actual.index()] && exhaustive.contains(actual.diagnostic().severity())) {
                unexpected.add(actual);
            }
        }
        return new Result(missing, unexpected, actuals);
    }

    /**
     * Selects the first matching unmatched actual from the narrowest available index.
     *
     * @param expected current expectation
     * @param severityPools actuals grouped by severity
     * @param lineBuckets located actuals grouped by severity, unit and line
     * @param offsetBuckets located actuals grouped by severity, unit and start offset
     * @param matchedActual flags indexed by original collection position
     * @return first matching actual, or {@code null}
     */
    @Nullable
    private static ActualDiagnostic findFirst(@NotNull final ExpectedDiagnostic expected,
            @NotNull final EnumMap<Severity, List<ActualDiagnostic>> severityPools,
            @NotNull final Map<LineKey, List<ActualDiagnostic>> lineBuckets,
            @NotNull final Map<OffsetKey, List<ActualDiagnostic>> offsetBuckets,
            @NotNull final boolean[] matchedActual) {
        if (expected.location() instanceof LocationRule.AnyLocation) {
            return firstIn(severityPools.getOrDefault(expected.severity(), List.of()), expected, matchedActual, null);
        }
        ActualDiagnostic best = null;
        if (expected.location() instanceof final LocationRule.OnLine line) {
            for (final SourceId unit : line.units()) {
                best = firstIn(lineBuckets.getOrDefault(new LineKey(expected.severity(), unit, line.line()), List.of()),
                        expected, matchedActual, best);
            }
        } else if (expected.location() instanceof final LocationRule.AtLine line) {
            for (final SourceId unit : line.units()) {
                best = firstIn(lineBuckets.getOrDefault(new LineKey(expected.severity(), unit, line.line()), List.of()),
                        expected, matchedActual, best);
            }
        } else if (expected.location() instanceof final LocationRule.AtOffsets offsets) {
            for (final SourceId unit : offsets.units()) {
                best = firstIn(offsetBuckets.getOrDefault(
                                new OffsetKey(expected.severity(), unit, offsets.start()), List.of()),
                        expected, matchedActual, best);
            }
        }
        return best;
    }

    /**
     * Scans one stable bucket and retains the earliest candidate across all scanned buckets.
     *
     * @param candidates source-ordered bucket
     * @param expected current expectation
     * @param matchedActual original-index match flags
     * @param current earliest match from another bucket, or {@code null}
     * @return earliest matching actual across both inputs, or {@code null}
     */
    @Nullable
    private static ActualDiagnostic firstIn(@NotNull final List<ActualDiagnostic> candidates,
            @NotNull final ExpectedDiagnostic expected,
            @NotNull final boolean[] matchedActual,
            @Nullable final ActualDiagnostic current) {
        ActualDiagnostic best = current;
        for (final ActualDiagnostic candidate : candidates) {
            if (!matchedActual[candidate.index()] && matches(expected, candidate)
                    && (best == null || ActualDiagnostic.ORDER.compare(candidate, best) < 0)) {
                best = candidate;
            }
        }
        return best;
    }

    /**
     * Tests severity, optional code, message, location and conditional child constraints.
     *
     * @param expected expected diagnostic
     * @param actual resolved actual diagnostic
     * @return whether every enabled condition matches
     */
    private static boolean matches(@NotNull final ExpectedDiagnostic expected,
                                   @NotNull final ActualDiagnostic actual) {
        final Diagnostic diagnostic = actual.diagnostic();
        if (diagnostic.severity() != expected.severity()
                || (expected.code() != null
                && (diagnostic.code() == null || !diagnostic.code().id().equals(expected.code())))
                || !diagnostic.message().toPlainString().contains(expected.substring())
                || !expected.location().matches(actual.location())) {
            return false;
        }
        if (expected.children().isEmpty()) {
            return true;
        }
        if (expected.children().size() != actual.notes().size()) {
            return false;
        }
        for (int index = 0; index < expected.children().size(); index++) {
            final ExpectedDiagnostic child = expected.children().get(index);
            final ActualDiagnostic.ActualNote note = actual.notes().get(index);
            if (!note.message().contains(child.substring()) || !child.location().matches(note.location())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Keys a source-line bucket without relying on map iteration.
     *
     * @param severity effective severity
     * @param unit display unit
     * @param line one-based start line
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LineKey(@NotNull Severity severity, @NotNull SourceId unit, int line) {

        /**
         * Validates key fields.
         *
         * @throws NullPointerException if a reference component is {@code null}
         * @throws IllegalArgumentException if {@code line} is less than one
         */
        @SuppressWarnings("RequireJavadocComplete")
        private LineKey {
            Objects.requireNonNull(severity, "severity");
            Objects.requireNonNull(unit, "unit");
            if (line < 1) {
                throw new IllegalArgumentException("line must be at least 1: " + line);
            }
        }
    }

    /**
     * Keys a raw-offset bucket without relying on map iteration.
     *
     * @param severity effective severity
     * @param unit display unit
     * @param start non-negative start offset
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record OffsetKey(@NotNull Severity severity, @NotNull SourceId unit, int start) {

        /**
         * Validates key fields.
         *
         * @throws NullPointerException if a reference component is {@code null}
         * @throws IllegalArgumentException if {@code start} is negative
         */
        @SuppressWarnings("RequireJavadocComplete")
        private OffsetKey {
            Objects.requireNonNull(severity, "severity");
            Objects.requireNonNull(unit, "unit");
            if (start < 0) {
                throw new IllegalArgumentException("start must not be negative: " + start);
            }
        }
    }

    /**
     * Carries one completed match without exposing mutable flags.
     *
     * @param missing unmatched expectations in declaration order
     * @param unexpected unmatched exhaustive actuals in source order
     * @param actuals every resolved actual in source order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Result(@NotNull List<ExpectedDiagnostic> missing,
                  @NotNull List<ActualDiagnostic> unexpected,
                  @NotNull List<ActualDiagnostic> actuals) {

        /**
         * Freezes result lists.
         *
         * @throws NullPointerException if a list or element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Result {
            missing = List.copyOf(Objects.requireNonNull(missing, "missing"));
            unexpected = List.copyOf(Objects.requireNonNull(unexpected, "unexpected"));
            actuals = List.copyOf(Objects.requireNonNull(actuals, "actuals"));
        }

        /**
         * Reports whether every expectation and exhaustive actual matched.
         *
         * @return {@code true} when both mismatch lists are empty
         */
        @Contract(pure = true)
        boolean matches() {
            return this.missing.isEmpty() && this.unexpected.isEmpty();
        }
    }
}
