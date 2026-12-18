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

package de.splatgames.aether.nodes.analysis.graph;

import de.splatgames.aether.nodes.analysis.AnalysisCodes;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.render.RawRenderer;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deferred-edge diagnostics, renderings, validation and explanation examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScopeGraphDiagnosticsTest {

    @Test
    @DisplayName("the three helpers render complete human diagnostics")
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
                        AnalysisCodes.UNRESOLVED_EDGE_TARGET,
                        AnalysisCodes.UNSTABLE_EDGE_TARGET,
                        AnalysisCodes.RESOLUTION_NOT_CONVERGED),
                () -> assertThat(emitted.all()).extracting(Diagnostic::severity)
                        .containsOnly(Severity.ERROR),
                () -> assertThat(rendered).hasToString("""
                        error[AN0524]: cannot resolve the target of this star import
                         --> scope.calc:1:8
                          |
                        1 | import missing.*
                          |        ^^^^^^^ not found

                        error[AN0525]: the target of this star import depends on resolution order
                         --> scope.calc:2:8
                          |
                        2 | import unstable.*
                          |        ^^^^^^^^ resolves differently once all edges are added

                        error[AN0526]: name resolution did not converge after 8 iterations
                         --> scope.calc:3:1
                          |
                        3 | resolve names
                          | ^^^^^^^

                        """));
    }

    @Test
    @DisplayName("the three helpers render complete raw diagnostics")
    void rendersRawDiagnostics() throws IOException {
        final Sources sources = sources();
        final Diagnostics diagnostics = Diagnostics.create();
        emitAll(diagnostics, sources);
        final StringBuilder rendered = new StringBuilder();
        for (final Diagnostic diagnostic : diagnostics.finish().all()) {
            RawRenderer.standard().render(diagnostic, sources.map(), rendered);
        }

        assertThat(rendered).hasToString("""
                scope.calc:1:8-1:15: error AN0524 {label="star import"}
                scope.calc:2:8-2:16: error AN0525 {label="star import"}
                scope.calc:3:1-3:8: error AN0526 {iterations="8"}
                """);
    }

    @Test
    @DisplayName("invalid helper arguments leave no pending diagnostic builders")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesBeforeRegisteringBuilders() {
        final Sources sources = sources();
        final Diagnostics emptyLabel = Diagnostics.create();
        final Diagnostics zeroIterations = Diagnostics.create();
        final Diagnostics nullDiagnostics = Diagnostics.create();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ScopeGraphDiagnostics.unresolved(
                                emptyLabel, sources.unresolved(), ""))
                        .withMessage("label must not be empty"),
                () -> assertThat(emptyLabel.finish().all()).isEmpty(),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ScopeGraphDiagnostics.limitReached(
                                zeroIterations, sources.limit(), 0))
                        .withMessage("iterations must be positive: 0"),
                () -> assertThat(zeroIterations.finish().all()).isEmpty(),
                () -> assertThatNullPointerException().isThrownBy(() -> ScopeGraphDiagnostics.unresolved(
                                null, sources.unresolved(), "import"))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException().isThrownBy(() -> ScopeGraphDiagnostics.unstable(
                                nullDiagnostics, null, "import"))
                        .withMessage("site"),
                () -> assertThatNullPointerException().isThrownBy(() -> ScopeGraphDiagnostics.unstable(
                                nullDiagnostics, sources.unstable(), null))
                        .withMessage("label"),
                () -> assertThatNullPointerException().isThrownBy(() -> ScopeGraphDiagnostics.limitReached(
                                nullDiagnostics, null, 1))
                        .withMessage("site"),
                () -> assertThat(nullDiagnostics.finish().all()).isEmpty());
    }

    @Test
    @DisplayName("explanation examples contain the renderer's primary labels")
    void explanationsContainPrimaryLabels() throws IOException {
        assertAll(
                () -> assertThat(explanation("AN0524")).contains("^^^^^^^ not found"),
                () -> assertThat(explanation("AN0525"))
                        .contains("resolves differently once all edges are added"),
                () -> assertThat(explanation("AN0526"))
                        .contains("when it leaves a pass")
                        .contains("with no resolved edges")
                        .doesNotContain("unresolved target prevents dependent edges from resolving"),
                () -> assertThat(explanation("AN0526")).contains("^^^^^^"));
    }

    /**
     * Emits one instance of every scope-graph diagnostic.
     *
     * @param diagnostics the open collector
     * @param sources the source fixture
     * @return the error proofs in code order
     */
    @NotNull
    private static List<ErrorReported> emitAll(@NotNull final Diagnostics diagnostics,
            @NotNull final Sources sources) {
        return List.of(
                ScopeGraphDiagnostics.unresolved(
                        diagnostics, sources.unresolved(), "star import"),
                ScopeGraphDiagnostics.unstable(
                        diagnostics, sources.unstable(), "star import"),
                ScopeGraphDiagnostics.limitReached(
                        diagnostics, sources.limit(), 8));
    }

    /**
     * Creates source text and literal spans for rendering.
     *
     * @return the source fixture
     */
    @NotNull
    private static Sources sources() {
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of(
                "scope.calc", "import missing.*\nimport unstable.*\nresolve names\n"));
        return new Sources(map, unit.span(7, 14), unit.span(24, 32), unit.span(35, 42));
    }

    /**
     * Reads one packaged explanation as UTF-8 text.
     *
     * @param code the diagnostic code
     * @return the explanation text
     * @throws IOException if the resource cannot be read
     */
    @NotNull
    private static String explanation(@NotNull final String code) throws IOException {
        final String resource = "META-INF/aether-nodes/explain/AN/" + code + ".md";
        try (InputStream input = Objects.requireNonNull(
                ScopeGraphDiagnosticsTest.class.getClassLoader().getResourceAsStream(resource), resource)) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * Holds the source map and three diagnostic spans.
     *
     * @param map the source map
     * @param unresolved the unresolved target span
     * @param unstable the unstable target span
     * @param limit the phase span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Sources(@NotNull SourceMap map,
            @NotNull Span unresolved,
            @NotNull Span unstable,
            @NotNull Span limit) {
    }
}
