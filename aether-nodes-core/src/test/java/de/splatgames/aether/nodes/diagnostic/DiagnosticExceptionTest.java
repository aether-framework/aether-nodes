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

package de.splatgames.aether.nodes.diagnostic;

import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies eager boundary messages, raw fallbacks, suffixes and subclass construction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticExceptionTest {

    @Test
    @DisplayName("known source locations use one-based code-point line and column")
    void formatsKnownSourceLocation() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("input.sig", "abcdef"));
        final DiagnosticCode code = CodeSpace.numeric("MC").build()
                .declare("MC2004", Severity.ERROR, "expected type");
        final Diagnostic diagnostic = Diagnostic.builder(code, Message.text("expected a type"))
                .primary(unit.span(5, 6), null).build();
        final DiagnosticException exception = DiagnosticException.of(
                DiagnosticList.of(List.of(diagnostic)), unit.map());
        unit.map().sweep(root -> false);

        assertThat(exception.getMessage()).isEqualTo("input.sig:1:6: error[MC2004]: expected a type");
    }

    @Test
    @DisplayName("absent source maps use raw span locations")
    void formatsRawSpanWithoutSources() {
        final Diagnostic diagnostic = Diagnostic.error(Span.of(0, 5, 6), "expected a type");

        assertThat(DiagnosticException.of(DiagnosticList.of(List.of(diagnostic)), null).getMessage())
                .isEqualTo("(#0 5..6): error: expected a type");
    }

    @Test
    @DisplayName("swept units use raw span locations without dereferencing removed data")
    void formatsRawSpanForSweptUnit() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("gone.sig", "abcdef"));
        final Diagnostic diagnostic = Diagnostic.error(unit.span(2, 3), "gone");
        unit.map().sweep(root -> false);

        assertThat(DiagnosticException.of(DiagnosticList.of(List.of(diagnostic)), unit.map()).getMessage())
                .isEqualTo("(#0 2..3): error: gone");
    }

    @Test
    @DisplayName("out-of-range anchor starts use raw spans instead of calling the line map")
    void formatsRawSpanForOutOfRangeStart() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("short.sig", "abc"));
        final Diagnostic diagnostic = Diagnostic.error(Span.of(unit.id(), 5, 6), "past end");

        assertThat(DiagnosticException.of(DiagnosticList.of(List.of(diagnostic)), unit.map()).getMessage())
                .isEqualTo("(#0 5..6): error: past end");
    }

    @Test
    @DisplayName("first error wins and remaining error suffix uses singular and plural forms")
    void countsRemainingErrors() {
        final Diagnostic warning = Diagnostic.builder(Severity.WARNING, Message.text("warning")).build();
        final Diagnostic firstError = Diagnostic.builder(Severity.ERROR, Message.text("first")).build();
        final Diagnostic secondError = Diagnostic.builder(Severity.BUG, Message.text("second")).build();
        final Diagnostic thirdError = Diagnostic.builder(Severity.ERROR, Message.text("third")).build();

        assertAll(
                () -> assertThat(DiagnosticException.of(
                        DiagnosticList.of(List.of(warning, firstError, secondError)), null).getMessage())
                        .isEqualTo("error: first (and 1 more error)"),
                () -> assertThat(DiagnosticException.of(
                        DiagnosticList.of(List.of(firstError, secondError, thirdError)), null).getMessage())
                        .isEqualTo("error: first (and 2 more errors)"),
                () -> assertThat(DiagnosticException.of(
                        DiagnosticList.of(List.of(firstError)), null).getMessage()).isEqualTo("error: first"));
    }

    @Test
    @DisplayName("warning-only direct exceptions count remaining diagnostics")
    void countsRemainingNonErrors() {
        final Diagnostic first = Diagnostic.builder(Severity.WARNING, Message.text("first")).build();
        final Diagnostic second = Diagnostic.builder(Severity.INFO, Message.text("second")).build();

        assertThat(DiagnosticException.of(DiagnosticList.of(List.of(first, second)), null).getMessage())
                .isEqualTo("warning: first (and 1 more diagnostic)");
    }

    @Test
    @DisplayName("headline line breaks collapse and long text is bounded without splitting surrogates")
    void normalizesHeadline() {
        final Diagnostic multiline = Diagnostic.builder(Severity.ERROR, Message.text("first\r\nsecond\rthird\nfourth"))
                .build();
        final String longText = "x".repeat(508) + "😀" + "y".repeat(100);
        final Diagnostic longDiagnostic = Diagnostic.builder(Severity.ERROR, Message.text(longText)).build();
        final String longMessage = DiagnosticException.of(
                DiagnosticList.of(List.of(longDiagnostic)), null).getMessage();

        assertAll(
                () -> assertThat(DiagnosticException.of(
                        DiagnosticList.of(List.of(multiline)), null).getMessage())
                        .isEqualTo("error: first second third fourth"),
                () -> assertThat(longMessage).endsWith("...").hasSize(518),
                () -> assertThat(Character.isHighSurrogate(longMessage.charAt(longMessage.length() - 4))).isFalse());
    }

    @Test
    @DisplayName("empty lists have a stable non-null message")
    void formatsEmptyList() {
        assertThat(DiagnosticException.of(DiagnosticList.empty(), null).getMessage())
                .isEqualTo("compilation failed without diagnostics");
    }

    @Test
    @DisplayName("ordinary exceptions retain diagnostics stack traces causes and subclass behavior")
    void retainsBoundaryState() {
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(
                Diagnostic.builder(Severity.ERROR, Message.text("failed")).build()));
        final IllegalStateException cause = new IllegalStateException("cause");
        final TestDiagnosticException exception = new TestDiagnosticException(diagnostics, null, cause);

        assertAll(
                () -> assertThat(exception.diagnostics()).isSameAs(diagnostics),
                () -> assertThat(exception.getMessage()).isEqualTo("error: failed"),
                () -> assertThat(exception.getCause()).isSameAs(cause),
                () -> assertThat(exception.getStackTrace()).isNotEmpty(),
                () -> assertThat(exception.getMessage()).isSameAs(exception.getMessage()),
                () -> assertThatNullPointerException().isThrownBy(() -> DiagnosticException.of(null, null))
                        .withMessage("diagnostics"));
    }

    /**
     * Exposes the protected cause constructor for its subclass contract test.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestDiagnosticException extends DiagnosticException {

        /**
         * Serialization id for the local test subtype.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates a test subtype carrying the supplied cause.
         *
         * @param diagnostics the diagnostics to retain
         * @param sources the optional source map
         * @param cause the optional cause
         */
        private TestDiagnosticException(@NotNull final DiagnosticList diagnostics,
                                        @Nullable final SourceMap sources, @Nullable final Throwable cause) {
            super(diagnostics, sources, cause);
        }
    }
}
