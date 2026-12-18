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
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies token slices, synthetic EOF boundaries and diagnostic filtering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenBufferSliceTest {

    @Test
    @DisplayName("non-EOF range maps included tokens and appends one synthetic EOF")
    void appendsSyntheticEof() {
        final TokenBuffer buffer = sample();
        final TokenInput slice = buffer.slice(2, 5);

        assertAll(
                () -> assertThat(slice.size()).isEqualTo(4),
                () -> assertThat(slice.kind(0)).isSameAs(buffer.kind(2)),
                () -> assertThat(slice.kind(2)).isSameAs(buffer.kind(4)),
                () -> assertThat(slice.kind(3)).isSameAs(kind(LexKind.EOF)),
                () -> assertThat(slice.kindId(3)).isEqualTo(kind(LexKind.EOF).id()),
                () -> assertThat(slice.start(3)).isEqualTo(5),
                () -> assertThat(slice.end(3)).isEqualTo(5),
                () -> assertThat(slice.text(3)).isEmpty(),
                () -> assertThat(slice.textEquals(3, "")).isTrue(),
                () -> assertThat(slice.flags(3)).isZero(),
                () -> assertThat(slice.unitId(3)).isEqualTo(buffer.unit().index()),
                () -> assertThat(slice.isContiguous()).isTrue(),
                () -> assertThat(slice).hasToString("TokenSlice[unit=0, tokens=4, 2..5]"));
    }

    @Test
    @DisplayName("full-range slice retains the existing EOF without appending a duplicate")
    void retainsExistingEof() {
        final TokenBuffer buffer = sample();
        final TokenInput slice = buffer.slice(0, buffer.size());

        assertAll(
                () -> assertThat(slice.size()).isEqualTo(buffer.size()),
                () -> assertThat(slice.kind(slice.size() - 1)).isSameAs(kind(LexKind.EOF)),
                () -> assertThat(slice.start(slice.size() - 1)).isEqualTo(buffer.endOffset()));
    }

    @Test
    @DisplayName("empty slices contain one EOF at their selected boundary")
    void createsEofForEmptySlices() {
        final TokenBuffer buffer = sample();
        final TokenInput middle = buffer.slice(3, 3);
        final TokenInput end = buffer.slice(buffer.size(), buffer.size());

        assertAll(
                () -> assertThat(middle.size()).isEqualTo(1),
                () -> assertThat(middle.kind(0)).isSameAs(kind(LexKind.EOF)),
                () -> assertThat(middle.start(0)).isEqualTo(buffer.start(3)),
                () -> assertThat(middle.end(0)).isEqualTo(buffer.start(3)),
                () -> assertThat(end.size()).isEqualTo(1),
                () -> assertThat(end.start(0)).isEqualTo(buffer.endOffset()),
                () -> assertThat(end.end(0)).isEqualTo(buffer.endOffset()));
    }

    @Test
    @DisplayName("slice diagnostics include only selected tokens in attachment order")
    void filtersDiagnostics() {
        final Diagnostic excluded = diagnostic("excluded");
        final Diagnostic first = diagnostic("first");
        final Diagnostic second = diagnostic("second");
        final TokenBuffer buffer = builder("a b+c")
                .add(kind(LexKind.IDENT), 0, 0)
                .add(kind(LexKind.WHITESPACE), 1, 0).diagnostic(excluded)
                .add(kind(LexKind.IDENT), 2, 0).diagnostic(first)
                .add(kind(LexKind.PLUS), 3, 0)
                .add(kind(LexKind.IDENT), 4, 0).diagnostic(second)
                .build(5);
        final TokenInput slice = buffer.slice(2, 5);

        assertThat(slice.diagnostics()).containsExactly(first, second).isUnmodifiable();
    }

    @Test
    @DisplayName("slice validates ordered index boundaries")
    void rejectsInvalidRanges() {
        final TokenBuffer buffer = sample();

        assertAll(
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> buffer.slice(-1, 2)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> buffer.slice(2, 1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> buffer.slice(0, buffer.size() + 1)));
    }

    @Test
    @DisplayName("slice accessors validate indices and expected text nullability")
    void validatesAccessorArguments() {
        final TokenInput slice = sample().slice(2, 3);

        assertAll(
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> slice.kind(-1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> slice.flags(2)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> slice.unitId(2)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> slice.start(2)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> slice.end(2)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> slice.text(2)),
                () -> assertThatNullPointerException().isThrownBy(() -> slice.textEquals(0, null))
                        .withMessage("expected"));
    }

    /**
     * Builds the common five-token buffer plus EOF.
     *
     * @return the immutable sample
     */
    @NotNull
    private static TokenBuffer sample() {
        return builder("a b+c")
                .add(kind(LexKind.IDENT), 0, 0)
                .add(kind(LexKind.WHITESPACE), 1, 0)
                .add(kind(LexKind.IDENT), 2, 0)
                .add(kind(LexKind.PLUS), 3, 0)
                .add(kind(LexKind.IDENT), 4, 0)
                .build(5);
    }

    /**
     * Creates a builder over standalone source text.
     *
     * @param text the complete source text
     * @return the empty builder
     */
    @NotNull
    private static TokenBuffer.Builder builder(@NotNull final String text) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("slice.lex", text));
        return TokenBuffer.builder(unit, LexKind.KINDS.vocabulary());
    }

    /**
     * Creates a locationless test diagnostic.
     *
     * @param message the literal headline
     * @return the immutable diagnostic
     */
    @NotNull
    private static Diagnostic diagnostic(@NotNull final String message) {
        return Diagnostic.builder(Severity.ERROR, Message.text(message)).build();
    }

    /**
     * Resolves a test kind declaration.
     *
     * @param declaration the declaration
     * @return the registered kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final LexKind declaration) {
        return LexKind.KINDS.kind(declaration);
    }
}
