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

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.RandomAccess;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies token-buffer indexed access, search, views, spans and exact text comparisons.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenBufferTest {

    @Test
    @DisplayName("accessors expose one gap-free source-unit tokenization")
    void exposesStoredColumnsAndDerivedEnds() {
        final SourceUnit unit = unit("a +12");
        final TokenBuffer buffer = TokenBuffer.builder(unit, LexKind.KINDS.vocabulary())
                .add(kind(LexKind.IDENT), 0, TokenFlags.USER_1)
                .add(kind(LexKind.WHITESPACE), 1, 0)
                .add(kind(LexKind.PLUS), 2, 0)
                .add(kind(LexKind.NUMBER), 3, 0)
                .build(5);

        assertAll(
                () -> assertThat(buffer.unit()).isSameAs(unit),
                () -> assertThat(buffer.source()).isSameAs(unit.text()),
                () -> assertThat(buffer.vocabulary()).isSameAs(LexKind.KINDS.vocabulary()),
                () -> assertThat(buffer.startOffset()).isZero(),
                () -> assertThat(buffer.endOffset()).isEqualTo(5),
                () -> assertThat(buffer.size()).isEqualTo(5),
                () -> assertThat(buffer.kind(0)).isSameAs(kind(LexKind.IDENT)),
                () -> assertThat(buffer.kindId(2)).isEqualTo(kind(LexKind.PLUS).id()),
                () -> assertThat(buffer.flags(0)).isEqualTo(TokenFlags.USER_1 | TokenFlags.AT_LINE_START),
                () -> assertThat(buffer.unitId(3)).isEqualTo(unit.index()),
                () -> assertThat(buffer.start(2)).isEqualTo(2),
                () -> assertThat(buffer.end(2)).isEqualTo(3),
                () -> assertThat(buffer.text(3)).isEqualTo("12"),
                () -> assertThat(buffer.isTrivia(1)).isTrue(),
                () -> assertThat(buffer.isContiguous()).isTrue(),
                () -> assertThat(buffer).hasToString("TokenBuffer[unit=0, tokens=5, 0..5]"));
    }

    @Test
    @DisplayName("sub-range buffer maps covered endpoints and rejects offsets outside them")
    void searchesSubRange() {
        final SourceUnit unit = unit("01234abcdefg89012345");
        final TokenBuffer buffer = TokenBuffer.builder(unit, LexKind.KINDS.vocabulary(), 5)
                .add(kind(LexKind.IDENT), 5, 0)
                .add(kind(LexKind.NUMBER), 8, 0)
                .build(12);

        assertAll(
                () -> assertThat(buffer.startOffset()).isEqualTo(5),
                () -> assertThat(buffer.start(0)).isEqualTo(5),
                () -> assertThat(buffer.endOffset()).isEqualTo(12),
                () -> assertThat(buffer.indexAt(5)).isZero(),
                () -> assertThat(buffer.indexAt(7)).isZero(),
                () -> assertThat(buffer.indexAt(8)).isEqualTo(1),
                () -> assertThat(buffer.indexAt(12)).isEqualTo(2),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> buffer.indexAt(4)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> buffer.indexAt(13)));
    }

    @Test
    @DisplayName("index search selects the last token in a duplicate-start run")
    void skipsZeroWidthVirtualTokensAtOffset() {
        final TokenBuffer buffer = builder("a")
                .add(kind(LexKind.INDENT), 0, 0)
                .add(kind(LexKind.INDENT), 0, 0)
                .add(kind(LexKind.IDENT), 0, 0)
                .build(1);

        assertAll(
                () -> assertThat(buffer.indexAt(0)).isEqualTo(2),
                () -> assertThat(buffer.indexAt(1)).isEqualTo(3));
    }

    @Test
    @DisplayName("index search agrees with a literal upper-bound scan at every offset")
    void indexAtAgreesWithLinearScan() {
        final TokenBuffer buffer = builder("abcdef")
                .add(kind(LexKind.IDENT), 0, 0)
                .add(kind(LexKind.INDENT), 2, 0)
                .add(kind(LexKind.NUMBER), 2, 0)
                .add(kind(LexKind.WHITESPACE), 4, 0)
                .add(kind(LexKind.IDENT), 5, 0)
                .build(6);

        for (int offset = 0; offset <= 6; offset++) {
            int expected = 0;
            for (int index = 0; index < buffer.size(); index++) {
                if (buffer.start(index) <= offset) {
                    expected = index;
                }
            }
            assertThat(buffer.indexAt(offset)).as("offset %s", offset).isEqualTo(expected);
        }
    }

    @Test
    @DisplayName("significant searches are inclusive and traverse trivia to EOF")
    void findsSignificantTokensInclusively() {
        final TokenBuffer buffer = builder(" a ")
                .add(kind(LexKind.WHITESPACE), 0, 0)
                .add(kind(LexKind.IDENT), 1, 0)
                .add(kind(LexKind.WHITESPACE), 2, 0)
                .build(3);

        assertAll(
                () -> assertThat(buffer.previousSignificant(0)).isEqualTo(-1),
                () -> assertThat(buffer.nextSignificant(0)).isEqualTo(1),
                () -> assertThat(buffer.nextSignificant(1)).isEqualTo(1),
                () -> assertThat(buffer.previousSignificant(1)).isEqualTo(1),
                () -> assertThat(buffer.nextSignificant(2)).isEqualTo(3),
                () -> assertThat(buffer.previousSignificant(3)).isEqualTo(3));
    }

    @Test
    @DisplayName("token list is random-access unmodifiable and allocates equal structural views")
    void exposesTokenListView() {
        final TokenBuffer buffer = builder("a").add(kind(LexKind.IDENT), 0, 0).build(1);
        final List<Token> tokens = buffer.asList();
        final Token expected = new Token(kind(LexKind.IDENT), 0, 0, 1);

        assertAll(
                () -> assertThat(tokens).isInstanceOf(RandomAccess.class).hasSize(2),
                () -> assertThat(tokens.get(0)).isEqualTo(expected).isNotSameAs(tokens.get(0)),
                () -> assertThat(buffer.token(0)).isEqualTo(expected).isNotSameAs(buffer.token(0)),
                () -> assertThatThrownBy(() -> tokens.add(expected)).isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> tokens.set(0, expected))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> tokens.remove(0))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("span matches source unit bounds")
    void createsSourceSpans() {
        final SourceUnit unit = unit("abc");
        final TokenBuffer buffer = TokenBuffer.builder(unit, LexKind.KINDS.vocabulary())
                .add(kind(LexKind.IDENT), 0, 0)
                .build(3);
        final Span expected = unit.span(0, 3);

        assertThat(buffer.span(0)).isEqualTo(expected);
    }

    @Test
    @DisplayName("allocation-free text comparison matches exact slices including malformed UTF-16")
    void comparesExactTokenText() {
        final String astral = Character.toString(0x1F642);
        final String text = astral + String.valueOf((char) 0xD800) + String.valueOf((char) 0xDC00);
        final TokenBuffer buffer = builder(text)
                .add(kind(LexKind.STRING), 0, 0)
                .add(kind(LexKind.STRING), 2, 0)
                .add(kind(LexKind.STRING), 3, 0)
                .build(4);

        assertAll(
                () -> assertThat(buffer.text(0)).isEqualTo(astral),
                () -> assertThat(buffer.textEquals(0, astral)).isTrue(),
                () -> assertThat(buffer.text(1)).isEqualTo(String.valueOf((char) 0xD800)),
                () -> assertThat(buffer.textEquals(1, String.valueOf((char) 0xD800))).isTrue(),
                () -> assertThat(buffer.text(2)).isEqualTo(String.valueOf((char) 0xDC00)),
                () -> assertThat(buffer.textEquals(2, String.valueOf((char) 0xDC00))).isTrue(),
                () -> assertThat(buffer.textEquals(0, astral.substring(0, 1))).isFalse(),
                () -> assertThat(buffer.textEquals(0, astral + "x")).isFalse(),
                () -> assertThatNullPointerException().isThrownBy(() -> buffer.textEquals(0, null))
                        .withMessage("expected"));
    }

    @Test
    @DisplayName("all index accessors reject indices outside the token sequence")
    void rejectsInvalidIndices() {
        final TokenBuffer buffer = builder("a").add(kind(LexKind.IDENT), 0, 0).build(1);

        assertAll(
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> buffer.kind(-1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> buffer.kindId(2)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> buffer.flags(2)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> buffer.unitId(2)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> buffer.start(2)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> buffer.end(2)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> buffer.text(2)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> buffer.nextSignificant(2)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> buffer.previousSignificant(-1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> buffer.token(2)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> buffer.span(2)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> buffer.diagnostics(2)));
    }

    /**
     * Creates a builder over one standalone source.
     *
     * @param text the complete source text
     * @return the empty builder
     */
    @NotNull
    private static TokenBuffer.Builder builder(@NotNull final String text) {
        return TokenBuffer.builder(unit(text), LexKind.KINDS.vocabulary());
    }

    /**
     * Creates one standalone source unit.
     *
     * @param text the complete source text
     * @return a new unit
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String text) {
        return SourceUnit.standalone(SourceText.of("test.lex", text));
    }

    /**
     * Resolves a test kind declaration.
     *
     * @param declaration the enum declaration
     * @return the registered kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final LexKind declaration) {
        return LexKind.KINDS.kind(declaration);
    }
}
