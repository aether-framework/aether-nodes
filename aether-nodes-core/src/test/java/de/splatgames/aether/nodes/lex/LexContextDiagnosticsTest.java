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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies lexer-context diagnostic ordering, anchoring, severity and flood bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LexContextDiagnosticsTest {

    @Test
    @DisplayName("token-wide error materializes after scanning and covers the finished token")
    void anchorsFinishedToken() {
        final LexContext context = context("abc");
        context.advance();
        context.error(LexCodes.MALFORMED_NUMBER, Message.text("bad number"));
        context.advance(2);

        final Diagnostic diagnostic = context.completedDiagnostics().getFirst();
        assertAll(
                () -> assertThat(diagnostic.severity()).isSameAs(Severity.ERROR),
                () -> assertThat(diagnostic.code()).isSameAs(LexCodes.MALFORMED_NUMBER),
                () -> assertThat(diagnostic.anchorSpan().start()).isZero(),
                () -> assertThat(diagnostic.anchorSpan().end()).isEqualTo(3));
    }

    @Test
    @DisplayName("explicit error and warning ranges override code severity and may lie outside the token")
    void anchorsExplicitRanges() {
        final LexContext context = context("abcdef");
        context.advance();
        context.error(LexCodes.TEXT_FLOW_CONTROL, Message.text("forced error"), 2, 4);
        context.warning(LexCodes.MALFORMED_NUMBER, Message.text("forced warning"), 4, 6);

        final List<Diagnostic> diagnostics = context.completedDiagnostics();
        assertAll(
                () -> assertThat(diagnostics).extracting(Diagnostic::severity)
                        .containsExactly(Severity.ERROR, Severity.WARNING),
                () -> assertThat(diagnostics.get(0).anchorSpan().start()).isEqualTo(2),
                () -> assertThat(diagnostics.get(0).anchorSpan().end()).isEqualTo(4),
                () -> assertThat(diagnostics.get(1).anchorSpan().start()).isEqualTo(4),
                () -> assertThat(diagnostics.get(1).anchorSpan().end()).isEqualTo(6));
    }

    @Test
    @DisplayName("prepared diagnostics retain labels and call ordering")
    void reportsPreparedDiagnostic() {
        final LexContext context = context("abc");
        final Diagnostic first = Diagnostic.builder(Severity.WARNING, Message.text("first"))
                .primary(context.unit().span(0, 1), "one")
                .build();
        final Diagnostic second = Diagnostic.builder(Severity.ERROR, Message.text("second"))
                .primary(context.unit().span(1, 2), "two")
                .secondary(context.unit().span(2, 3), "three")
                .build();

        context.report(first);
        context.report(second);

        assertThat(context.completedDiagnostics()).containsExactly(first, second);
    }

    @Test
    @DisplayName("one scan retains exactly the first sixty-four diagnostics")
    void boundsDiagnosticFlood() {
        final LexContext context = context("x");
        for (int index = 0; index < 100; index++) {
            context.error(LexCodes.MALFORMED_NUMBER, Message.text("diagnostic " + index));
        }
        context.advance();

        final List<Diagnostic> diagnostics = context.completedDiagnostics();
        assertAll(
                () -> assertThat(diagnostics).hasSize(64),
                () -> assertThat(diagnostics.getFirst().message().toPlainString()).isEqualTo("diagnostic 0"),
                () -> assertThat(diagnostics.getLast().message().toPlainString()).isEqualTo("diagnostic 63"));
    }

    @Test
    @DisplayName("text-flow checks report the first control once with source and custom construct names")
    void checksTextFlowControl() {
        final String text = "a" + Character.toString(0x202E) + "b" + Character.toString(0x2066) + "c";
        final LexContext source = context(text);
        source.advance(text.length());
        source.checkTextFlowControl();
        source.checkTextFlowControl();

        final LexContext comment = context(text);
        comment.advance(text.length());
        comment.checkTextFlowControl("comment");

        final Diagnostic sourceDiagnostic = source.completedDiagnostics().getFirst();
        final Diagnostic commentDiagnostic = comment.completedDiagnostics().getFirst();
        assertAll(
                () -> assertThat(source.completedDiagnostics()).hasSize(1),
                () -> assertThat(sourceDiagnostic.code()).isSameAs(LexCodes.TEXT_FLOW_CONTROL),
                () -> assertThat(sourceDiagnostic.anchorSpan().start()).isEqualTo(1),
                () -> assertThat(sourceDiagnostic.anchorSpan().end()).isEqualTo(2),
                () -> assertThat(sourceDiagnostic.message().toPlainString())
                        .isEqualTo("text-flow control character `U+202E` in source"),
                () -> assertThat(commentDiagnostic.message().toPlainString())
                        .isEqualTo("text-flow control character `U+202E` in comment"));
    }

    @Test
    @DisplayName("a later text-flow check still inspects source after an earlier empty check")
    void checksTextFlowControlAfterEmptyCheck() {
        final LexContext context = context("x" + Character.toString(0x202E) + "y");

        context.checkTextFlowControl("comment");
        context.advance(3);
        context.checkTextFlowControl("comment");

        assertAll(
                () -> assertThat(context.completedDiagnostics()).hasSize(1),
                () -> assertThat(context.completedDiagnostics().getFirst().code())
                        .isSameAs(LexCodes.TEXT_FLOW_CONTROL),
                () -> assertThat(context.completedDiagnostics().getFirst().anchorSpan().start()).isEqualTo(1),
                () -> assertThat(context.completedDiagnostics().getFirst().anchorSpan().end()).isEqualTo(2));
    }

    @Test
    @DisplayName("text-flow checks produce nothing for ordinary source")
    void ignoresOrdinaryText() {
        final LexContext context = context("ordinary");
        context.advance(8);

        context.checkTextFlowControl();

        assertThat(context.completedDiagnostics()).isEmpty();
    }

    @Test
    @DisplayName("explicit spans reject reversed and out-of-unit endpoints")
    void validatesExplicitSpans() {
        final LexContext context = context("abc");

        assertAll(
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> context.error(
                        LexCodes.MALFORMED_NUMBER, Message.text("bad"), 2, 1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> context.warning(
                        LexCodes.MALFORMED_NUMBER, Message.text("bad"), 0, 4)));
    }

    @Test
    @DisplayName("diagnostic methods reject null reference arguments")
    void rejectsNulls() {
        final LexContext context = context("abc");
        final Message message = Message.text("bad");

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> context.error(null, message))
                        .withMessage("code"),
                () -> assertThatNullPointerException().isThrownBy(() -> context.error(
                        LexCodes.MALFORMED_NUMBER, null)).withMessage("message"),
                () -> assertThatNullPointerException().isThrownBy(() -> context.error(null, message, 0, 1))
                        .withMessage("code"),
                () -> assertThatNullPointerException().isThrownBy(() -> context.warning(
                        LexCodes.MALFORMED_NUMBER, null, 0, 1)).withMessage("message"),
                () -> assertThatNullPointerException().isThrownBy(() -> context.report(null))
                        .withMessage("diagnostic"),
                () -> assertThatNullPointerException().isThrownBy(() -> context.checkTextFlowControl(null))
                        .withMessage("construct"));
    }

    /**
     * Creates and begins one direct context over complete source text.
     *
     * @param text the complete source string
     * @return the active context
     */
    @NotNull
    private static LexContext context(@NotNull final String text) {
        final LexContext context = new LexContext(TestLexers.unit(text), LexKind.KINDS.vocabulary(), 0,
                text.length(), TestLexers.baseModes(), LexOptions.DEFAULT_MAX_MODE_DEPTH, Cancellation.NONE);
        context.begin(0, 100);
        return context;
    }
}
