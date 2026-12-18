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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.SegmentMap;
import de.splatgames.aether.nodes.source.SourceOrigin;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies materialized preprocessed units, gap trivia, diagnostics, cancellation, and caches.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenAssemblyTest {

    @Test
    @DisplayName("materialization creates one shared assembly unit and caches completed buffers")
    void materializesAndCachesBySeparatorKind() {
        final MiniCpp.Run run = MiniCpp.run("a b\nF(2)", MiniCpp.table("F(x) ( x )"));
        final ExpandedTokens output = run.output();
        final SyntaxKind whitespace = MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE);
        final SyntaxKind comment = MiniCpp.KINDS.kind(MiniCpp.Kind.BLOCK_COMMENT);
        final TokenBuffer first = output.toTokenBuffer(whitespace);
        final TokenBuffer repeated = output.toTokenBuffer(whitespace);
        final TokenBuffer alternate = output.toTokenBuffer(comment);

        assertAll(
                () -> assertThat(first).isSameAs(repeated),
                () -> assertThat(alternate).isNotSameAs(first),
                () -> assertThat(alternate.unit()).isSameAs(first.unit()),
                () -> assertThat(first.unit().text().asString()).isEqualTo("a b\n( 2 )"),
                () -> assertThat(first.unit().origin())
                        .isInstanceOfSatisfying(SourceOrigin.Expanded.class,
                                origin -> assertThat(origin.kind()).isEqualTo(ExpansionKind.PREPROCESSED_OUTPUT)),
                () -> assertSignificantContract(output, first),
                () -> assertSignificantContract(output, alternate));
    }

    @Test
    @DisplayName("non-contiguous minus tokens receive a separator before relexing")
    void preventsAccidentalTokenMerging() {
        final ExpandedTokens output = MiniCpp.run(
                "F(-1)", MiniCpp.table("F(x) -x")).output();
        final TokenBuffer buffer = output.toTokenBuffer(
                MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE));

        assertAll(
                () -> assertThat(MiniCpp.spellings(output)).isEqualTo("- - 1"),
                () -> assertThat(buffer.unit().text().asString()).isEqualTo("- -1"),
                () -> assertSignificantContract(output, buffer));
    }

    @Test
    @DisplayName("separator insertion points map to the preceding source token")
    void anchorsSeparatorsAtPrecedingOutputLocations() {
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder(), "#define E\nint v = E;\n", Map.of());
        final TokenBuffer buffer = run.output().toTokenBuffer(
                MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE));
        final SegmentMap segments = Objects.requireNonNull(buffer.unit().segments(), "segments");
        final int separatorSegment = segments.indexAt(7);
        final Span insertion = buffer.unit().span(7, 7);
        final Diagnostic diagnostic = Diagnostic.error(insertion, "expected expression");
        final String rendered = HumanRenderer.builder().footer(false).build().renderToString(
                DiagnosticList.of(List.of(diagnostic)), run.root().map());

        assertAll(
                () -> assertThat(buffer.unit().text().asString()).isEqualTo("int v = ;"),
                () -> assertThat(segments.origin(separatorSegment)).isEqualTo(run.root().span(17, 17)),
                () -> assertThat(rendered).contains(" --> main.c:2:8"),
                () -> assertThat(rendered).doesNotContain(" --> main.c:1:1"));
    }

    @Test
    @DisplayName("root lexer diagnostics are reattached once to materialized buffers")
    void reattachesLexerDiagnosticsOnce() {
        final MiniCpp.Run run = MiniCpp.run(
                "IGN(\"oops\n) z", MiniCpp.table("IGN(x)"));
        final ExpandedTokens output = run.output();
        final TokenBuffer buffer = output.toTokenBuffer(
                MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE));
        final Diagnostics directDiagnostics = Diagnostics.create();
        final Diagnostics bufferDiagnostics = Diagnostics.create();
        Parser.create(output, ParseOptions.defaults(), directDiagnostics);
        Parser.create(buffer, ParseOptions.defaults(), bufferDiagnostics);

        assertAll(
                () -> assertThat(output.diagnostics()).hasSize(1),
                () -> assertThat(buffer.diagnostics()).containsExactlyElementsOf(output.diagnostics()),
                () -> assertThat(buffer.diagnostics().stream()
                        .map(diagnostic -> diagnostic.code().id()))
                        .containsExactly(output.diagnostics().getFirst().code().id()),
                () -> assertThat(directDiagnostics.snapshot().all())
                        .containsExactlyElementsOf(output.diagnostics()),
                () -> assertThat(bufferDiagnostics.snapshot().all())
                        .containsExactlyElementsOf(output.diagnostics()));
    }

    @Test
    @DisplayName("separator validation and cancellation leave completed caches untouched")
    void validatesSeparatorAndCancellation() {
        final ExpandedTokens output = MiniCpp.run("F(a)", MiniCpp.table("F(x) x")).output();
        final SyntaxKind whitespace = MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE);
        final int unitsBefore = output.sources().units().size();
        final CancellationSource cancelled = CancellationSource.create();
        cancelled.cancel();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> output.toTokenBuffer(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.NUMBER))),
                () -> assertThatExceptionOfType(CancelledException.class).isThrownBy(() -> output.toTokenBuffer(
                        whitespace, cancelled.token())),
                () -> assertThat(output.sources().units()).hasSize(unitsBefore));

        final TokenBuffer completed = output.toTokenBuffer(whitespace);
        assertAll(
                () -> assertThat(output.sources().units()).hasSize(unitsBefore + 1),
                () -> assertThat(output.toTokenBuffer(whitespace)).isSameAs(completed));
    }

    /**
     * Verifies significant kind order and adjacency against an expanded output.
     *
     * @param output expanded rows including EOF
     * @param buffer materialized lossless token buffer
     */
    private static void assertSignificantContract(@NotNull final ExpandedTokens output,
            @NotNull final TokenBuffer buffer) {
        final List<Integer> significant = significantIndices(buffer);
        assertThat(significant).hasSize(output.size());
        for (int index = 0; index < output.size(); index++) {
            final int bufferIndex = significant.get(index);
            assertThat(buffer.kindId(bufferIndex)).isEqualTo(output.kindId(index));
            if (index + 1 < output.size() - 1) {
                assertThat(buffer.flags(bufferIndex) & TokenFlags.JOINT_WITH_NEXT)
                        .as("JOINT_WITH_NEXT at output index %s", index)
                        .isEqualTo(output.flags(index) & TokenFlags.JOINT_WITH_NEXT);
            }
        }
    }

    /**
     * Returns non-trivia token indices including EOF.
     *
     * @param buffer lossless token buffer
     * @return ordered significant and EOF indices
     */
    @NotNull
    private static List<Integer> significantIndices(@NotNull final TokenBuffer buffer) {
        final ArrayList<Integer> result = new ArrayList<>();
        for (int index = 0; index < buffer.size(); index++) {
            if (!buffer.kind(index).isTrivia()) {
                result.add(index);
            }
        }
        return List.copyOf(result);
    }
}
