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
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.render.ColorMode;
import de.splatgames.aether.nodes.diagnostic.render.HumanLayout;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.diagnostic.report.Speculation;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ExpansionLayout;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies diagnostic structural, proof and renderer invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticInvariantsTest {

    @Test
    @DisplayName("accepts well-formed diagnostics, proofs and renderings")
    void acceptsWellFormedInputs() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "abc\n"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(0, 1), "failure");
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(diagnostic));
        final Diagnostics collector = Diagnostics.create();
        final ErrorReported proof = collector.error("failure");

        assertThatCode(() -> DiagnosticInvariants.assertWellFormed(diagnostics, sources))
                .doesNotThrowAnyException();
        assertThatCode(() -> DiagnosticInvariants.assertProofsVouched(collector, List.of(proof)))
                .doesNotThrowAnyException();
        assertThatCode(() -> DiagnosticInvariants.assertRenderable(diagnostics, sources))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("reports unknown units and out-of-range spans without throwing a test error")
    void reportsUnknownAndOutOfRangeSpans() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "abc"));
        final Diagnostic unknown = Diagnostic.error(Span.of(SourceId.of(99), 0, 1), "unknown");
        final Diagnostic longSpan = Diagnostic.error(Span.of(unit.id(), 0, 4), "long");

        assertThatThrownBy(() -> DiagnosticInvariants.assertWellFormed(
                DiagnosticList.of(List.of(unknown, longSpan)), sources))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("#0 unknown-unit")
                .hasMessageContaining("#1 span-out-of-range")
                .hasMessageContaining("unit length 3");
    }

    @Test
    @DisplayName("reports boundaries that split surrogate and CRLF pairs")
    void reportsSplitBoundaries() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "😀\r\nx"));
        final Diagnostic surrogate = Diagnostic.error(unit.span(1, 2), "surrogate");
        final Diagnostic crlf = Diagnostic.error(unit.span(2, 3), "crlf");

        assertThatThrownBy(() -> DiagnosticInvariants.assertWellFormed(
                DiagnosticList.of(List.of(surrogate, crlf)), sources))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("#0 surrogate-split")
                .hasMessageContaining("offset 1")
                .hasMessageContaining("#1 crlf-split")
                .hasMessageContaining("offset 3");
    }

    @Test
    @DisplayName("reports a virtual expansion whose text is not materialized")
    void reportsUnmaterializedUnit() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("/main", "x"));
        final SourceUnit virtual = sources.beginExpansion(root.span(), "virtual", ExpansionKind.OBJECT_MACRO)
                .layout(ExpansionLayout.VIRTUAL)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        final Diagnostic diagnostic = Diagnostic.error(virtual.span(), "unmaterialized");

        assertThatThrownBy(() -> DiagnosticInvariants.assertWellFormed(
                DiagnosticList.of(List.of(diagnostic)), sources))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("unmaterialized-unit")
                .hasMessageContaining("virtual");
        assertThat(virtual.isMaterialized()).isFalse();
    }

    @Test
    @DisplayName("keeps defensive rules for constraints already enforced by the core model")
    void documentsCoreEnforcedDefensiveRules() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "abc"));

        assertThatIllegalArgumentException().isThrownBy(() -> Diagnostic.builder(
                Severity.ERROR, Message.text("missing primary")).secondary(unit.span(0, 1), "support").build())
                .withMessage("a diagnostic with labels requires a primary label");
        final Suggestion sorted = Suggestion.of(Message.text("ordered"), Applicability.MAYBE_INCORRECT,
                List.of(new TextEdit(unit.span(2, 3), "z"), new TextEdit(unit.span(0, 1), "x")));

        assertThat(sorted.edits()).containsExactly(
                new TextEdit(unit.span(0, 1), "x"), new TextEdit(unit.span(2, 3), "z"));
    }

    @Test
    @DisplayName("reports an unmappable machine-applicable suggestion")
    void reportsUnmappableMachineFix() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit synthetic = sources.addSynthetic(SourceText.of("<generated>", "abc"), "generated", null);
        final Suggestion suggestion = Suggestion.of(Message.text("fix"), Applicability.MACHINE_APPLICABLE,
                List.of(new TextEdit(synthetic.span(0, 1), "x")));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("failure"))
                .suggest(suggestion).build();

        assertThatThrownBy(() -> DiagnosticInvariants.assertWellFormed(
                DiagnosticList.of(List.of(diagnostic)), sources))
                .isInstanceOf(AssertionError.class).hasMessageContaining("fix-unmappable")
                .hasMessageContaining("fix");
    }

    @Test
    @DisplayName("caps a structural violation report")
    void capsViolationReport() {
        final SourceMap sources = SourceMap.create();
        final List<Diagnostic> diagnostics = new ArrayList<>();
        for (int index = 0; index < DiagnosticInvariants.MAX_REPORTED_VIOLATIONS + 5; index++) {
            diagnostics.add(Diagnostic.error(Span.of(SourceId.of(1_000 + index), 0, 1), "failure"));
        }

        assertThatThrownBy(() -> DiagnosticInvariants.assertWellFormed(
                DiagnosticList.of(diagnostics), sources))
                .isInstanceOf(AssertionError.class).hasMessageContaining("... and 5 more");
    }

    @Test
    @DisplayName("rejects discarded and foreign error proofs by position")
    void rejectsUnvouchedProofs() {
        final Diagnostics collector = Diagnostics.create();
        final Speculation speculation = collector.speculate();
        final ErrorReported discarded = collector.error("discarded");
        speculation.close();
        final Diagnostics foreign = Diagnostics.create();
        final ErrorReported foreignProof = foreign.error("foreign");

        assertThatThrownBy(() -> DiagnosticInvariants.assertProofsVouched(
                collector, List.of(discarded, foreignProof)))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("proof #0")
                .hasMessageContaining("proof #1");
    }

    @Test
    @DisplayName("propagates joined-child proof misuse")
    void propagatesJoinedChildMisuse() {
        final Diagnostics parent = Diagnostics.create();
        final Diagnostics child = parent.fork();
        final ErrorReported proof = child.error("child");
        parent.join(child);

        assertThatIllegalStateException().isThrownBy(() ->
                DiagnosticInvariants.assertProofsVouched(child, List.of(proof)))
                .withMessageContaining("joined");
    }

    @Test
    @DisplayName("reports the stable human-renderer internal failure marker")
    void reportsHumanRendererInternalFailureMarker() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "abc"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(0, 1), "failure");
        final HumanRenderer failing = HumanRenderer.builder().color(ColorMode.ALWAYS)
                .palette(role -> "31m")
                .footer(false)
                .build();
        final HumanRenderer prose = HumanRenderer.forTesting().toBuilder().layout(HumanLayout.PROSE).build();

        assertThatThrownBy(() -> DiagnosticInvariants.assertRenderable(
                DiagnosticList.of(List.of(diagnostic)), sources, failing, prose))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("human: output contains internal error[AN1120]: failed to render a diagnostic: ");
    }

    @Test
    @DisplayName("collects assertion failures from supplied human renderers")
    void collectsRendererAssertionFailures() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "abc"));
        final DiagnosticList diagnostics = DiagnosticList.of(
                List.of(Diagnostic.error(unit.span(0, 1), "failure")));
        final HumanRenderer human = failingRenderer("human callback");
        final HumanRenderer prose = failingRenderer("prose callback");

        assertThatThrownBy(() -> DiagnosticInvariants.assertRenderable(diagnostics, sources, human, prose))
                .isInstanceOf(AssertionError.class)
                .hasMessageStartingWith("diagnostic renderers are not well formed:\n")
                .hasMessageContaining("human: java.lang.AssertionError: human callback")
                .hasMessageContaining("prose: java.lang.AssertionError: prose callback");
    }

    /**
     * Creates a renderer whose palette reports a caller-controlled assertion failure.
     *
     * @param message assertion message
     * @return renderer that fails when it writes a styled role
     */
    @NotNull
    private static HumanRenderer failingRenderer(@NotNull final String message) {
        return HumanRenderer.builder().color(ColorMode.ALWAYS)
                .palette(role -> {
                    throw new AssertionError(message);
                })
                .footer(false)
                .build();
    }

    @Test
    @DisplayName("renderers degrade an out-of-range span without failing the invariant")
    void renderersDegradeOutOfRangeSpan() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("/main", "abc"));
        final Diagnostic diagnostic = Diagnostic.error(Span.of(unit.id(), 0, 999), "failure");

        assertThatCode(() -> DiagnosticInvariants.assertRenderable(
                DiagnosticList.of(List.of(diagnostic)), sources)).doesNotThrowAnyException();
    }
}
