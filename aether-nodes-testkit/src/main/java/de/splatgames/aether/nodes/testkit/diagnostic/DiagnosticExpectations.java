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

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineColumn;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.testkit.fixture.Fixture;
import de.splatgames.aether.nodes.testkit.fixture.FixtureAnnotation;
import de.splatgames.aether.nodes.testkit.fixture.FixtureFile;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;

/**
 * Parses rustc-style diagnostic annotations and asserts them against an immutable diagnostic list.
 *
 * <p>Annotation lines are removed exactly, including their own line terminator. Relative markers point at the nearest
 * preceding non-annotation line. Lines and columns in parsed expectations are one-based; columns count code points and
 * tabs count as one. Matching resolves every actual anchor once, sorts by source location, then greedily gives each
 * expectation the first still-unmatched candidate. Errors, bugs and warnings are always exhaustive. Info and hint
 * diagnostics become exhaustive only when a top-level expectation of that severity is present.
 *
 * <h2>Annotated text</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=diagnosticExpectations :
 * final DiagnosticExpectations expected = DiagnosticExpectations.parse("""
 *         port = eighty
 *                ^^^^^^ error: expected an integer
 *         """);
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("/main", expected.strippedText()));
 * final Diagnostic diagnostic = Diagnostic.error(unit.span(7, 13), "expected an integer");
 * expected.assertMatches(DiagnosticList.of(List.of(diagnostic)), sources, unit.id());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Fixture matching</h2>
 * Fixture annotations use their resolved UTF-16 ranges. A single caret accepts either its one-code-unit range or an
 * empty anchor at its start; parsed {@code ^} annotations remain exact because parsed text has {@code |} for empties.
 * Every live source unit whose name equals a fixture path belongs to that file.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=fixtureExpectations :
 * final Fixture fixture = Fixture.parse("""
 *         value
 *           ^ error: invalid value
 *         """);
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("/main", fixture.single().text()));
 * final Diagnostic diagnostic = Diagnostic.error(unit.span(2, 3), "invalid value");
 * DiagnosticExpectations.assertMatches(
 *         fixture, sources, DiagnosticList.of(List.of(diagnostic)));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Performance and thread safety</h2>
 * Parsing is linear in at most {@value #MAX_TEXT_LENGTH} UTF-16 units. Matching resolves each actual once, performs
 * one sort and scans per-line or per-offset buckets; unrestricted {@code ~?} expectations may each scan one severity
 * pool. Instances and their returned lists are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticExpectation
 * @see Fixture
 */
public final class DiagnosticExpectations {

    /**
     * Maximum accepted annotated-text length in UTF-16 code units.
     */
    public static final int MAX_TEXT_LENGTH = 16_777_216;

    /**
     * Maximum number of parsed expectations, including note and help children.
     */
    public static final int MAX_EXPECTATIONS = 10_000;

    /**
     * Maximum entries emitted in each mismatch section.
     */
    public static final int MAX_REPORTED_ENTRIES = 50;

    /**
     * Maximum actual diagnostics rendered in a mismatch appendix.
     */
    public static final int MAX_REPORTED_DIAGNOSTICS = 200;

    /**
     * Source text after annotation-line removal.
     */
    @NotNull
    private final String strippedText;

    /**
     * Literal prefix required before each parsed marker.
     */
    @NotNull
    private final String prefix;

    /**
     * Top-level parsed expectations in declaration order.
     */
    @NotNull
    private final List<DiagnosticExpectation> expectations;

    /**
     * Freezes one successful parse result.
     *
     * @param strippedText stripped source text
     * @param prefix literal annotation prefix
     * @param expectations top-level expectations
     * @throws NullPointerException if an argument or expectation is {@code null}
     */
    private DiagnosticExpectations(@NotNull final String strippedText, @NotNull final String prefix,
                                   @NotNull final List<DiagnosticExpectation> expectations) {
        this.strippedText = Objects.requireNonNull(strippedText, "strippedText");
        this.prefix = Objects.requireNonNull(prefix, "prefix");
        this.expectations = List.copyOf(Objects.requireNonNull(expectations, "expectations"));
    }

