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

package de.splatgames.aether.nodes.analysis;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.render.RawRenderer;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.diagnostic.report.Speculation;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded diagnostic conversion, callback failure isolation and complete rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResolutionDiagnosticsTest {

    @Test
    @DisplayName("the four resolution helpers render complete human diagnostics")
    void rendersHumanDiagnostics() throws IOException {
        final Sources sources = sources();
        final Diagnostics diagnostics = Diagnostics.create();
        final List<ErrorReported> proofs = emitAll(diagnostics, sources);
        final DiagnosticList emitted = diagnostics.finish();
        final StringBuilder rendered = new StringBuilder();
        for (final Diagnostic diagnostic : emitted.all()) {
            HumanRenderer.forTesting().render(diagnostic, sources.map(), rendered);
        }

        assertAll(
                () -> assertThat(proofs).allMatch(diagnostics::vouchesFor),
                () -> assertThat(emitted.all()).extracting(Diagnostic::code).containsExactly(
                        AnalysisCodes.DUPLICATE_DEFINITION,
                        AnalysisCodes.NAME_NOT_FOUND,
                        AnalysisCodes.AMBIGUOUS_NAME,
                        AnalysisCodes.INACCESSIBLE_NAME),
                () -> assertThat(emitted.all()).extracting(Diagnostic::severity)
                        .containsOnly(Severity.ERROR),
                () -> assertThat(rendered.toString()).isEqualTo("""
                        error[AN0520]: the name length is defined multiple times
                         --> main.calc:3:5
                          |
                        1 | let length = 1
                          |     ------ previous definition of `length` here
                        2 | let x = lenght + 2
                        3 | let length = 3
                          |     ^^^^^^ `length` redefined here

                        error[AN0521]: cannot find value lenght in this scope
                         --> main.calc:2:9
                          |
                        1 | let length = 1
                          |     ------ similarly named value `length` defined here
                        2 | let x = lenght + 2
                          |         ^^^^^^ not found in this scope
                          |
                          | = help: a value with a similar name exists: `length`

                        error[AN0522]: length is ambiguous
                         --> main.calc:2:9
                          |
                        2 | let x = lenght + 2
                          |         ^^^^^^ ambiguous name
                          |
                          | = note: `length` could refer to the value defined here
                         ::: main.calc:1:5
                          |
                        1 | let length = 1
                          |     ------
                          | = note: `length` could refer to the value defined here
                         ::: main.calc:3:5
                          |
                        3 | let length = 3
                          |     ------

                        error[AN0523]: value length is not accessible here: it is private to module core
                         --> main.calc:2:9
                          |
                        2 | let x = lenght + 2
                          |         ^^^^^^

                        """));
    }

    @Test
    @DisplayName("explanation examples use the human renderer primary labels")
    void explainsHumanRendererPrimaryLabels() throws IOException {
        assertAll(
                () -> assertThat(explanation("AN0521")).contains("           ^^^^^^ not found in this scope"),
                () -> assertThat(explanation("AN0522")).contains("            ^^^^ ambiguous name"),
                () -> assertThat(explanation("AN0523")).contains("\n                  ^^^^^^\n```\n"));
    }

    @Test
    @DisplayName("the four resolution helpers render complete raw diagnostics")
    void rendersRawDiagnostics() throws IOException {
        final Sources sources = sources();
        final Diagnostics diagnostics = Diagnostics.create();
        emitAll(diagnostics, sources);
        final StringBuilder rendered = new StringBuilder();
        for (final Diagnostic diagnostic : diagnostics.finish().all()) {
            RawRenderer.standard().render(diagnostic, sources.map(), rendered);
        }

        assertThat(rendered.toString()).isEqualTo("""
                main.calc:3:5-3:11: error AN0520 {name="length"}
                  label secondary main.calc:1:5-1:11 {name="length"}
                main.calc:2:9-2:15: error AN0521 {namespace="value",name="lenght"}
                  label secondary main.calc:1:5-1:11 {namespace="value",suggestion="length"}
                  help - {namespace="value",suggestion="length"}
                main.calc:2:9-2:15: error AN0522 {name="length"}
                  note main.calc:1:5-1:11 {name="length",namespace="value"}
                  note main.calc:3:5-3:11 {name="length",namespace="value"}
                main.calc:2:9-2:15: error AN0523 {namespace="value",name="length",reason="it is private to module core"}
                """);
    }

    @Test
    @DisplayName("a throwing lazy suggestion supplier leaves no registered builder")
    void leavesCollectorCleanWhenSuggestionSupplierThrows() {
        final Sources sources = sources();
        final Diagnostics diagnostics = Diagnostics.create();
        final IllegalStateException failure = new IllegalStateException("supplier failed");
        final Resolution.NotFound<TestSymbol> result = Resolution.NotFound.lazy(
                Name.of("missing"), () -> {
                    throw failure;
                });

        assertThatThrownBy(() -> ResolutionDiagnostics.notFound(
                diagnostics, sources.reference(), TestNamespace.VALUE, result, symbol -> null))
                .isSameAs(failure);
        assertThat(diagnostics.finish().all()).isEmpty();
    }

    @Test
    @DisplayName("throwing span callbacks leave no registered builder")
    void leavesCollectorCleanWhenSpanCallbackThrows() {
        final Sources sources = sources();
        final TestSymbol length = symbol("length", TestNamespace.VALUE);
        final IllegalStateException failure = new IllegalStateException("span failed");
        final Diagnostics missingDiagnostics = Diagnostics.create();
        final Diagnostics ambiguousDiagnostics = Diagnostics.create();
        final Resolution.NotFound<TestSymbol> missing =
                new Resolution.NotFound<>(Name.of("lenght"), List.of(length));
        final Resolution.Ambiguous<TestSymbol> ambiguous =
                new Resolution.Ambiguous<>(List.of(length, length));
        final Function<TestSymbol, Span> throwing = symbol -> {
            throw failure;
        };

        assertAll(
                () -> assertThatThrownBy(() -> ResolutionDiagnostics.notFound(
                                missingDiagnostics, sources.reference(), TestNamespace.VALUE, missing, throwing))
                        .isSameAs(failure),
                () -> assertThat(missingDiagnostics.finish().all()).isEmpty(),
                () -> assertThatThrownBy(() -> ResolutionDiagnostics.ambiguous(
                                ambiguousDiagnostics, sources.reference(), ambiguous, throwing))
                        .isSameAs(failure),
                () -> assertThat(ambiguousDiagnostics.finish().all()).isEmpty());
    }

    @Test
    @DisplayName("a missing name without suggestions renders only its headline and primary label")
    void rendersNotFoundWithoutSuggestions() throws IOException {
        final Sources sources = sources();
        final Diagnostics diagnostics = Diagnostics.create();
        ResolutionDiagnostics.notFound(
                diagnostics,
                sources.reference(),
                TestNamespace.VALUE,
                new Resolution.NotFound<>(Name.of("lenght"), List.of()),
                symbol -> sources.existing());
        final Diagnostic diagnostic = diagnostics.finish().all().getFirst();
        final StringBuilder rendered = new StringBuilder();
        HumanRenderer.forTesting().render(diagnostic, sources.map(), rendered);

        assertAll(
                () -> assertThat(diagnostic.labels()).hasSize(1),
                () -> assertThat(diagnostic.notes()).isEmpty(),
                () -> assertThat(rendered.toString()).isEqualTo("""
                        error[AN0521]: cannot find value lenght in this scope
                         --> main.calc:2:9
                          |
                        2 | let x = lenght + 2
                          |         ^^^^^^ not found in this scope

                        """));
    }

    @Test
    @DisplayName("a suggestion without a source span still receives locationless help")
    void emitsHelpWithoutSuggestionSpan() throws IOException {
        final Sources sources = sources();
        final TestSymbol length = symbol("length", TestNamespace.VALUE);
        final Diagnostics diagnostics = Diagnostics.create();
        ResolutionDiagnostics.notFound(
                diagnostics,
                sources.reference(),
                TestNamespace.VALUE,
                new Resolution.NotFound<>(Name.of("lenght"), List.of(length)),
                symbol -> null);
        final Diagnostic diagnostic = diagnostics.finish().all().getFirst();
        final StringBuilder rendered = new StringBuilder();
        HumanRenderer.forTesting().render(diagnostic, sources.map(), rendered);

        assertAll(
                () -> assertThat(diagnostic.labels()).hasSize(1),
                () -> assertThat(diagnostic.notes()).hasSize(1),
                () -> assertThat(rendered.toString())
                        .contains("help: a value with a similar name exists: `length`")
                        .doesNotContain("similarly named"));
    }

    @Test
    @DisplayName("sixteen entries are listed and a seventeenth adds one remainder note")
    void capsSuggestionsAndCandidates() throws IOException {
        final Sources sources = sources();
        final List<TestSymbol> symbols = new ArrayList<>();
        for (int index = 0; index < 17; index++) {
            symbols.add(symbol("candidate" + index, TestNamespace.VALUE));
        }
        final Diagnostics missingDiagnostics = Diagnostics.create();
        ResolutionDiagnostics.notFound(
                missingDiagnostics,
                sources.reference(),
                TestNamespace.VALUE,
                new Resolution.NotFound<>(Name.of("missing"), symbols),
                symbol -> sources.existing());
        final Diagnostic missing = missingDiagnostics.finish().all().getFirst();
        final Diagnostics ambiguousDiagnostics = Diagnostics.create();
        ResolutionDiagnostics.ambiguous(
                ambiguousDiagnostics,
                sources.reference(),
                new Resolution.Ambiguous<>(symbols),
                symbol -> sources.existing());
        final Diagnostic ambiguous = ambiguousDiagnostics.finish().all().getFirst();
        final StringBuilder missingText = new StringBuilder();
        final StringBuilder ambiguousText = new StringBuilder();
        HumanRenderer.forTesting().render(missing, sources.map(), missingText);
        HumanRenderer.forTesting().render(ambiguous, sources.map(), ambiguousText);

        final List<String> expectedSuggestionNotes = List.of(
                "a value with a similar name exists: `candidate0`",
                "a value with a similar name exists: `candidate1`",
                "a value with a similar name exists: `candidate2`",
                "a value with a similar name exists: `candidate3`",
                "a value with a similar name exists: `candidate4`",
                "a value with a similar name exists: `candidate5`",
                "a value with a similar name exists: `candidate6`",
                "a value with a similar name exists: `candidate7`",
                "a value with a similar name exists: `candidate8`",
                "a value with a similar name exists: `candidate9`",
                "a value with a similar name exists: `candidate10`",
                "a value with a similar name exists: `candidate11`",
                "a value with a similar name exists: `candidate12`",
                "a value with a similar name exists: `candidate13`",
                "a value with a similar name exists: `candidate14`",
                "a value with a similar name exists: `candidate15`",
                "and 1 more similar names");
        final List<String> expectedAmbiguousNotes = List.of(
                "`candidate0` could refer to the value defined here",
                "`candidate1` could refer to the value defined here",
                "`candidate2` could refer to the value defined here",
                "`candidate3` could refer to the value defined here",
                "`candidate4` could refer to the value defined here",
                "`candidate5` could refer to the value defined here",
                "`candidate6` could refer to the value defined here",
                "`candidate7` could refer to the value defined here",
                "`candidate8` could refer to the value defined here",
                "`candidate9` could refer to the value defined here",
                "`candidate10` could refer to the value defined here",
                "`candidate11` could refer to the value defined here",
                "`candidate12` could refer to the value defined here",
                "`candidate13` could refer to the value defined here",
                "`candidate14` could refer to the value defined here",
                "`candidate15` could refer to the value defined here",
                "and 1 more candidates");

        assertAll(
                () -> assertThat(missing.labels()).hasSize(17),
                () -> assertThat(missing.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactlyElementsOf(expectedSuggestionNotes),
                () -> assertThat(missingText.toString()).contains("and 1 more similar names"),
                () -> assertThat(ambiguous.labels()).hasSize(1),
                () -> assertThat(ambiguous.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactlyElementsOf(expectedAmbiguousNotes),
                () -> assertThat(ambiguousText.toString()).contains("and 1 more candidates"));
    }

    @Test
    @DisplayName("exactly sixteen entries do not add a remainder note")
    void doesNotAddRemainderAtTheCap() {
        final Sources sources = sources();
        final List<TestSymbol> symbols = new ArrayList<>();
        for (int index = 0; index < ResolutionDiagnostics.MAX_LISTED; index++) {
            symbols.add(symbol("candidate" + index, TestNamespace.VALUE));
        }
        final Diagnostics diagnostics = Diagnostics.create();
        ResolutionDiagnostics.notFound(
                diagnostics,
                sources.reference(),
                TestNamespace.VALUE,
                new Resolution.NotFound<>(Name.of("missing"), symbols),
                symbol -> null);

        assertThat(diagnostics.finish().all().getFirst().notes()).hasSize(16);
    }

    @Test
    @DisplayName("duplicate labels may use the same span")
    void rendersDuplicateAtOneSpan() throws IOException {
        final Sources sources = sources();
        final Diagnostics diagnostics = Diagnostics.create();
        ResolutionDiagnostics.duplicate(
                diagnostics, sources.reference(), sources.reference(), Name.of("lenght"));
        final StringBuilder rendered = new StringBuilder();
        HumanRenderer.forTesting().render(diagnostics.finish().all().getFirst(), sources.map(), rendered);

        assertThat(rendered).isNotEmpty();
    }

    @Test
    @DisplayName("namespace display contract failures happen before diagnostic construction")
    void rejectsInvalidNamespacePhrasesBeforeBuilding() {
        final Sources sources = sources();
        final Resolution.NotFound<TestSymbol> result =
                new Resolution.NotFound<>(Name.of("missing"), List.of());
        final Diagnostics nullDiagnostics = Diagnostics.create();
        final Diagnostics emptyDiagnostics = Diagnostics.create();

        assertAll(
                () -> assertThatThrownBy(() -> ResolutionDiagnostics.notFound(
                                nullDiagnostics, sources.reference(), new InvalidNamespace(true), result,
                                symbol -> null))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining(InvalidNamespace.class.getName()),
                () -> assertThat(nullDiagnostics.finish().all()).isEmpty(),
                () -> assertThatThrownBy(() -> ResolutionDiagnostics.notFound(
                                emptyDiagnostics, sources.reference(), new InvalidNamespace(false), result,
                                symbol -> null))
                        .isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining(InvalidNamespace.class.getName()),
                () -> assertThat(emptyDiagnostics.finish().all()).isEmpty());
    }

    @Test
    @DisplayName("helpers propagate the finished collector state")
    void rejectsFinishedCollector() {
        final Sources sources = sources();
        final TestSymbol symbol = symbol("length", TestNamespace.VALUE);
        final Resolution.NotFound<TestSymbol> missing =
                new Resolution.NotFound<>(Name.of("lenght"), List.of());
        final Resolution.Ambiguous<TestSymbol> ambiguous =
                new Resolution.Ambiguous<>(List.of(symbol, symbol));
        final Resolution.Inaccessible<TestSymbol> inaccessible =
                new Resolution.Inaccessible<>(symbol, "it is private");
        final Diagnostics diagnostics = Diagnostics.create();
        diagnostics.finish();

        assertAll(
                () -> assertThatThrownBy(() -> ResolutionDiagnostics.duplicate(
                                diagnostics, sources.rejected(), sources.existing(), Name.of("length")))
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(() -> ResolutionDiagnostics.notFound(
                                diagnostics, sources.reference(), TestNamespace.VALUE, missing, candidate -> null))
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(() -> ResolutionDiagnostics.ambiguous(
                                diagnostics, sources.reference(), ambiguous, candidate -> null))
                        .isInstanceOf(IllegalStateException.class),
                () -> assertThatThrownBy(() -> ResolutionDiagnostics.inaccessible(
                                diagnostics, sources.reference(), inaccessible))
                        .isInstanceOf(IllegalStateException.class));
    }

    @Test
    @DisplayName("every helper returns a valid non-null proof inside speculation")
    void returnsProofsInsideSpeculation() {
        final Sources sources = sources();
        final TestSymbol symbol = symbol("length", TestNamespace.VALUE);
        final Resolution.NotFound<TestSymbol> missing =
                new Resolution.NotFound<>(Name.of("lenght"), List.of(symbol));
        final Resolution.Ambiguous<TestSymbol> ambiguous =
                new Resolution.Ambiguous<>(List.of(symbol, symbol));
        final Resolution.Inaccessible<TestSymbol> inaccessible =
                new Resolution.Inaccessible<>(symbol, "it is private");
        final Diagnostics diagnostics = Diagnostics.create();
        final List<ErrorReported> proofs = new ArrayList<>();
        try (Speculation speculation = diagnostics.speculate()) {
            proofs.add(ResolutionDiagnostics.duplicate(
                    diagnostics, sources.rejected(), sources.existing(), Name.of("length")));
            proofs.add(ResolutionDiagnostics.notFound(
                    diagnostics, sources.reference(), TestNamespace.VALUE, missing, candidate -> sources.existing()));
            proofs.add(ResolutionDiagnostics.ambiguous(
                    diagnostics, sources.reference(), ambiguous, candidate -> sources.existing()));
            proofs.add(ResolutionDiagnostics.inaccessible(diagnostics, sources.reference(), inaccessible));
            speculation.commit();
        }

        assertAll(
                () -> assertThat(proofs).allMatch(diagnostics::vouchesFor),
                () -> assertThat(diagnostics.finish().all()).hasSize(4));
    }

    @Test
    @DisplayName("every helper rejects null reference parameters")
    @SuppressWarnings({"DataFlowIssue", "NullArgumentForNonNullParameter"})
    void rejectsNullArguments() {
        final Sources sources = sources();
        final Diagnostics diagnostics = Diagnostics.create();
        final TestSymbol symbol = symbol("x", TestNamespace.VALUE);
        final Resolution.NotFound<TestSymbol> missing =
                new Resolution.NotFound<>(Name.of("x"), List.of());
        final Resolution.Ambiguous<TestSymbol> ambiguous =
                new Resolution.Ambiguous<>(List.of(symbol, symbol));
        final Resolution.Inaccessible<TestSymbol> inaccessible =
                new Resolution.Inaccessible<>(symbol, "it is private");

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> ResolutionDiagnostics.duplicate(
                        null, sources.rejected(), sources.existing(), Name.of("x"))).withMessage("diagnostics"),
                () -> assertThatNullPointerException().isThrownBy(() -> ResolutionDiagnostics.duplicate(
                        diagnostics, null, sources.existing(), Name.of("x"))).withMessage("rejected"),
                () -> assertThatNullPointerException().isThrownBy(() -> ResolutionDiagnostics.duplicate(
                        diagnostics, sources.rejected(), null, Name.of("x"))).withMessage("existing"),
                () -> assertThatNullPointerException().isThrownBy(() -> ResolutionDiagnostics.duplicate(
                        diagnostics, sources.rejected(), sources.existing(), null)).withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> ResolutionDiagnostics.notFound(
                        null, sources.reference(), TestNamespace.VALUE, missing, candidate -> null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException().isThrownBy(() -> ResolutionDiagnostics.notFound(
                        diagnostics, null, TestNamespace.VALUE, missing, candidate -> null))
                        .withMessage("reference"),
                () -> assertThatNullPointerException().isThrownBy(() -> ResolutionDiagnostics.notFound(
                        diagnostics, sources.reference(), null, missing, candidate -> null))
                        .withMessage("namespace"),
                () -> assertThatNullPointerException().isThrownBy(() -> ResolutionDiagnostics.notFound(
                        diagnostics, sources.reference(), TestNamespace.VALUE, null, candidate -> null))
                        .withMessage("result"),
                () -> assertThatNullPointerException().isThrownBy(() -> ResolutionDiagnostics.notFound(
                        diagnostics, sources.reference(), TestNamespace.VALUE, missing, null))
                        .withMessage("spanOf"),
                () -> assertThatNullPointerException().isThrownBy(() -> ResolutionDiagnostics.ambiguous(
                        null, sources.reference(), ambiguous, candidate -> null)).withMessage("diagnostics"),
                () -> assertThatNullPointerException().isThrownBy(() -> ResolutionDiagnostics.ambiguous(
                        diagnostics, null, ambiguous, candidate -> null)).withMessage("reference"),
                () -> assertThatNullPointerException().isThrownBy(() -> ResolutionDiagnostics.ambiguous(
                        diagnostics, sources.reference(), null, candidate -> null)).withMessage("result"),
                () -> assertThatNullPointerException().isThrownBy(() -> ResolutionDiagnostics.ambiguous(
                        diagnostics, sources.reference(), ambiguous, null)).withMessage("spanOf"),
                () -> assertThatNullPointerException().isThrownBy(() -> ResolutionDiagnostics.inaccessible(
                        null, sources.reference(), inaccessible)).withMessage("diagnostics"),
                () -> assertThatNullPointerException().isThrownBy(() -> ResolutionDiagnostics.inaccessible(
                        diagnostics, null, inaccessible)).withMessage("reference"),
                () -> assertThatNullPointerException().isThrownBy(() -> ResolutionDiagnostics.inaccessible(
                        diagnostics, sources.reference(), null)).withMessage("result"));
    }

    /**
     * Reads one packaged explanation resource as UTF-8 text.
     *
     * @param code the diagnostic code naming the resource
     * @return the resource text
     * @throws IOException if the resource cannot be read
     */
    @NotNull
    private static String explanation(@NotNull final String code) throws IOException {
        final String resource = "META-INF/aether-nodes/explain/AN/" + code + ".md";
        try (InputStream input = Objects.requireNonNull(
                ResolutionDiagnosticsTest.class.getClassLoader().getResourceAsStream(resource), resource)) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * Emits one instance of every resolution diagnostic.
     *
     * @param diagnostics the open collector
     * @param sources the source fixture
     * @return the four emitted proofs in code order
     */
    @NotNull
    private static List<ErrorReported> emitAll(@NotNull final Diagnostics diagnostics,
            @NotNull final Sources sources) {
        final TestSymbol first = symbol("length", TestNamespace.VALUE);
        final TestSymbol second = symbol("length", TestNamespace.VALUE);
        final Resolution.NotFound<TestSymbol> missing =
                new Resolution.NotFound<>(Name.of("lenght"), List.of(first));
        final Resolution.Ambiguous<TestSymbol> ambiguous =
                new Resolution.Ambiguous<>(List.of(first, second));
        final Resolution.Inaccessible<TestSymbol> inaccessible =
                new Resolution.Inaccessible<>(first, "it is private to module core");
        final ErrorReported duplicateProof = ResolutionDiagnostics.duplicate(
                diagnostics, sources.rejected(), sources.existing(), Name.of("length"));
        final ErrorReported missingProof = ResolutionDiagnostics.notFound(
                diagnostics, sources.reference(), TestNamespace.VALUE, missing, symbol -> sources.existing());
        final AtomicInteger candidateIndex = new AtomicInteger();
        final ErrorReported ambiguousProof = ResolutionDiagnostics.ambiguous(
                diagnostics,
                sources.reference(),
                ambiguous,
                symbol -> candidateIndex.getAndIncrement() == 0 ? sources.existing() : sources.rejected());
        final ErrorReported inaccessibleProof = ResolutionDiagnostics.inaccessible(
                diagnostics, sources.reference(), inaccessible);
        return List.of(duplicateProof, missingProof, ambiguousProof, inaccessibleProof);
    }

    /**
     * Creates the source map and literal spans used by rendering assertions.
     *
     * @return the source fixture
     */
    @NotNull
    private static Sources sources() {
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of(
                "main.calc", "let length = 1\nlet x = lenght + 2\nlet length = 3\n"));
        return new Sources(map, unit.span(4, 10), unit.span(23, 29), unit.span(38, 44));
    }

    /**
     * Creates a root-context symbol.
     *
     * @param text the symbol name text
     * @param namespace the symbol namespace
     * @return the test symbol
     */
    @NotNull
    private static TestSymbol symbol(@NotNull final String text, @NotNull final Namespace namespace) {
        return new TestSymbol(Name.of(text), namespace, 0);
    }

    /**
     * Holds source data and the three declaration/reference spans.
     *
     * @param map the source map
     * @param existing the first declaration span
     * @param reference the unresolved reference span
     * @param rejected the repeated declaration span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Sources(@NotNull SourceMap map,
            @NotNull Span existing,
            @NotNull Span reference,
            @NotNull Span rejected) {
    }

    /**
     * Namespace fixture returning a null or empty display phrase.
     *
     * @param nullPhrase whether the display phrase is null rather than empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record InvalidNamespace(boolean nullPhrase) implements Namespace {

        /**
         * Returns a stable programmatic name.
         *
         * @return {@code INVALID}
         */
        @NotNull
        @Override
        public String name() {
            return "INVALID";
        }

        /**
         * Returns the deliberately invalid display phrase.
         *
         * @return {@code null} or an empty string
         */
        @NotNull
        @Override
        @SuppressWarnings("NullAway")
        public String displayName() {
            return this.nullPhrase ? null : "";
        }
    }
}
