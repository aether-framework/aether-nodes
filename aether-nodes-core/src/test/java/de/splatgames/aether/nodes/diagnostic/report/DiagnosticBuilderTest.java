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

package de.splatgames.aether.nodes.diagnostic.report;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies registered builder mutation, terminal operations and leak accounting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticBuilderTest {

    @Test
    @DisplayName("every mutator reaches the emitted immutable diagnostic in stable order")
    void emitsEveryAccumulatedPart() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Span anchor = Span.of(0, 1, 2);
        final Span support = Span.of(0, 3, 4);
        final Label label = Label.secondary(support, "support");
        final Note child = Note.help("prepared help");
        final Suggestion suggestion = Suggestion.replace(support, "x", "replace");
        final TraceFrame frame = new TraceFrame(Message.text("frame"), support);
        final DiagnosticBuilder builder = diagnostics.build(Severity.ERROR, anchor, Message.text("headline"));

        final ErrorReported proof = builder
                .primaryLabel(Message.text("primary"))
                .label(label)
                .secondary(support, "secondary")
                .note("note")
                .help("help")
                .note(support, "located")
                .child(child)
                .suggest(suggestion)
                .suggestReplace(anchor, "y", "replace anchor")
                .trace(frame)
                .tag(DiagnosticTag.DEPRECATED)
                .payload("payload")
                .emitError();
        final Diagnostic emitted = diagnostics.snapshot().get(0);

        assertAll(
                () -> assertThat(proof).isNotNull(),
                () -> assertThat(emitted.labels()).containsExactly(
                        Label.primary(anchor, Message.text("primary")), label,
                        Label.secondary(support, "secondary")),
                () -> assertThat(emitted.notes()).hasSize(4),
                () -> assertThat(emitted.suggestions()).hasSize(2),
                () -> assertThat(emitted.trace()).containsExactly(frame),
                () -> assertThat(emitted.tags()).containsExactly(DiagnosticTag.DEPRECATED),
                () -> assertThat(emitted.payload()).isEqualTo("payload"),
                () -> assertThat(builder.toString()).isEqualTo("DiagnosticBuilder[error, consumed]"));
    }

    @Test
    @DisplayName("primaryLabel requires an anchor and leaves the builder usable after rejection")
    void requiresAnchorForPrimaryText() {
        final Diagnostics diagnostics = Diagnostics.create();
        final DiagnosticBuilder builder = diagnostics.build(Severity.WARNING, null, Message.text("warning"));

        assertThatIllegalStateException().isThrownBy(() -> builder.primaryLabel("text"))
                .withMessageContaining("anchor");
        final Diagnostic diagnostic = builder.toDiagnostic();

        assertThat(diagnostic.labels()).isEmpty();
    }

    @Test
    @DisplayName("emitError requires a declared error and does not consume on misuse")
    void validatesDeclaredError() {
        final Diagnostics diagnostics = Diagnostics.create();
        final DiagnosticBuilder builder = diagnostics.build(Severity.WARNING, null, Message.text("warning"));

        assertThatIllegalStateException().isThrownBy(builder::emitError)
                .withMessageContaining("declared ERROR or BUG");
        builder.cancel();

        assertThat(diagnostics.finish()).isEmpty();
    }

    @Test
    @DisplayName("toDiagnostic and cancel consume builders without emission or leak reports")
    void consumesWithoutEmission() {
        final Diagnostics diagnostics = Diagnostics.create();
        final DiagnosticBuilder converted = diagnostics.build(Severity.INFO, null, Message.text("value"));
        final Diagnostic value = converted.toDiagnostic();
        final DiagnosticBuilder cancelled = diagnostics.build(Severity.WARNING, null, Message.text("cancelled"));
        cancelled.cancel();

        assertAll(
                () -> assertThat(value.message()).isEqualTo(Message.text("value")),
                () -> assertThat(diagnostics.finish()).isEmpty(),
                () -> assertThatIllegalStateException().isThrownBy(converted::emit),
                () -> assertThatIllegalStateException().isThrownBy(cancelled::cancel));
    }

    @Test
    @DisplayName("every mutator rejects use after a terminal operation")
    void rejectsUseAfterTerminalOperation() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Span span = Span.of(0, 0, 1);
        final DiagnosticBuilder builder = diagnostics.build(Severity.ERROR, span, Message.text("failed"));
        final ErrorReported proof = builder.emit();

        assertAll(
                () -> assertThat(proof).isNotNull(),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.primaryLabel("x")),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.label(Label.primary(span))),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.secondary(span, "x")),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.note("x")),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.help("x")),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.note(span, "x")),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.child(Note.note("x"))),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.suggest(
                        Suggestion.replace(span, "x", "fix"))),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.trace(
                        new TraceFrame(Message.text("frame"), null))),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.tag(DiagnosticTag.DEPRECATED)),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.payload(null)),
                () -> assertThatIllegalStateException().isThrownBy(builder::emit),
                () -> assertThatIllegalStateException().isThrownBy(builder::toDiagnostic));
    }

    @Test
    @DisplayName("failed immutable validation unregisters the consumed builder")
    void unregistersAfterFailedBuild() {
        final Diagnostics diagnostics = Diagnostics.create();
        final DiagnosticBuilder builder = diagnostics.build(Severity.WARNING, null, Message.text("warning"))
                .secondary(Span.of(0, 1, 2), "support only");

        assertThatIllegalArgumentException().isThrownBy(builder::emit).withMessageContaining("primary");
        final de.splatgames.aether.nodes.diagnostic.DiagnosticList result = diagnostics.finish();

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("decorating callback cannot consume its auto-emitting builder")
    void protectsAutoEmittingBuilder() {
        final Diagnostics diagnostics = Diagnostics.create();
        final Span span = Span.of(0, 0, 1);

        assertThatIllegalStateException().isThrownBy(() -> diagnostics.error(
                span, "error", builder -> {
                    final ErrorReported ignored = builder.emit();
                    assertThat(ignored).isNotNull();
                })).withMessageContaining("owns");

        assertThat(diagnostics.finish()).isEmpty();
    }

    @Test
    @DisplayName("decorating callback failure unregisters its builder and propagates unchanged")
    void unregistersAfterDecoratorFailure() {
        final Diagnostics diagnostics = Diagnostics.create();
        final IllegalArgumentException failure = new IllegalArgumentException("decorate failed");

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> diagnostics.error(
                Span.of(0, 0, 1), "error", builder -> {
                    throw failure;
                })).isSameAs(failure);

        assertThat(diagnostics.finish()).isEmpty();
    }
}