    /**
     * Parses annotated text using no marker prefix.
     *
     * @param annotatedText source and annotation lines
     * @return immutable parsed expectations and stripped source
     * @throws NullPointerException if {@code annotatedText} is {@code null}
     * @throws IllegalArgumentException if the text is too large or an annotation is malformed
     * @throws IllegalStateException if more than {@value #MAX_EXPECTATIONS} expectations occur
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static DiagnosticExpectations parse(@NotNull final String annotatedText) {
        return parse(annotatedText, "");
    }

    /**
     * Parses annotated text whose markers must follow a literal prefix.
     *
     * <p>Leading spaces and tabs may precede the prefix. Prefix characters count toward caret and bar columns. A source
     * line that resembles an annotation remains source text unless it contains the requested prefix. Once the marker
     * and severity identify an annotation, a message is present only after a colon; a colonless trailing tail gives an
     * empty message substring.
     *
     * @param annotatedText source and annotation lines
     * @param prefix literal text before each marker, possibly empty
     * @return immutable parsed expectations and stripped source
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the text is too large, the prefix contains a line terminator or an
     *         annotation is malformed
     * @throws IllegalStateException if more than {@value #MAX_EXPECTATIONS} expectations occur
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public static DiagnosticExpectations parse(@NotNull final String annotatedText,
                                               @NotNull final String prefix) {
        final ExpectationParser.Result parsed = ExpectationParser.parse(annotatedText, prefix);
        return new DiagnosticExpectations(parsed.strippedText(), prefix, parsed.expectations());
    }

    /**
     * Returns source text with each recognized annotation line and its terminator removed.
     *
     * @return exact remaining text, possibly empty and possibly without a final terminator
     */
    @NotNull
    @Contract(pure = true)
    public String strippedText() {
        return this.strippedText;
    }

    /**
     * Returns the literal prefix required before markers during parsing.
     *
     * @return configured prefix, possibly empty
     */
    @NotNull
    @Contract(pure = true)
    public String prefix() {
        return this.prefix;
    }

    /**
     * Returns top-level expectations in declaration order.
     *
     * @return immutable expectation list; note and help expectations occur in their parent's child list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<DiagnosticExpectation> expectations() {
        return this.expectations;
    }

    /**
     * Asserts parsed expectations against diagnostics for one materialized unit.
     *
     * <p>Anchor positions are resolved through provenance. Exact markers require the display span to belong to
     * {@code unit}; {@code ~?} also accepts other units, absent anchors and invalid out-of-range spans. A parsed
     * expectation with children requires the actual diagnostic to have exactly those model notes in order. Without
     * children, model notes are unconstrained.
     *
     * @param actual actual diagnostics in collection order
     * @param sources source-map lineage owning their spans
     * @param unit source unit whose text is {@link #strippedText()}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code unit} is unknown, unmaterialized or has a different text length
     * @throws AssertionError if any expectation is missing or exhaustive diagnostic is unexpected
     */
    public void assertMatches(@NotNull final DiagnosticList actual, @NotNull final SourceMap sources,
                              @NotNull final SourceId unit) {
        Objects.requireNonNull(actual, "actual");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(unit, "unit");
        final SourceUnit source = sources.findUnit(unit);
        if (source == null) {
            throw new IllegalArgumentException("unknown source unit " + unit);
        }
        if (!source.isMaterialized()) {
            throw new IllegalArgumentException("source unit " + source.name() + " is not materialized");
        }
        if (source.length() != this.strippedText.length()) {
            throw new IllegalArgumentException("source unit text length " + source.length()
                    + " differs from stripped text length " + this.strippedText.length());
        }
        final List<ExpectedDiagnostic> normalized = new ArrayList<>(this.expectations.size());
        for (final DiagnosticExpectation expectation : this.expectations) {
            normalized.add(ExpectedDiagnostic.fromParsed(expectation, List.of(unit), source.name()));
        }
        assertMatched(normalized, actual, sources, source.name());
    }

    /**
     * Asserts all severity annotations in a fixture against one global diagnostic pool.
     *
     * <p>Files and annotations retain fixture order. Feature annotations are ignored and do not interrupt attachment
     * of a following note or help annotation. A file owns every live unit with the same name, so repeated inclusions
     * remain matchable.
     *
     * @param fixture parsed single- or multi-file fixture
     * @param sources source-map lineage owning actual spans
     * @param actual actual diagnostics in collection order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a matching source unit is unmaterialized or has a different text length
     * @throws AssertionError if a severity-bearing fixture file has no matching source unit, a note or help has no
     *         preceding diagnostic annotation, or matching fails
     */
    public static void assertMatches(@NotNull final Fixture fixture, @NotNull final SourceMap sources,
                                     @NotNull final DiagnosticList actual) {
        Objects.requireNonNull(fixture, "fixture");
        assertFixtureFiles(fixture.files(), sources, actual);
    }

    /**
     * Asserts one fixture file's severity annotations against a global diagnostic pool.
     *
     * @param file parsed fixture file
     * @param sources source-map lineage owning actual spans
     * @param actual actual diagnostics in collection order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a matching source unit is unmaterialized or has a different text length
     * @throws AssertionError if the severity-bearing file has no matching source unit, a note or help has no preceding
     *         diagnostic annotation, or matching fails
     */
    public static void assertMatches(@NotNull final FixtureFile file, @NotNull final SourceMap sources,
                                     @NotNull final DiagnosticList actual) {
        Objects.requireNonNull(file, "file");
        assertFixtureFiles(List.of(file), sources, actual);
    }

