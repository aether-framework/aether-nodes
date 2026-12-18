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

package de.splatgames.aether.nodes.analysis.unify;

import de.splatgames.aether.nodes.analysis.AnalysisCodes;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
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
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies diagnostic conversion, printer protocol and rendered primary labels.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnifyDiagnosticsTest {

    @Test
    @DisplayName("a nested mismatch emits AN0540 with one conflict note in printer order")
    void reportsMismatchWithInnerNote() throws IOException {
        final Sources sources = sources();
        final Diagnostics diagnostics = Diagnostics.create();
        final ArrayList<String> calls = new ArrayList<>();
        final UnifyResult.Mismatch<String> mismatch = new UnifyResult.Mismatch<>(
                "Int", "Bool", "Pair<Int, ?1>", "Pair<Bool, ?1>");

        final ErrorReported proof = UnifyDiagnostics.report(diagnostics, sources.span(), mismatch, value -> {
            calls.add(value);
            return value;
        });
        final Diagnostic diagnostic = diagnostics.finish().all().getFirst();
        final StringBuilder rendered = new StringBuilder();
        HumanRenderer.forTesting().render(diagnostic, sources.map(), rendered);

        assertAll(
                () -> assertThat(proof).isNotNull(),
                () -> assertThat(diagnostic.code()).isEqualTo(AnalysisCodes.TYPE_MISMATCH),
                () -> assertThat(diagnostic.severity()).isSameAs(Severity.ERROR),
                () -> assertThat(diagnostic.labels()).hasSize(1),
                () -> assertThat(diagnostic.notes()).hasSize(1),
                () -> assertThat(calls).containsExactly(
                        "Pair<Int, ?1>", "Pair<Bool, ?1>", "Int", "Bool"),
                () -> assertThat(rendered.toString()).isEqualTo("""
                        error[AN0540]: mismatched types: expected Pair<Int, ?1>, found Pair<Bool, ?1>
                         --> type.test:1:1
                          |
                        1 | value
                          | ^^^^^ types do not match
                          |
                          | = note: expected `Int`, found `Bool`

                        """));
    }

    @Test
    @DisplayName("a mismatch whose rendered inner and outer terms match emits no note")
    void omitsRedundantMismatchNote() {
        final Sources sources = sources();
        final Diagnostics diagnostics = Diagnostics.create();
        final UnifyResult.Mismatch<String> mismatch = new UnifyResult.Mismatch<>("Int", "Bool", "Int", "Bool");

        UnifyDiagnostics.report(diagnostics, sources.span(), mismatch, Function.identity());
        final Diagnostic diagnostic = diagnostics.finish().all().getFirst();

        assertAll(
                () -> assertThat(diagnostic.code()).isEqualTo(AnalysisCodes.TYPE_MISMATCH),
                () -> assertThat(diagnostic.notes()).isEmpty());
    }

    @Test
    @DisplayName("an infinite type emits AN0541 with its cyclic primary label")
    void reportsInfiniteType() throws IOException {
        final Sources sources = sources();
        final Diagnostics diagnostics = Diagnostics.create();

        UnifyDiagnostics.report(
                diagnostics,
                sources.span(),
                new UnifyResult.InfiniteType<>("?0", "List<?0>"),
                Function.identity());
        final Diagnostic diagnostic = diagnostics.finish().all().getFirst();
        final StringBuilder rendered = new StringBuilder();
        HumanRenderer.forTesting().render(diagnostic, sources.map(), rendered);

        assertAll(
                () -> assertThat(diagnostic.code()).isEqualTo(AnalysisCodes.INFINITE_TYPE),
                () -> assertThat(rendered.toString()).contains(
                        "error[AN0541]: cannot construct the infinite type ?0 = List<?0>"),
                () -> assertThat(rendered.toString()).contains("^^^^^ cyclic type of infinite size"));
    }

    @Test
    @DisplayName("limit exhaustion emits AN0542 without invoking the printer")
    void reportsTooLargeWithoutPrinting() throws IOException {
        final Sources sources = sources();
        final Diagnostics diagnostics = Diagnostics.create();
        final AtomicInteger calls = new AtomicInteger();

        UnifyDiagnostics.report(diagnostics, sources.span(), new UnifyResult.TooLarge<String>(37), value -> {
            calls.incrementAndGet();
            return value;
        });
        final Diagnostic diagnostic = diagnostics.finish().all().getFirst();
        final StringBuilder rendered = new StringBuilder();
        HumanRenderer.forTesting().render(diagnostic, sources.map(), rendered);

        assertAll(
                () -> assertThat(calls).hasValue(0),
                () -> assertThat(diagnostic.code()).isEqualTo(AnalysisCodes.TYPE_TOO_LARGE),
                () -> assertThat(rendered.toString()).contains(
                        "error[AN0542]: type is too large to check (more than 37 nodes)"),
                () -> assertThat(rendered.toString()).contains("^^^^^ this type exceeds the node limit"));
    }

    @Test
    @DisplayName("success emits nothing and never invokes the printer")
    void ignoresUnifiedResult() {
        final Sources sources = sources();
        final Diagnostics diagnostics = Diagnostics.create();
        final AtomicInteger calls = new AtomicInteger();

        final ErrorReported proof = UnifyDiagnostics.report(
                diagnostics, sources.span(), new UnifyResult.Unified<String>(), value -> {
                    calls.incrementAndGet();
                    return value;
                });

        assertAll(
                () -> assertThat(proof).isNull(),
                () -> assertThat(calls).hasValue(0),
                () -> assertThat(diagnostics.finish().all()).isEmpty());
    }

    @Test
    @DisplayName("a printer returning null fails before registering a diagnostic builder")
    @SuppressWarnings("NullAway")
    void rejectsNullPrinterResult() {
        final Sources sources = sources();
        final Diagnostics diagnostics = Diagnostics.create();
        final UnifyResult.Mismatch<String> mismatch = new UnifyResult.Mismatch<>("Int", "Bool", "Int", "Bool");

        assertThatNullPointerException()
                .isThrownBy(() -> UnifyDiagnostics.report(diagnostics, sources.span(), mismatch, value -> null))
                .withMessage("printer returned null");
        assertThat(diagnostics.finish().all()).isEmpty();
    }

    @Test
    @DisplayName("reporting through a finished collector preserves its lifecycle failure")
    void rejectsFinishedCollector() {
        final Sources sources = sources();
        final Diagnostics diagnostics = Diagnostics.create();
        diagnostics.finish();

        assertThatIllegalStateException().isThrownBy(() -> UnifyDiagnostics.report(
                diagnostics,
                sources.span(),
                new UnifyResult.Mismatch<>("Int", "Bool", "Int", "Bool"),
                Function.identity()));
    }

    @Test
    @DisplayName("explanations contain the rendered primary labels")
    void explanationsContainPrimaryLabels() throws IOException {
        assertAll(
                () -> assertThat(explanation("AN0540")).contains("^^^^^ types do not match"),
                () -> assertThat(explanation("AN0540"))
                        .contains("When the printed innermost pair differs from the complete types"),
                () -> assertThat(explanation("AN0540")).doesNotContain("When inference resolved"),
                () -> assertThat(explanation("AN0541")).contains("^^^^^ cyclic type of infinite size"),
                () -> assertThat(explanation("AN0542")).contains("^^^^^ this type exceeds the node limit"));
    }

    @Test
    @DisplayName("report rejects every null reference argument")
    @SuppressWarnings({"DataFlowIssue", "NullArgumentForNonNullParameter"})
    void rejectsNullArguments() {
        final Sources sources = sources();
        final Diagnostics diagnostics = Diagnostics.create();
        final UnifyResult<String> result = new UnifyResult.Unified<>();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> UnifyDiagnostics.report(null, sources.span(), result, Function.identity()))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> UnifyDiagnostics.report(diagnostics, null, result, Function.identity()))
                        .withMessage("span"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> UnifyDiagnostics.report(
                                diagnostics, sources.span(), null, Function.identity()))
                        .withMessage("result"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> UnifyDiagnostics.report(diagnostics, sources.span(), result, null))
                        .withMessage("printer"));
    }

    /**
     * Reads one packaged explanation as UTF-8 text.
     *
     * @param code the diagnostic identifier
     * @return the complete resource text
     * @throws IOException if the resource cannot be read
     */
    @NotNull
    private static String explanation(@NotNull final String code) throws IOException {
        final String resource = "META-INF/aether-nodes/explain/AN/" + code + ".md";
        try (InputStream input = Objects.requireNonNull(
                UnifyDiagnosticsTest.class.getClassLoader().getResourceAsStream(resource), resource)) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * Creates one source map and a five-unit primary span.
     *
     * @return the source fixture
     */
    @NotNull
    private static Sources sources() {
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of("type.test", "value\n"));
        return new Sources(map, unit.span(0, 5));
    }

    /**
     * Holds one rendering source and primary span.
     *
     * @param map the source map
     * @param span the primary label span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Sources(@NotNull SourceMap map, @NotNull Span span) {
    }
}
