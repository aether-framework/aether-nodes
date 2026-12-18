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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.SuggestionStyle;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies complete and identity-preserving diagnostic span re-anchoring.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticShiftTest {

    @Test
    @DisplayName("label spans move while labels in other units retain identity")
    void shiftsLabelSpans() {
        final SourceId from = SourceId.of(0);
        final SourceId other = SourceId.of(2);
        final Label primary = Label.primary(Span.of(from, 1, 3), "move");
        final Label unchanged = Label.secondary(Span.of(other, 4, 5), "stay");
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("problem"))
                .label(primary)
                .label(unchanged)
                .build();

        final Diagnostic shifted = DiagnosticShift.shifted(diagnostic, from, SourceId.of(1), 4);

        assertAll(
                () -> assertThat(shifted).isNotSameAs(diagnostic),
                () -> assertThat(shifted.labels().get(0).span()).isEqualTo(Span.of(1, 5, 7)),
                () -> assertThat(shifted.labels().get(1)).isSameAs(unchanged));
    }

    @Test
    @DisplayName("note label spans move without changing the note message or kind")
    void shiftsNoteLabelSpans() {
        final SourceId from = SourceId.of(0);
        final Message noteMessage = Message.text("because");
        final Note note = Note.of(NoteKind.HELP, noteMessage,
                List.of(Label.secondary(Span.of(from, 3, 4), "here")));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("problem"))
                .child(note)
                .build();

        final Diagnostic shifted = DiagnosticShift.shifted(diagnostic, from, SourceId.of(1), 2);

        assertAll(
                () -> assertThat(shifted.notes().getFirst()).isNotSameAs(note),
                () -> assertThat(shifted.notes().getFirst().kind()).isSameAs(NoteKind.HELP),
                () -> assertThat(shifted.notes().getFirst().message()).isSameAs(noteMessage),
                () -> assertThat(shifted.notes().getFirst().labels().getFirst().span())
                        .isEqualTo(Span.of(1, 5, 6)));
    }

    @Test
    @DisplayName("suggestion edit spans move while applicability and style survive")
    void shiftsSuggestionEditSpans() {
        final SourceId from = SourceId.of(0);
        final Message suggestionMessage = Message.text("replace it");
        final Suggestion suggestion = Suggestion.of(suggestionMessage, Applicability.MACHINE_APPLICABLE,
                List.of(TextEdit.replace(Span.of(from, 2, 4), "ok"))).withStyle(SuggestionStyle.DIFF);
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("problem"))
                .suggest(suggestion)
                .build();

        final Diagnostic shifted = DiagnosticShift.shifted(diagnostic, from, SourceId.of(1), 3);
        final Suggestion shiftedSuggestion = shifted.suggestions().getFirst();

        assertAll(
                () -> assertThat(shiftedSuggestion).isNotSameAs(suggestion),
                () -> assertThat(shiftedSuggestion.message()).isSameAs(suggestionMessage),
                () -> assertThat(shiftedSuggestion.applicability()).isSameAs(Applicability.MACHINE_APPLICABLE),
                () -> assertThat(shiftedSuggestion.style()).isSameAs(SuggestionStyle.DIFF),
                () -> assertThat(shiftedSuggestion.edits().getFirst().span()).isEqualTo(Span.of(1, 5, 7)),
                () -> assertThat(shiftedSuggestion.edits().getFirst().replacement()).isEqualTo("ok"));
    }

    @Test
    @DisplayName("located trace frames move and locationless frames retain identity")
    void shiftsTraceFrameSpans() {
        final SourceId from = SourceId.of(0);
        final TraceFrame located = new TraceFrame(Message.text("inner"), Span.of(from, 7, 8));
        final TraceFrame locationless = new TraceFrame(Message.text("outer"), null);
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("problem"))
                .trace(located)
                .trace(locationless)
                .build();

        final Diagnostic shifted = DiagnosticShift.shifted(diagnostic, from, SourceId.of(1), -2);

        assertAll(
                () -> assertThat(shifted.trace().get(0)).isNotSameAs(located),
                () -> assertThat(shifted.trace().get(0).span()).isEqualTo(Span.of(1, 5, 6)),
                () -> assertThat(shifted.trace().get(1)).isSameAs(locationless));
    }

    @Test
    @DisplayName("a diagnostic without a matching span retains identity")
    void preservesIdentityWhenNothingMoves() {
        final Diagnostic locationless = Diagnostic.builder(Severity.INFO, Message.text("information"))
                .note("detail")
                .build();
        final Diagnostic otherUnit = Diagnostic.error(Span.of(2, 0, 1), "other");

        assertAll(
                () -> assertThat(DiagnosticShift.shifted(locationless, SourceId.of(0), SourceId.of(1), 3))
                        .isSameAs(locationless),
                () -> assertThat(DiagnosticShift.shifted(otherUnit, SourceId.of(0), SourceId.of(1), 3))
                        .isSameAs(otherUnit),
                () -> assertThat(DiagnosticShift.shifted(otherUnit, SourceId.of(2), SourceId.of(2), 0))
                        .isSameAs(otherUnit));
    }

    @Test
    @DisplayName("severity code tags payload message and creation site survive rebuilding")
    void preservesAllNonSpanParts() {
        final Message message = Message.text("unterminated");
        final Diagnostic diagnostic = Diagnostic.builder(LexCodes.UNTERMINATED, message)
                .primary(Span.of(0, 1, 2), "opening")
                .tag(DiagnosticTag.DEPRECATED)
                .tag(DiagnosticTag.UNNECESSARY)
                .payload("{\"kind\":\"string\"}")
                .build()
                .withSeverity(Severity.WARNING)
                .withCreationSite("lexer:test");

        final Diagnostic shifted = DiagnosticShift.shifted(
                diagnostic, SourceId.of(0), SourceId.of(1), 4);

        assertAll(
                () -> assertThat(shifted.severity()).isSameAs(Severity.WARNING),
                () -> assertThat(shifted.code()).isSameAs(LexCodes.UNTERMINATED),
                () -> assertThat(shifted.message()).isSameAs(message),
                () -> assertThat(shifted.tags())
                        .containsExactly(DiagnosticTag.UNNECESSARY, DiagnosticTag.DEPRECATED),
                () -> assertThat(shifted.payload()).isEqualTo("{\"kind\":\"string\"}"),
                () -> assertThat(shifted.creationSite()).isEqualTo("lexer:test"));
    }

    @Test
    @DisplayName("retargeting suggestion edits restores unit and offset order")
    void reordersRetargetedSuggestionEdits() {
        final TextEdit moved = TextEdit.replace(Span.of(0, 5, 6), "moved");
        final TextEdit stationary = TextEdit.replace(Span.of(1, 0, 1), "stationary");
        final Suggestion suggestion = Suggestion.of(Message.text("two files"), Applicability.MAYBE_INCORRECT,
                List.of(stationary, moved));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.WARNING, Message.text("problem"))
                .suggest(suggestion)
                .build();

        final Suggestion shifted = DiagnosticShift.shifted(
                diagnostic, SourceId.of(0), SourceId.of(2), 0).suggestions().getFirst();

        assertAll(
                () -> assertThat(shifted.edits()).extracting(TextEdit::replacement)
                        .containsExactly("stationary", "moved"),
                () -> assertThat(shifted.edits()).extracting(TextEdit::span)
                        .containsExactly(Span.of(1, 0, 1), Span.of(2, 5, 6)));
    }

    @Test
    @DisplayName("a span shifted below zero is rejected with the original span")
    void rejectsNegativeShiftedSpan() {
        final Diagnostic diagnostic = Diagnostic.error(Span.of(0, 1, 2), "problem");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> DiagnosticShift.shifted(diagnostic, SourceId.of(0), SourceId.of(1), -2))
                .withMessage("shifting diagnostic span #0:1..2 by -2 leaves the offset range");
    }

    @Test
    @DisplayName("a span shifted beyond the integer range is rejected with the original span")
    void rejectsOverflowingShiftedSpan() {
        final Diagnostic diagnostic = Diagnostic.error(Span.of(0, Integer.MAX_VALUE - 1, Integer.MAX_VALUE),
                "problem");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> DiagnosticShift.shifted(diagnostic, SourceId.of(0), SourceId.of(1), 1))
                .withMessage("shifting diagnostic span #0:2147483646..2147483647 by 1 leaves the offset range");
    }

    @Test
    @DisplayName("edits that overlap after unit retargeting are rejected")
    void rejectsOverlappingRetargetedEdits() {
        final Suggestion suggestion = Suggestion.of(Message.text("conflict"), Applicability.MAYBE_INCORRECT,
                List.of(
                        TextEdit.replace(Span.of(0, 0, 1), "first"),
                        TextEdit.replace(Span.of(1, 0, 1), "second")));
        final Diagnostic diagnostic = Diagnostic.builder(Severity.WARNING, Message.text("problem"))
                .suggest(suggestion)
                .build();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> DiagnosticShift.shifted(diagnostic, SourceId.of(0), SourceId.of(1), 0))
                .withMessageContaining("suggestion edits overlap or conflict");
    }

    @Test
    @DisplayName("null arguments are rejected by parameter name")
    void rejectsNullArguments() {
        final Diagnostic diagnostic = Diagnostic.builder(Severity.INFO, Message.text("information")).build();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DiagnosticShift.shifted(null, SourceId.of(0), SourceId.of(1), 0))
                        .withMessage("diagnostic"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DiagnosticShift.shifted(diagnostic, null, SourceId.of(1), 0))
                        .withMessage("from"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DiagnosticShift.shifted(diagnostic, SourceId.of(0), null, 0))
                        .withMessage("to"));
    }
}