    /**
     * Returns a bounded structural summary without source contents.
     *
     * @return expectation count and stripped-text length
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public String toString() {
        return "DiagnosticExpectations[expectations=" + this.expectations.size()
                + ", textLength=" + this.strippedText.length() + "]";
    }

    /**
     * Converts fixture annotations and delegates to the shared matcher.
     *
     * @param files fixture files in matching order
     * @param sources source-map lineage
     * @param actual actual diagnostic list
     * @throws NullPointerException if an argument or file is {@code null}
     * @throws AssertionError if fixture wiring or matching fails
     */
    private static void assertFixtureFiles(@NotNull final List<FixtureFile> files,
                                           @NotNull final SourceMap sources,
                                           @NotNull final DiagnosticList actual) {
        final List<FixtureFile> copiedFiles = List.copyOf(Objects.requireNonNull(files, "files"));
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(actual, "actual");
        final List<ExpectedDiagnostic> expected = new ArrayList<>();
        for (final FixtureFile file : copiedFiles) {
            final List<SourceId> units = unitsNamed(sources, file.path());
            if (hasSeverity(file)) {
                if (units.isEmpty()) {
                    throw new AssertionError("no source unit named \"" + file.path() + "\"; units are: "
                            + unitNames(sources));
                }
                requireFixtureText(file, units, sources);
            }
            appendFixtureExpectations(expected, file, units);
        }
        assertMatched(expected, actual, sources, null);
    }

    /**
     * Appends one file's normalized top-level expectations and attached children.
     *
     * @param destination fixture-global expectation list
     * @param file fixture file
     * @param units every live source unit owned by the file
     * @throws AssertionError if a note or help has no preceding top-level severity annotation
     */
    private static void appendFixtureExpectations(@NotNull final List<ExpectedDiagnostic> destination,
                                                  @NotNull final FixtureFile file,
                                                  @NotNull final List<SourceId> units) {
        final LineMap lines = SourceText.of(file.path(), file.text()).lines();
        final List<ExpectedDiagnostic> parents = new ArrayList<>();
        final List<List<ExpectedDiagnostic>> children = new ArrayList<>();
        int parentIndex = -1;
        for (final FixtureAnnotation annotation : file.annotations()) {
            if (!annotation.isSeverity()) {
                continue;
            }
            final ExpectedDiagnostic normalized = fromFixture(annotation, file, units, lines);
            if (annotation.tag().equals("note") || annotation.tag().equals("help")) {
                if (parentIndex < 0) {
                    throw new AssertionError("fixture line " + annotation.fixtureLine()
                            + ": note annotation without a preceding diagnostic annotation");
                }
                children.get(parentIndex).add(normalized);
            } else {
                parents.add(normalized);
                children.add(new ArrayList<>());
                parentIndex = parents.size() - 1;
            }
        }
        for (int index = 0; index < parents.size(); index++) {
            final ExpectedDiagnostic parent = parents.get(index);
            destination.add(new ExpectedDiagnostic(
                    parent.severity(), parent.code(), parent.substring(), parent.location(), children.get(index),
                    parent.fileLabel(), parent.locationText(), parent.sourceLine()));
        }
    }

    /**
     * Converts one fixture annotation to the shared model.
     *
     * @param annotation severity annotation
     * @param file owning fixture file
     * @param units live source units with the file path
     * @param lines line map shared by all annotations of the fixture file
     * @return normalized expectation without children
     */
    @NotNull
    private static ExpectedDiagnostic fromFixture(@NotNull final FixtureAnnotation annotation,
                                                   @NotNull final FixtureFile file,
                                                   @NotNull final List<SourceId> units,
                                                   @NotNull final LineMap lines) {
        final Severity severity = severity(annotation.tag());
        final TextRange range = annotation.range();
        if (range == null) {
            return new ExpectedDiagnostic(severity, annotation.code(), annotation.payload(),
                    new LocationRule.AnyLocation(), List.of(), file.path(), "<none>", annotation.fixtureLine());
        }
        final int zeroBasedLine = lines.lineOf(range.start());
        final boolean wholeLine = !range.isEmpty()
                && range.start() == lines.lineStart(zeroBasedLine)
                && range.end() == lines.lineContentEnd(zeroBasedLine);
        if (wholeLine) {
            return new ExpectedDiagnostic(severity, annotation.code(), annotation.payload(),
                    new LocationRule.OnLine(units, zeroBasedLine + 1), List.of(), file.path(),
                    file.path() + ":" + (zeroBasedLine + 1) + ":*", annotation.fixtureLine());
        }
        final LineColumn start = lines.lineColumn(range.start(), ColumnUnit.CODE_POINT);
        final LineColumn end = lines.lineColumn(range.end(), ColumnUnit.CODE_POINT);
        final String locationText = file.path() + ":" + (start.line() + 1) + ":" + (start.column() + 1)
                + "-" + (end.line() + 1) + ":" + (end.column() + 1);
        return new ExpectedDiagnostic(severity, annotation.code(), annotation.payload(),
                new LocationRule.AtOffsets(units, range.start(), range.end(), range.length() == 1),
                List.of(), file.path(), locationText, annotation.fixtureLine());
    }

    /**
     * Runs matching and throws the bounded report when necessary.
     *
     * @param expected normalized top-level expectations
     * @param actual actual diagnostics
     * @param sources source-map lineage
     * @param unitName instance unit name, or {@code null} for fixtures
     * @throws AssertionError if the matcher reports missing or unexpected entries
     */
    private static void assertMatched(@NotNull final List<ExpectedDiagnostic> expected,
                                      @NotNull final DiagnosticList actual,
                                      @NotNull final SourceMap sources,
                                      @Nullable final String unitName) {
        final EnumSet<Severity> exhaustive = EnumSet.of(Severity.ERROR, Severity.BUG, Severity.WARNING);
        for (final ExpectedDiagnostic expectation : expected) {
            if (expectation.severity() == Severity.INFO || expectation.severity() == Severity.HINT) {
                exhaustive.add(expectation.severity());
            }
        }
        final DiagnosticMatcher.Result result = DiagnosticMatcher.match(expected, actual, sources, exhaustive);
        if (!result.matches()) {
            throw new AssertionError(MatchReport.format(unitName, result, sources));
        }
    }

    /**
     * Selects live source ids with one exact unit name in id order.
     *
     * @param sources source-map lineage
     * @param name exact unit name
     * @return immutable matching ids
     */
    @NotNull
    private static List<SourceId> unitsNamed(@NotNull final SourceMap sources, @NotNull final String name) {
        final List<SourceId> ids = new ArrayList<>();
        for (final SourceUnit unit : sources.units()) {
            if (unit.name().equals(name)) {
                ids.add(unit.id());
            }
        }
        return List.copyOf(ids);
    }

    /**
     * Verifies that each unit owned by an asserted fixture file uses its stripped source text.
     *
     * @param file asserted fixture file
     * @param units live units whose names equal the fixture path
     * @param sources source-map lineage owning the units
     * @throws IllegalArgumentException if a unit is unmaterialized or has a different text length
     */
    private static void requireFixtureText(@NotNull final FixtureFile file, @NotNull final List<SourceId> units,
                                           @NotNull final SourceMap sources) {
        for (final SourceId id : units) {
            final SourceUnit unit = sources.unit(id);
            if (!unit.isMaterialized()) {
                throw new IllegalArgumentException("source unit " + unit.name() + " is not materialized");
            }
            if (unit.length() != file.text().length()) {
                throw new IllegalArgumentException("source unit " + unit.name() + " text length " + unit.length()
                        + " differs from fixture text length " + file.text().length());
            }
        }
    }

    /**
     * Reports whether one fixture file contains any severity annotation.
     *
     * @param file fixture file
     * @return {@code true} when a severity, note or help annotation occurs
     */
    private static boolean hasSeverity(@NotNull final FixtureFile file) {
        for (final FixtureAnnotation annotation : file.annotations()) {
            if (annotation.isSeverity()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Renders up to fifty live unit names in deterministic id order.
     *
     * @param sources source-map lineage
     * @return bracketed unit-name list with an omission suffix when needed
     */
    @NotNull
    private static String unitNames(@NotNull final SourceMap sources) {
        final int shown = Math.min(sources.units().size(), MAX_REPORTED_ENTRIES);
        final StringBuilder names = new StringBuilder("[");
        for (int index = 0; index < shown; index++) {
            if (index > 0) {
                names.append(", ");
            }
            names.append(sources.units().get(index).name());
        }
        if (sources.units().size() > shown) {
            if (shown > 0) {
                names.append(", ");
            }
            names.append("... and ").append(sources.units().size() - shown).append(" more");
        }
        return names.append(']').toString();
    }

    /**
     * Maps a fixture severity spelling to the diagnostic model.
     *
     * @param tag exact severity tag
     * @return effective severity or child encoding
     */
    @NotNull
    private static Severity severity(@NotNull final String tag) {
        return switch (tag) {
            case "error" -> Severity.ERROR;
            case "warning" -> Severity.WARNING;
            case "bug" -> Severity.BUG;
            case "info", "note" -> Severity.INFO;
            case "hint", "help" -> Severity.HINT;
            default -> throw new AssertionError("not a severity annotation: " + tag);
        };
    }
}
